package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;
import se.infoware.domino.kyber.KyberLog;

/**
 * Source NSFs often keep two design notes with the <em>same</em> title that differ only by Designer
 * client {@code hide=} flags. Domino has three clients — <strong>Notes</strong>,
 * <strong>Web</strong>, <strong>Mobile</strong> — encoded as space-separated tokens in {@code
 * hide=} (e.g. {@code hide='web mobile'} = Notes-only, {@code hide='notes mobile'} = Web-only).
 * Those flags exist on essentially every classic named design type.
 *
 * <p>DXL UPSERT/CREATE with a shared title, and {@code setTitle}/bare {@code $TITLE}/name-matched
 * REPLACE into an existing title, all collapse the pair. Strategy: UPSERT the first hide
 * fingerprint under the real title; stage the rest under unique names; {@code
 * Document.copyToDatabase} to clone the primary (Designer-style same-title duplicate); REPLACE the
 * clone by UNID with the staged sibling's body; delete the staging note.
 */
final class HideVariantFix {

  private static final Logger LOG = KyberLog.of(HideVariantFix.class);

  /**
   * Own marker (not {@link ImageSoftNameFix#FINAL_NAME}): image soft-name finalize runs
   * immediately after CREATE and would rename hide staging notes away if the keys were shared.
   */
  static final String FINAL_NAME = "kyber.hideFinalName";

  /** Original root {@code alias} to put on the cloned note (may be blank). */
  static final String FINAL_ALIAS = "kyber.hideFinalAlias";

  /**
   * Named classic types that carry Designer Notes/Web/Mobile hide flags. Singletons and bulk-only
   * residual notes are excluded (no same-title hide pairs).
   */
  /** Package-visible so {@link DxlImportFixes#BATCH_PREP_FIXES} stays in lockstep. */
  static final Set<String> TYPES =
      Set.of(
          "form",
          "frameset",
          "page",
          "view",
          "folder",
          "subform",
          "agent",
          "outline",
          "navigator",
          "scriptlibrary",
          "sharedfield",
          "sharedcolumn",
          "image");

  private HideVariantFix() {}

  static boolean supportsType(String type) {
    return TYPES.contains(DesignBulkTypes.normalize(type == null ? "" : type));
  }

  static String hideKey(String dxl) {
    return HideClient.hideKey(dxl);
  }

  /**
   * Stage hide-colliding exact-title rows except the first per group (that one UPSERTs under the
   * real title). {@code nsfHideClaims} maps {@code type\0name} → hide fingerprints already in the
   * NSF.
   */
  static List<JsonObject> prepareBatch(
      List<JsonObject> elements, Map<String, Set<String>> nsfHideClaims) {
    if (elements == null || elements.isEmpty()) {
      return elements;
    }
    List<JsonObject> out = new ArrayList<>(elements.size());
    for (JsonObject el : elements) {
      out.add(el == null ? null : el.copy());
    }

    Map<String, Set<String>> nsfHides =
        nsfHideClaims == null || nsfHideClaims.isEmpty() ? Map.of() : nsfHideClaims;

    Map<String, List<Integer>> byExact = new LinkedHashMap<>();
    List<String> exactNames = new ArrayList<>(out.size());
    List<String> types = new ArrayList<>(out.size());
    List<String> hides = new ArrayList<>(out.size());

    for (int i = 0; i < out.size(); i++) {
      JsonObject el = out.get(i);
      if (el == null || el.getBoolean("delete", false)) {
        exactNames.add("");
        types.add("");
        hides.add("");
        continue;
      }
      String type = DesignBulkTypes.normalize(el.getString("type", ""));
      if (!TYPES.contains(type)) {
        exactNames.add("");
        types.add("");
        hides.add("");
        continue;
      }
      String dxl = el.getString("dxl", "");
      if (dxl == null || dxl.isBlank()) {
        exactNames.add("");
        types.add("");
        hides.add("");
        continue;
      }
      String name = DesignDxl.designName(dxl);
      if (name == null || name.isBlank()) {
        name = el.getString("name");
      }
      name = name == null ? "" : name.trim();
      if ("agent".equals(type)) {
        name = DesignDxl.unwrapAgentTitle(name);
      }
      exactNames.add(name);
      types.add(type);
      hides.add(hideKey(dxl));
      if (name.isEmpty()) {
        continue;
      }
      byExact.computeIfAbsent(type + "\0" + name, k -> new ArrayList<>()).add(i);
    }

    int stagingSeq = 0;
    for (Map.Entry<String, List<Integer>> e : byExact.entrySet()) {
      String key = e.getKey();
      List<Integer> idxs = e.getValue();
      int batchHides = distinctHides(idxs, hides);
      Set<String> nsf = nsfHides.getOrDefault(key, Set.of());

      boolean batchMultiHide = idxs.size() > 1 && batchHides > 1;
      boolean conflictsWithNsf =
          idxs.size() == 1 && !nsf.isEmpty() && !nsf.contains(hides.get(idxs.get(0)));
      if (idxs.size() > 1) {
        KyberLog.info(
            LOG,
            "hide-variant group "
                + key.replace('\0', '|')
                + " size="
                + idxs.size()
                + " distinctHides="
                + batchHides
                + " multi="
                + batchMultiHide);
      }
      if (!batchMultiHide && !conflictsWithNsf) {
        continue;
      }

      boolean keepFirstUnstaged = batchMultiHide;
      boolean first = true;
      for (int i : idxs) {
        String finalName = exactNames.get(i);
        if (finalName.isEmpty()) {
          continue;
        }
        if (keepFirstUnstaged && first) {
          first = false;
          continue;
        }
        first = false;
        stagingSeq++;
        String staging = stagingName(stagingSeq, finalName);
        JsonObject el = out.get(i);
        String dxl = el.getString("dxl", "");
        String type = types.get(i);
        String alias = DesignDxl.rootAlias(dxl);
        try {
          String renamed =
              DesignDxl.withAlias(
                  DesignDxl.withName(DesignDxl.forNewNote(dxl), staging, dxlRoots(type)), null);
          el.put("dxl", renamed);
        } catch (KeepExceptionWrongDataRequest ex) {
          throw new IllegalStateException(
              "HideVariantFix staging failed for "
                  + type
                  + " "
                  + finalName
                  + ": "
                  + ex.getMessage(),
              ex);
        }
        el.put("name", staging);
        el.put(FINAL_NAME, finalName);
        if (alias != null && !alias.isBlank()) {
          el.put(FINAL_ALIAS, alias);
        }
      }
    }
    return out;
  }

  static Map<String, Set<String>> hideClaimsFrom(Database db, Collection<String> types) {
    Map<String, Set<String>> claimed = new LinkedHashMap<>();
    if (db == null || types == null || types.isEmpty()) {
      return claimed;
    }
    Set<String> needed = new HashSet<>();
    for (String t : types) {
      String n = DesignBulkTypes.normalize(t == null ? "" : t);
      if (TYPES.contains(n)) {
        needed.add(n);
      }
    }
    if (needed.isEmpty()) {
      return claimed;
    }
    try {
      for (String type : needed) {
        claimHides(claimed, type, namedStream(db, type), db);
      }
    } catch (RuntimeException ignored) {
      // Empty / half-created NSF
    }
    return claimed;
  }

  static boolean needsFinalize(JsonObject el) {
    if (el == null) {
      return false;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if (!TYPES.contains(type)) {
      return false;
    }
    String finalName = el.getString(FINAL_NAME);
    return finalName != null && !finalName.isBlank();
  }

  /**
   * Clone the primary same-title note, REPLACE the clone by UNID with the staged sibling body,
   * then delete the staging note.
   */
  static void finalizeIfStaged(DxlImporter importer, Database db, JsonObject el)
      throws KeepExceptionServer {
    if (db == null || el == null || importer == null) {
      return;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if (!TYPES.contains(type)) {
      return;
    }
    String finalName = el.getString(FINAL_NAME);
    if (finalName == null || finalName.isBlank()) {
      return;
    }
    String staging = el.getString("name");
    if (staging == null || staging.isBlank()) {
      staging = DesignDxl.designName(el.getString("dxl", ""));
    }
    if (staging == null || staging.isBlank()) {
      throw new KeepExceptionServer(
          "staged %s missing staging name for hide-variant finalize to %s", type, finalName);
    }
    if (staging.equals(finalName)) {
      return;
    }

    Optional<? extends DesignElement.NamedDesignElement> primary =
        findExactTitle(db, type, finalName.trim());
    if (primary.isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing before hide-variant clone from staging %s",
          type, finalName, staging);
    }

    int before = countExactTitle(db, type, finalName.trim());
    Document twin;
    try {
      twin = primary.get().getDocument().copyToDatabase(db);
      if (twin == null) {
        throw new KeepExceptionServer(
            "copyToDatabase returned null for %s %s", type, finalName);
      }
      twin.save();
    } catch (KeepExceptionServer e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "Hide-variant %s copyToDatabase for %s failed: %s", type, finalName, message);
    }
    int afterCopy = countExactTitle(db, type, finalName.trim());
    if (afterCopy <= before) {
      throw new KeepExceptionServer(
          "Hide-variant %s copyToDatabase for %s did not create a same-title sibling (before=%d after=%d)",
          type, finalName, before, afterCopy);
    }

    final String stagingName = staging.trim();
    try {
      // Use the staged incoming DXL, not a live re-export. DesignElementLookup.exportDxl
      // resolves framesets with getFrameset(name), and a staging re-export can already have
      // nested framesets flattened by Domino.
      String stagingDxl = el.getString("dxl", "");
      if (stagingDxl == null || stagingDxl.isBlank()) {
        stagingDxl =
            DesignElementLookup.exportDxl(db, type, stagingName)
                .orElseThrow(
                    () ->
                        new KeepExceptionServer(
                            "%s %s missing before hide-variant body replace", type, stagingName));
      }
      DxlExporter exporter = DxlExportOptions.create(db);
      String twinDxl = exporter.exportDocument(twin);
      String body =
          DesignDxl.withName(DesignDxl.forNewNote(stagingDxl), finalName.trim(), dxlRoots(type));
      // Do not restore FINAL_ALIAS on the sibling. AliasCollisionFix already kept any shared
      // token on the primary; putting it back here re-collapses the pair by alias match.
      body = DesignDxl.withAlias(body, null);
      body = prepareIncomingBody(db, type, body);
      String toImport = DesignUpsert.preserveIdentity(body, twinDxl);
      DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
      if ("frameset".equals(type)) {
        String warn =
            DesignElementImport.finishFramesetRepair(
                importer,
                db,
                finalName.trim(),
                toImport,
                CommentUpdate.preserve(
                    DesignElementLookup.existingComment(db, type, finalName.trim())));
        if (warn != null && !warn.isBlank()) {
          throw new KeepExceptionServer(
              "Hide-variant frameset repair for %s failed: %s", finalName, warn);
        }
      } else {
        DxlImportFixes.afterImport(db, type, finalName.trim(), toImport);
      }
    } catch (KeepExceptionServer e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "Hide-variant %s clone body replace for %s failed: %s", type, finalName, message);
    }

    try {
      DesignElementImport.deleteOne(db, type, stagingName);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "Hide-variant %s staging delete %s failed: %s", type, stagingName, message);
    }

    if (countExactTitle(db, type, finalName.trim()) < 2) {
      throw new KeepExceptionServer(
          "%s %s expected ≥2 hide variants after clone finalize (from %s)",
          type, finalName, stagingName);
    }
  }

  private static String prepareIncomingBody(Database db, String type, String dxl) {
    return DxlImportFixes.prepareIncoming(db, type, dxl);
  }

  private static int countExactTitle(Database db, String type, String want) {
    Stream<? extends DesignElement.NamedDesignElement> stream = namedStream(db, type);
    if (stream == null || want == null) {
      return 0;
    }
    int n = 0;
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        if (titleMatches(type, el.getTitle(), want)) {
          n++;
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
    return n;
  }

  private static int distinctHides(List<Integer> idxs, List<String> hides) {
    Set<String> s = new HashSet<>();
    for (int i : idxs) {
      s.add(hides.get(i));
    }
    return s.size();
  }

  private static void claimHides(
      Map<String, Set<String>> claimed,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream,
      Database db) {
    if (stream == null) {
      return;
    }
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        String name = el.getTitle();
        if ("agent".equals(type)) {
          name = DesignDxl.unwrapAgentTitle(name);
        }
        if (name == null || name.isBlank()) {
          continue;
        }
        String hide = hideFromDocument(db, el.getDocument());
        String key = type + "\0" + name.trim();
        claimed.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(hide);
      } catch (RuntimeException skipped) {
        // continue
      }
    }
  }

  /**
   * Live hide fingerprint for NSF claims. Prefer exported DXL {@code hide=} so the key matches
   * incoming {@link #hideKey}; fall back to {@code $Flags} client bits when export fails.
   */
  static String hideFromDocument(Database db, Document doc) {
    if (doc == null) {
      return "";
    }
    try {
      Database use = db;
      if (use == null) {
        use = doc.getParentDatabase();
      }
      if (use != null) {
        String dxl = DxlExportOptions.create(use).exportDocument(doc);
        return hideKey(dxl);
      }
    } catch (Exception ignored) {
      // Fall through to $Flags.
    }
    return HideClient.hideFromFlags(itemText(doc, "$Flags"));
  }

  private static String itemText(Document doc, String itemName) {
    try {
      var values = doc.getItemValue(itemName);
      if (values != null && !values.isEmpty() && values.get(0) != null) {
        String text = values.get(0).toString().trim();
        return text.isEmpty() ? null : text;
      }
    } catch (Exception ignored) {
      // missing
    }
    return null;
  }

  private static Optional<? extends DesignElement.NamedDesignElement> findExactTitle(
      Database db, String type, String want) {
    Stream<? extends DesignElement.NamedDesignElement> stream = namedStream(db, type);
    if (stream == null || want == null) {
      return Optional.empty();
    }
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        if (titleMatches(type, el.getTitle(), want)) {
          return Optional.of(el);
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
    return Optional.empty();
  }

  static boolean titleMatches(String type, String title, String want) {
    if (title == null || want == null) {
      return false;
    }
    String t = title.trim();
    if ("agent".equals(type)) {
      t = DesignDxl.unwrapAgentTitle(t);
    }
    return t != null && t.equals(want);
  }

  static Stream<? extends DesignElement.NamedDesignElement> namedStream(
      Database db, String type) {
    try {
      var design = db.getDesign();
      return switch (type) {
        case "form" -> design.getForms();
        case "page" -> design.getPages();
        case "frameset" -> design.getFramesets();
        case "view" -> design.getViews();
        case "folder" -> design.getFolders();
        case "subform" -> design.getSubforms();
        case "agent" -> design.getAgents();
        case "outline" -> design.getOutlines();
        case "navigator" -> design.getNavigators();
        case "scriptlibrary" ->
            design.getScriptLibraries().filter(el -> !WebServices.isConsumer(el.getDocument()));
        case "sharedfield" -> design.getSharedFields();
        case "sharedcolumn" -> design.getSharedColumns();
        case "image" -> design.getImageResources();
        default -> null;
      };
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static String[] dxlRoots(String type) {
    return switch (type) {
      case "form" -> new String[] {"form"};
      case "page" -> new String[] {"page"};
      case "frameset" -> new String[] {"frameset"};
      case "view" -> new String[] {"view"};
      case "folder" -> new String[] {"folder"};
      case "subform" -> new String[] {"subform"};
      case "agent" -> new String[] {"agent"};
      case "outline" -> new String[] {"outline"};
      case "navigator" -> new String[] {"navigator", "note"};
      case "scriptlibrary" -> new String[] {"scriptlibrary"};
      case "sharedfield" -> new String[] {"sharedfield"};
      case "sharedcolumn" -> new String[] {"sharedcolumn"};
      case "image" -> new String[] {"imageresource"};
      default -> new String[] {type};
    };
  }

  private static String stagingName(int seq, String finalName) {
    String staging = "kyberhide" + seq + "x" + Integer.toHexString(finalName.hashCode());
    // CustomControls.isCustomControl requires $TITLE to end in .xsp.
    if (finalName != null && finalName.toLowerCase(Locale.ROOT).endsWith(".xsp")) {
      staging += ".xsp";
    }
    return staging;
  }
}
