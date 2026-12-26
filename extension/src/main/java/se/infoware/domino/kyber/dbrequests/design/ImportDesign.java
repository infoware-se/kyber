package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.DominoClient;
import com.hcl.domino.DominoException;
import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/**
 * Design import. PUT /import?nsfPath=&dbTitle=
 *
 * <p>HTTP handler remaps query {@code nsfPath} (target) to {@code targetNsfPath} and opens {@code
 * KeepConfig.nsf} as the KEEP connection DB so a missing NSF can be created first. The {@link
 * MinimumAcl} on this class is that bootstrap database only. Writes are authorized against the
 * target NSF: design changes need Designer, and replacing the ACL needs Manager.
 *
 * <p>Per-type CRUD requires an existing database. {@code POST /database} also creates a missing
 * NSF. {@code KeepConfig.nsf} cannot be created. The first write to any NSF also creates {@code
 * kyber.nsf} when that file is missing. That database is left empty of design templates. It gets a
 * title, the Kyber ACL, and the same usage text in About and Using, so templates can be added later
 * in Domino Designer.
 *
 * <p>Optional query {@code dbTitle} sets the database title when the NSF is created (ignored if the
 * NSF already exists). Do not use {@code title} — KEEP may populate that from the bootstrap DB.
 *
 * <p>Optional query {@code compile} defaults to true. Chunked clients pass {@code compile=false}
 * until the last chunk so {@code compileAll} runs once. Empty import and an import where every
 * element failed skip {@code compileAll}. Top-level {@code success} is false when {@code failed} is
 * greater than zero or {@code compile.errorCount} is greater than zero.
 *
 * <p>On create of {@code kyber.nsf}, the ACL matches that database: {@code -Default-} and {@code
 * Anonymous} have no access, {@code OtherDomainServers} has no access, and {@code LocalKeepAdmins},
 * {@code LocalDomainAdmins}, and {@code LocalDomainServers} are Manager. Any other new NSF gets the
 * {@code kyber_discussion145.nsf} ACL, with the creating user and the server the file is created on
 * in place of the names in that database. Those lists are written only when the NSF is created.
 * When the payload includes {@code type=acl}, that ACL DXL replaces the database ACL. {@code
 * -Default-} and {@code LocalDomainServers} must remain, or the ACL is left unchanged. A created
 * NSF receives the embedded Kyber database icon unless the payload already contains one. On {@code
 * kyber.nsf} that icon is the database tile only; it is not a design template.
 *
 * <p>Elements may set {@code "delete": true} with {@code name} to remove a design note instead of
 * importing DXL. A nameless note uses the exported name {@code unid:} followed by the note id.
 */
@MinimumAcl(AclLevel.READER)
public class ImportDesign extends KyberRequest {

  private static final Logger LOG = KyberLog.of(ImportDesign.class);

  @Override
  boolean keepConfigBootstrap() {
    return true;
  }

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    String target =
        firstNonBlank(
            request.incoming.getString("targetNsfPath"), request.incoming.getString("nsfPath"));
    if (target == null || target.isBlank()) {
      throw new KeepExceptionWrongDataRequest("nsfPath (target) is required");
    }
    target = target.trim();
    if (isKeepConfig(target)) {
      throw new KeepExceptionWrongDataRequest("Cannot import into KeepConfig.nsf");
    }

    // Prefer dbTitle — KEEP request params often already contain "title" (bootstrap NSF title).
    String title =
        firstNonBlank(
            request.incoming.getString("dbTitle"), request.incoming.getString("databaseTitle"));
    if (title != null) {
      title = title.trim();
      if (title.isEmpty()) {
        title = null;
      }
    }

    JsonObject payload = request.incoming.getJsonObject("body", request.incoming);
    JsonArray elements = payload.getJsonArray("elements");
    if (elements == null) {
      elements = request.incoming.getJsonArray("elements");
    }
    if (elements == null) {
      throw new KeepExceptionWrongDataRequest("elements array is required");
    }

    boolean hasAcl = containsType(elements, "acl");
    boolean compile = compileOf(request.incoming);

    KeepJnxSession session = request.session();
    DominoClient.Encryption encryption = encryptionOf(request.incoming.getString("encryption"));
    if (!isDefaultNsfPath(target)) {
      ensureEmptyDefaultsNsf(session, encryption);
    }
    boolean created = openOrCreate(session, target, encryption);

    Database db = openTargetForWrite(session, target, requiredWriteLevel(elements));
    if (created) {
      DesignCatalog.mark(db);
      // Auto-chrome only when the create has no design payload. A non-empty import (e.g. blank/
      // DXL into kyber_jar.nsf) supplies the shell explicitly — do not double-apply it.
      if (!isDefaultNsfPath(target) && elements.isEmpty()) {
        BlankApplication.ensure(session, db);
      }
      // Non-empty import is the source of truth for XPages project files.
      // XPagesProject.ensure() create-if-absent plus dedupeNamed would drop extra
      // .classpath copies from the source NSF before SameTitleDupFix can stage them.
    } else {
      DesignCatalog.require(db);
    }
    // No-op ensure: existing NSF + empty elements. Avoid DxlImporter / compileAll — both have
    // panicked nrestapi (LockMemHandle) on large smoked databases on this host.
    if (!created && elements.isEmpty()) {
      request.emit(
          ReplicaIds.put(
              new JsonObject()
                  .put("success", true)
                  .put("partial", false)
                  .put("created", false)
                  .put("nsfPath", target)
                  .put("imported", 0)
                  .put("failed", 0)
                  .put("aclApplied", false)
                  .put("results", new JsonArray())
                  .put("compile", DesignLotusScriptCompile.emptyResult()),
              db));
      return;
    }
    if (created && title == null) {
      title = defaultTitleForNewNsf(target);
    }
    if (created && title != null) {
      db.setTitle(title);
    }
    DxlImporter importer = session.getDxlImporter();
    boolean importerUsed = false;

    LinkedHashSet<String> importTypes = new LinkedHashSet<>();
    for (int i = 0; i < elements.size(); i++) {
      JsonObject el = elements.getJsonObject(i);
      if (el == null) {
        continue;
      }
      String t = DesignBulkTypes.normalize(el.getString("type", ""));
      if (!t.isEmpty()) {
        importTypes.add(t);
      }
    }
    boolean softImages = importTypes.contains("image");
    boolean softFiles = importTypes.contains("fileresource");
    boolean softParens =
        importTypes.contains("view")
            || importTypes.contains("folder")
            || importTypes.contains("form")
            || importTypes.contains("subform");
    boolean hideVariants = importTypes.stream().anyMatch(HideVariantFix::supportsType);
    ExactTitleDedupFix.Result exactDedup =
        ExactTitleDedupFix.prepare(DesignElementImport.sortForImport(elements));
    List<JsonObject> ordered =
        SameTitleDupFix.prepareBatch(
            HideVariantFix.prepareBatch(
                ParenSoftNameFix.prepareBatch(
                    ImageSoftNameFix.prepareBatch(
                        AliasCollisionFix.prepareBatch(
                            exactDedup.elements, AliasCollisionFix.claimsFrom(db, importTypes)),
                        softImages || softFiles
                            ? ImageSoftNameFix.softClaimsFrom(db, softImages, softFiles)
                            : Map.of()),
                    softParens ? ParenSoftNameFix.softClaimsFrom(db, importTypes) : Map.of()),
                hideVariants ? HideVariantFix.hideClaimsFrom(db, importTypes) : Map.of()),
            SameTitleDupFix.claimsFrom(db));
    int hideVariantStaged = 0;
    int hideVariantCandidates = 0;
    int sameTitleStaged = 0;
    for (JsonObject el : ordered) {
      if (el == null) {
        continue;
      }
      if (HideVariantFix.supportsType(el.getString("type", ""))) {
        hideVariantCandidates++;
      }
      if (HideVariantFix.needsFinalize(el)) {
        hideVariantStaged++;
      }
      if (SameTitleDupFix.needsFinalize(el)) {
        sameTitleStaged++;
      }
    }
    KyberLog.info(
        LOG,
        "hide-variant candidates="
            + hideVariantCandidates
            + " staged="
            + hideVariantStaged
            + " sameTitleStaged="
            + sameTitleStaged
            + " nsf="
            + KyberLog.nsf(db));
    JsonArray results = new JsonArray();
    int ok = 0;
    int failed = 0;
    String aclError = null;
    DesignElementImport.setCompileAfterWrite(compile);
    try {
      // Paren/hide-variant finalize must run after all staged imports in the chunk: soft-match /
      // title lookup can collapse siblings if we rename mid-loop. Images finalize immediately.
      List<JsonObject> parenFinalize = new ArrayList<>();
      List<Integer> parenFinalizeResultIdx = new ArrayList<>();
      List<JsonObject> hideFinalize = new ArrayList<>();
      List<Integer> hideFinalizeResultIdx = new ArrayList<>();
      List<JsonObject> sameTitleFinalize = new ArrayList<>();
      List<Integer> sameTitleFinalizeResultIdx = new ArrayList<>();
      for (JsonObject el : ordered) {
        String type = el.getString("type", "");
        String dxl = el.getString("dxl", "");
        boolean isAcl = "acl".equalsIgnoreCase(DesignBulkTypes.normalize(type));
        boolean delete = el.getBoolean("delete", false);
        try {
          refuseImageDbIcon(el);
          JsonObject one;
          if (delete) {
            if (isAcl) {
              throw new KeepExceptionWrongDataRequest(
                  "Cannot delete the ACL with the design import delete flag");
            }
            DesignAccess.requireDeleteDocuments(session, db);
            one =
                DesignElementImport.deleteOne(db, type, el.getString("name"), el.getString("dxl"));
          } else {
            // Staged soft-name / hide-variant notes must CREATE: UPSERT matches by title and
            // replaces the sibling. Shared Actions CREATE under a staging name still hits
            // $ACTIONS, so those extras stay on the element until clone finalize.
            if (SameTitleDupFix.skipStagingImport(el)) {
              one =
                  new JsonObject()
                      .put("success", true)
                      .put("type", type)
                      .put("name", el.getString("name"))
                      .put("staged", true);
            } else {
              DxlDesignPatch.Mode mode =
                  ParenSoftNameFix.needsFinalize(el)
                          || HideVariantFix.needsFinalize(el)
                          || SameTitleDupFix.needsFinalize(el)
                      ? DxlDesignPatch.Mode.CREATE
                      : DxlDesignPatch.Mode.UPSERT;
              one =
                  DesignElementImport.importOne(
                      importer, db, type, dxl, session, mode, el.getString("name"));
              importerUsed = true;
            }
            // Hide/paren staging also set a final-name marker; do not let image soft-name
            // finalize rename those notes before their own delayed finalize runs.
            if (!HideVariantFix.needsFinalize(el)
                && !ParenSoftNameFix.needsFinalize(el)
                && !SameTitleDupFix.needsFinalize(el)) {
              ImageSoftNameFix.finalizeIfStaged(db, el);
            }
            String finalName = el.getString(ImageSoftNameFix.FINAL_NAME);
            if (finalName != null
                && !finalName.isBlank()
                && !HideVariantFix.needsFinalize(el)
                && !ParenSoftNameFix.needsFinalize(el)
                && !SameTitleDupFix.needsFinalize(el)) {
              one.put("name", finalName);
            }
            if (ParenSoftNameFix.needsFinalize(el)) {
              parenFinalize.add(el);
              parenFinalizeResultIdx.add(results.size());
            } else if (HideVariantFix.needsFinalize(el)) {
              hideFinalize.add(el);
              hideFinalizeResultIdx.add(results.size());
            } else if (SameTitleDupFix.needsFinalize(el)) {
              sameTitleFinalize.add(el);
              sameTitleFinalizeResultIdx.add(results.size());
            }
          }
          results.add(one);
          ok++;
        } catch (Exception e) {
          failed++;
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          if (isAcl) {
            aclError = message;
          }
          JsonObject row =
              new JsonObject().put("success", false).put("type", type).put("message", message);
          if (el.getString("name") != null) {
            row.put("name", el.getString("name"));
          }
          results.add(row);
          KyberLog.warn(
              LOG,
              "import element failed nsf="
                  + target
                  + " type="
                  + type
                  + (el.getString("name") == null ? "" : " name=" + el.getString("name"))
                  + " "
                  + message);
          // ACL in payload must be applied; stop so we do not leave a half-imported ACL state
          // unclear
          if (isAcl) {
            break;
          }
        }
      }
      // Parenthesized titles first while bare siblings still use staging names, then bare titles.
      List<int[]> parenOrder = new ArrayList<>(parenFinalize.size());
      for (int i = 0; i < parenFinalize.size(); i++) {
        parenOrder.add(new int[] {i});
      }
      parenOrder.sort((ia, ib) -> {
        String fa = parenFinalize.get(ia[0]).getString(ParenSoftNameFix.FINAL_NAME);
        String fb = parenFinalize.get(ib[0]).getString(ParenSoftNameFix.FINAL_NAME);
        boolean ap = ParenSoftNameFix.isParenthesized(fa);
        boolean bp = ParenSoftNameFix.isParenthesized(fb);
        if (ap == bp) {
          return 0;
        }
        return ap ? -1 : 1;
      });
      for (int[] slot : parenOrder) {
        int i = slot[0];
        JsonObject el = parenFinalize.get(i);
        try {
          ParenSoftNameFix.finalizeIfStaged(db, el);
          String finalName = el.getString(ParenSoftNameFix.FINAL_NAME);
          if (finalName != null && !finalName.isBlank()) {
            int ri = parenFinalizeResultIdx.get(i);
            if (ri >= 0 && ri < results.size()) {
              results.getJsonObject(ri).put("name", finalName);
            }
          }
        } catch (Exception e) {
          failed++;
          ok = Math.max(0, ok - 1);
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          KyberLog.warn(
              LOG,
              "import paren finalize failed nsf="
                  + target
                  + " type="
                  + el.getString("type", "")
                  + " name="
                  + el.getString("name", "")
                  + " → "
                  + el.getString(ParenSoftNameFix.FINAL_NAME, "")
                  + " "
                  + message);
          int ri = parenFinalizeResultIdx.get(i);
          if (ri >= 0 && ri < results.size()) {
            results.set(
                ri,
                new JsonObject()
                    .put("success", false)
                    .put("type", el.getString("type", ""))
                    .put("name", el.getString("name"))
                    .put("message", message));
          }
        }
      }
      for (int i = 0; i < hideFinalize.size(); i++) {
        JsonObject el = hideFinalize.get(i);
        try {
          importerUsed = true;
          HideVariantFix.finalizeIfStaged(importer, db, el);
          String finalName = el.getString(HideVariantFix.FINAL_NAME);
          if (finalName != null && !finalName.isBlank()) {
            int ri = hideFinalizeResultIdx.get(i);
            if (ri >= 0 && ri < results.size()) {
              results.getJsonObject(ri).put("name", finalName);
            }
          }
        } catch (Exception e) {
          failed++;
          ok = Math.max(0, ok - 1);
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          KyberLog.warn(
              LOG,
              "import hide-variant finalize failed nsf="
                  + target
                  + " type="
                  + el.getString("type", "")
                  + " name="
                  + el.getString("name", "")
                  + " → "
                  + el.getString(HideVariantFix.FINAL_NAME, "")
                  + " "
                  + message);
          int ri = hideFinalizeResultIdx.get(i);
          if (ri >= 0 && ri < results.size()) {
            results.set(
                ri,
                new JsonObject()
                    .put("success", false)
                    .put("type", el.getString("type", ""))
                    .put("name", el.getString("name"))
                    .put("message", message));
          }
        }
      }
      for (int i = 0; i < sameTitleFinalize.size(); i++) {
        JsonObject el = sameTitleFinalize.get(i);
        try {
          importerUsed = true;
          SameTitleDupFix.finalizeIfStaged(importer, db, el);
          String finalName = el.getString(SameTitleDupFix.FINAL_NAME);
          if (finalName != null && !finalName.isBlank()) {
            int ri = sameTitleFinalizeResultIdx.get(i);
            if (ri >= 0 && ri < results.size()) {
              results.getJsonObject(ri).put("name", finalName);
            }
          }
        } catch (Exception e) {
          failed++;
          ok = Math.max(0, ok - 1);
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          KyberLog.warn(
              LOG,
              "import same-title finalize failed nsf="
                  + target
                  + " type="
                  + el.getString("type", "")
                  + " name="
                  + el.getString("name", "")
                  + " → "
                  + el.getString(SameTitleDupFix.FINAL_NAME, "")
                  + " "
                  + message);
          int ri = sameTitleFinalizeResultIdx.get(i);
          if (ri >= 0 && ri < results.size()) {
            results.set(
                ri,
                new JsonObject()
                    .put("success", false)
                    .put("type", el.getString("type", ""))
                    .put("name", el.getString("name"))
                    .put("message", message));
          }
        }
      }

      if (hasAcl && aclError != null) {
        throw new KeepExceptionWrongDataRequest("ACL import failed: " + aclError);
      }
      if (hasAcl && !resultsContainSuccessfulAcl(results)) {
        throw new KeepExceptionWrongDataRequest(
            "ACL was present in the import payload but was not applied successfully");
      }

      if (created) {
        BlankApplication.removeEmptyTitledViews(db, new JsonArray(), new JsonArray());
      }

      if (shouldApplyDefaultDbIcon(created, target, elements)) {
        try {
          String iconDxl =
              DesignDefaults.productDbIconDxl()
                  .orElseThrow(
                      () -> new IllegalStateException("Embedded Kyber database icon is missing"));
          importerUsed = true;
          JsonObject one = DesignElementImport.importOne(importer, db, "image", iconDxl, session);
          one.put("type", "dbicon");
          results.add(one);
          ok++;
        } catch (Exception e) {
          failed++;
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          results.add(
              new JsonObject()
                  .put("success", false)
                  .put("type", "dbicon")
                  .put("name", DesignElementLookup.DBICON_NAME)
                  .put("message", message));
        }
      }

      // Empty PUT /import on an existing NSF used to always compileAll — that has panicked
      // nrestapi (LockMemHandle) on this host. Skip compile when nothing was written.
      // Chunked clients pass compile=false until the last chunk: NSF-wide compileAll after
      // every chunk has returned Invalid memory access on large mail templates.
      JsonObject compileResult = DesignLotusScriptCompile.emptyResult();
      // A delete-only batch writes no DXL. compileAll and getResultLog on an unused importer
      // have panicked nrestapi (LockMemHandle handle 0x0) after the delete itself succeeded.
      // The same panic happened on 2026-12-21 when every import element failed before DXL
      // import, including PUT /import of a script library onto a live consumer name.
      if (compile && importerUsed && (created || ok > 0)) {
        try {
          compileResult = DesignLotusScriptCompile.compileAll(db);
        } catch (Exception e) {
          String message = e.getMessage() == null ? e.toString() : e.getMessage();
          KyberLog.warn(LOG, "compileAll failed nsf=" + KyberLog.nsf(db) + " " + message);
          compileResult =
              DesignLotusScriptCompile.emptyResult()
                  .put("errorCount", 1)
                  .put(
                      "errors",
                      new JsonArray()
                          .add(new JsonObject().put("type", "compile").put("message", message)));
        }
      }
      if (created) {
        DesignCatalog.mark(db);
      }

      JsonObject out =
          ReplicaIds.put(
                  new JsonObject()
                      .put("success", importSucceeded(failed, compileResult))
                      .put("partial", isPartial(ok, failed))
                      .put("created", created)
                      .put("nsfPath", target),
                  db)
              .put("imported", ok)
              .put("failed", failed)
              .put("hideVariantStaged", hideVariantStaged)
              .put("sameTitleStaged", sameTitleStaged)
              .put("aclApplied", hasAcl)
              .put("results", results)
              .put("compile", compileResult);
      if (!exactDedup.deduped.isEmpty()) {
        JsonArray dedupedRows = new JsonArray();
        for (JsonObject row : exactDedup.deduped) {
          dedupedRows.add(row);
        }
        out.put("deduped", dedupedRows).put("dedupedCount", exactDedup.deduped.size());
      }
      if (importerUsed && (created || ok > 0)) {
        String importerLog = truncateLog(importer.getResultLog(), 8000);
        if (importerLog != null) {
          out.put("importerLog", importerLog);
        }
      }
      if (created && title != null) {
        out.put("dbTitle", title);
      }
      if (importSucceeded(failed, compileResult)) {
        KyberLog.info(
            LOG,
            "import ok nsf="
                + target
                + " created="
                + created
                + " imported="
                + ok
                + " elements="
                + elements.size());
      } else {
        KyberLog.warn(
            LOG,
            "import partial nsf="
                + target
                + " created="
                + created
                + " imported="
                + ok
                + " failed="
                + failed
                + " compileErrors="
                + compileErrorCount(compileResult));
      }
      request.emit(out);
    } finally {
      DesignElementImport.clearCompileAfterWrite();
    }
  }

  /**
   * HTTP stays 200 when KEEP processed the request. {@code partial} is true when some notes were
   * written and later elements failed — earlier writes stay on the NSF.
   */
  static boolean isPartial(int imported, int failed) {
    return imported > 0 && failed > 0;
  }

  /** Top-level success requires every element write and a clean compile when compile ran. */
  static boolean importSucceeded(int failed, JsonObject compileResult) {
    return failed == 0 && compileErrorCount(compileResult) == 0;
  }

  static int compileErrorCount(JsonObject compileResult) {
    if (compileResult == null) {
      return 0;
    }
    Integer n = compileResult.getInteger("errorCount");
    return n == null ? 0 : n;
  }

  static String truncateLog(String log, int max) {
    if (log == null || log.isBlank()) {
      return null;
    }
    String trimmed = log.trim();
    if (trimmed.length() <= max) {
      return trimmed;
    }
    return trimmed.substring(0, max) + "\n…(truncated)";
  }

  /**
   * A database this endpoint creates gets the embedded icon unless the payload already supplies
   * {@code $DBIcon}.
   */
  static boolean shouldApplyDefaultDbIcon(boolean created, String nsfPath, JsonArray elements) {
    return created && !payloadSuppliesDbIcon(elements);
  }

  private static boolean payloadSuppliesDbIcon(JsonArray elements) {
    return containsType(elements, "dbicon");
  }

  /**
   * Image-typed import must not write {@code $DBIcon}. Staging may rename the DXL; the original
   * final name still identifies the icon.
   */
  static void refuseImageDbIcon(JsonObject element) throws KeepExceptionWrongDataRequest {
    if (element == null) {
      return;
    }
    if (!"image".equals(DesignBulkTypes.normalize(element.getString("type", "")))) {
      return;
    }
    String name = element.getString("name");
    String dxlName = DesignDxl.designName(element.getString("dxl", ""));
    String sameTitle = element.getString(SameTitleDupFix.FINAL_NAME);
    String softName = element.getString(ImageSoftNameFix.FINAL_NAME);
    if (DesignElementLookup.isDbIconName(name)
        || DesignElementLookup.isDbIconName(dxlName)
        || DesignElementLookup.isDbIconName(sameTitle)
        || DesignElementLookup.isDbIconName(softName)) {
      DesignElementLookup.normalizeImageNameCheck(DesignElementLookup.DBICON_NAME);
    }
  }

  /**
   * Access the caller must already have on an existing target. ACL replacement needs Manager. Any
   * other element needs Designer. An empty payload does not write.
   */
  static AclLevel requiredWriteLevel(JsonArray elements) {
    boolean design = false;
    boolean acl = false;
    if (elements != null) {
      for (int i = 0; i < elements.size(); i++) {
        Object value = elements.getValue(i);
        if (!(value instanceof JsonObject element)) {
          continue;
        }
        String type = DesignBulkTypes.normalize(element.getString("type", ""));
        if (type.isBlank()) {
          continue;
        }
        if ("acl".equals(type)) {
          acl = true;
        } else {
          design = true;
        }
      }
    }
    if (acl) {
      return AclLevel.MANAGER;
    }
    if (design) {
      return AclLevel.DESIGNER;
    }
    return null;
  }

  /**
   * Opens the target and rejects the call when the authenticated user lacks {@code required} on
   * that NSF. {@code null} only opens the database.
   */
  private static Database openTargetForWrite(
      KeepJnxSession session, String target, AclLevel required) throws Exception {
    if (required == null) {
      return session.getDatabaseDomino(target);
    }
    return session.getDatabaseDomino(target, required, Set.of(), Set.of());
  }

  private static boolean containsType(JsonArray elements, String type) {
    String want = DesignBulkTypes.normalize(type);
    for (int i = 0; i < elements.size(); i++) {
      Object o = elements.getValue(i);
      if (o instanceof JsonObject jo) {
        if (want.equals(DesignBulkTypes.normalize(jo.getString("type", "")))) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean resultsContainSuccessfulAcl(JsonArray results) {
    for (int i = 0; i < results.size(); i++) {
      Object o = results.getValue(i);
      if (!(o instanceof JsonObject jo)) {
        continue;
      }
      if (!"acl".equals(DesignBulkTypes.normalize(jo.getString("type", "")))) {
        continue;
      }
      return jo.getBoolean("success", false);
    }
    return false;
  }

  /**
   * Title applied when a bulk create omits {@code dbTitle}. Other filenames keep Domino's own
   * default until the caller sets one.
   */
  static String defaultTitleForNewNsf(String nsfPath) {
    if (isDefaultNsfPath(nsfPath)) {
      return "Kyber Design Elements";
    }
    if (fileName(nsfPath).equalsIgnoreCase("kybertest.nsf")) {
      return "Kyber Smoke Test";
    }
    if (fileName(nsfPath).equalsIgnoreCase("kyber_blank.nsf")) {
      return "Kyber Blank";
    }
    if (fileName(nsfPath).equalsIgnoreCase("kyber_jar.nsf")) {
      return "Kyber JAR";
    }
    return null;
  }

  /** True when the path is the defaults database ({@code kyber.nsf}). */
  static boolean isDefaultNsfPath(String nsfPath) {
    return fileName(nsfPath).equalsIgnoreCase(fileName(DesignDefaults.defaultNsfPath()));
  }

  static String fileName(String nsfPath) {
    String path = nsfPath == null ? "" : nsfPath.trim().replace('\\', '/');
    int bang = path.lastIndexOf("!!");
    if (bang >= 0) {
      path = path.substring(bang + 2);
    }
    int slash = path.lastIndexOf('/');
    return slash >= 0 ? path.substring(slash + 1) : path;
  }

  /** Notes {@code ERR_NOEXIST} (259). Low 14 bits cover a packaged status word. */
  private static final int ERR_NOEXIST = 259;

  /**
   * Creates {@code kyber.nsf} when the file is missing. Writes the title, ACL, and the same usage
   * text in About and Using, and Infoware's logo as the database icon. The Notes client opens About
   * each time the database is opened. No design templates are written. The logo is not a template.
   */
  static void ensureEmptyDefaultsNsf(KeepJnxSession session, DominoClient.Encryption encryption)
      throws Exception {
    String path = DesignDefaults.defaultNsfPath();
    DominoClient.Encryption chosen = encryption == null ? DominoClient.Encryption.None : encryption;
    if (!openOrCreate(session, path, chosen)) {
      return;
    }
    Database db = session.getDatabaseDomino(path);
    String title = defaultTitleForNewNsf(path);
    if (title != null) {
      db.setTitle(title);
    }
    DxlImporter importer = session.getDxlImporter();
    DesignElementImport.importOne(importer, db, "about", DefaultsDatabaseHelp.aboutDxl(), session);
    DesignElementImport.importOne(importer, db, "using", DefaultsDatabaseHelp.usingDxl(), session);
    DxlDesignPatch.importLaunchSettings(importer, DefaultsDatabaseHelp.notesLaunchAboutDxl(), db);
    applyProductDbIcon(importer, db, session);
    DesignCatalog.mark(db);
  }

  static void applyProductDbIcon(DxlImporter importer, Database db, KeepJnxSession session)
      throws Exception {
    String iconDxl =
        DesignDefaults.productDbIconDxl()
            .orElseThrow(
                () -> new IllegalStateException("Embedded Kyber database icon is missing"));
    DesignElementImport.importOne(importer, db, "image", iconDxl, session);
  }

  /** Server and file path. {@code server!!path} splits; a bare path uses the session server. */
  static String[] serverAndPath(String nsfPath) {
    String server = "";
    String path = nsfPath == null ? "" : nsfPath;
    int bang = path.indexOf("!!");
    if (bang >= 0) {
      server = nsfPath.substring(0, bang);
      path = nsfPath.substring(bang + 2);
    }
    return new String[] {server, path};
  }

  /** True when the file is the KEEP bootstrap database. */
  static boolean isKeepConfig(String nsfPath) {
    return fileName(nsfPath).equalsIgnoreCase("KeepConfig.nsf");
  }

  static boolean databaseExists(KeepJnxSession session, String nsfPath) throws Exception {
    String[] where = serverAndPath(nsfPath);
    try {
      session.getClient().openDatabase(where[0], where[1]);
      return true;
    } catch (Exception openFailed) {
      if (isMissingDatabase(openFailed)) {
        return false;
      }
      String message =
          openFailed.getMessage() == null ? openFailed.toString() : openFailed.getMessage();
      throw new KeepExceptionWrongDataRequest("Cannot open " + nsfPath + " (" + message + ")");
    }
  }

  /**
   * @return true if the NSF was created
   */
  static boolean openOrCreate(
      KeepJnxSession session, String nsfPath, DominoClient.Encryption encryption) throws Exception {
    DominoClient client = session.getClient();
    String[] where = serverAndPath(nsfPath);
    String server = where[0];
    String path = where[1];

    try {
      client.openDatabase(server, path);
      return false;
    } catch (Exception openFailed) {
      if (!isMissingDatabase(openFailed)) {
        String message =
            openFailed.getMessage() == null ? openFailed.toString() : openFailed.getMessage();
        throw new KeepExceptionWrongDataRequest(
            "Cannot open "
                + nsfPath
                + " ("
                + message
                + "). A new NSF is created only when the file does not exist.");
      }
    }

    DesignAccess.requireCreateDatabase(session);
    Database created = client.createDatabase(server, path, false, true, encryption);
    if (isDefaultNsfPath(path)) {
      DesignAcl.ensureCreatedAcl(created);
    } else {
      String host = created.getServer();
      if (host == null || host.isBlank()) {
        host = server;
      }
      DesignAcl.ensureApplicationAcl(created, client.getEffectiveUserName(), host);
    }
    DesignCatalog.mark(created);
    return true;
  }

  /** True only for a missing file. Authorization and other open failures must not create an NSF. */
  static boolean isMissingDatabase(Throwable error) {
    for (Throwable cursor = error; cursor != null; cursor = cursor.getCause()) {
      if (cursor instanceof DominoException domino) {
        int id = domino.getId();
        if (id == ERR_NOEXIST || (id & 0x3fff) == ERR_NOEXIST) {
          return true;
        }
      }
      String message = cursor.getMessage();
      if (message == null) {
        continue;
      }
      String lower = message.toLowerCase(Locale.ROOT);
      if (lower.contains("not authorized")
          || lower.contains("access denied")
          || lower.contains("you are not")
          || lower.contains("insufficient access")) {
        return false;
      }
      if (lower.contains("does not exist") || lower.contains("file not found")) {
        return true;
      }
    }
    return false;
  }

  /**
   * Default true. Chunked import passes {@code compile=false} until the last chunk so {@code
   * compileAll} runs once per NSF.
   */
  static boolean compileOf(JsonObject incoming) {
    if (incoming == null || !incoming.containsKey("compile")) {
      return true;
    }
    Object raw = incoming.getValue("compile");
    if (raw instanceof Boolean b) {
      return b;
    }
    if (raw == null) {
      return true;
    }
    String s = String.valueOf(raw).trim();
    if (s.isEmpty()) {
      return true;
    }
    return !(s.equalsIgnoreCase("false") || "0".equals(s) || s.equalsIgnoreCase("no"));
  }

  /** Blank means {@link DominoClient.Encryption#None}, the historical create default. */
  static DominoClient.Encryption encryptionOf(String raw) throws KeepExceptionWrongDataRequest {
    if (raw == null || raw.isBlank()) {
      return DominoClient.Encryption.None;
    }
    String key = raw.trim().toLowerCase(Locale.ROOT).replace("-", "");
    return switch (key) {
      case "none" -> DominoClient.Encryption.None;
      case "simple" -> DominoClient.Encryption.Simple;
      case "medium" -> DominoClient.Encryption.Medium;
      case "strong" -> DominoClient.Encryption.Strong;
      case "aes128" -> DominoClient.Encryption.AES128;
      case "aes256" -> DominoClient.Encryption.AES256;
      default ->
          throw new KeepExceptionWrongDataRequest(
              "Unknown encryption '"
                  + raw.trim()
                  + "'; expected none|simple|medium|strong|aes128|aes256");
    };
  }

  private static String firstNonBlank(String a, String b) {
    if (a != null && !a.isBlank()) {
      return a;
    }
    if (b != null && !b.isBlank()) {
      return b;
    }
    return null;
  }
}
