package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DbProperties;
import com.hcl.domino.design.DesignAgent;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.Frameset;
import com.hcl.domino.design.Navigator;
import com.hcl.domino.design.ScriptLibrary;
import com.hcl.domino.design.SharedActions;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/**
 * Import of one design element, and delete of one bulk note.
 *
 * <p>Each import goes through {@link DxlDesignPatch}, which drops {@code replicaid}, and through
 * {@link DesignAccess} when the element needs a privilege checkbox. Export of the same notes is
 * {@link DesignElementExport}.
 */
final class DesignElementImport {

  private static final Logger LOG = KyberLog.of(DesignElementImport.class);

  /**
   * When false, skip per-note LotusScript compile. Chunked {@code PUT /import} sets this on every
   * chunk except the last, then {@code compileAll} runs once.
   */
  private static final ThreadLocal<Boolean> COMPILE_AFTER_WRITE =
      ThreadLocal.withInitial(() -> true);

  private DesignElementImport() {}

  static void setCompileAfterWrite(boolean compile) {
    COMPILE_AFTER_WRITE.set(compile);
  }

  static void clearCompileAfterWrite() {
    COMPILE_AFTER_WRITE.remove();
  }

  /**
   * Delete one bulk/residual design note by name. Used by {@code PUT /import} when an element has
   * {@code "delete": true}. A nameless note is named {@code unid:} plus the note id, the same name
   * the export uses.
   */
  static JsonObject deleteOne(Database db, String type, String name) throws Exception {
    return deleteOne(db, type, name, null);
  }

  /**
   * Delete by name. DXL with a UNID or {@code hide=} removes that one sibling. A name-only delete
   * still drains same-title notes one lookup at a time. Refusing that walk panicked nrestapi.
   */
  static JsonObject deleteOne(Database db, String type, String name, String dxl) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if (!DesignBulkTypes.isKnown(t)) {
      throw new KeepExceptionWrongDataRequest("Unknown design element type: " + type);
    }
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest("name is required to delete");
    }
    if (HideSiblings.supports(t) && HideSiblings.hasSelector(dxl)) {
      HideSiblings.require(db, t, name.trim(), null, dxl).delete();
      KyberLog.info(
          LOG, "delete type=" + t + " name=" + name + " count=1 selector nsf=" + KyberLog.nsf(db));
      return new JsonObject()
          .put("success", true)
          .put("type", t)
          .put("deleted", 1)
          .put("name", name);
    }
    int deleted = 0;
    // Prefer typed Domino design lookup (O(title)). BulkOnlyNotes.find historically scanned
    // ALLNONDATA + allItems per note — that blocked Vert.x workers for minutes on large NSFs
    // (teamrm145 HideVariant staging delete → HTTP 408 → restapi quit/load PANIC).
    boolean typedOk = true;
    while (deleted < 50 && typedOk) {
      try {
        DesignElementLookup.deleteNamed(db, t, name);
        deleted++;
      } catch (KeepExceptionNotFound e) {
        break;
      } catch (KeepExceptionWrongDataRequest e) {
        typedOk = false;
      }
    }
    if (deleted == 0 && !typedOk) {
      while (deleted < 50) {
        Optional<BulkOnlyNotes.Entry> entry = BulkOnlyNotes.find(db, t, name);
        if (entry.isEmpty()) {
          entry = BulkOnlyNotes.find(db, "", name);
        }
        if (entry.isEmpty()) {
          break;
        }
        entry.get().document().delete();
        deleted++;
      }
    }
    if (deleted == 0) {
      throw new KeepExceptionNotFound(t + " not found: " + name);
    }
    KyberLog.info(
        LOG,
        "delete type=" + t + " name=" + name + " count=" + deleted + " nsf=" + KyberLog.nsf(db));
    return new JsonObject()
        .put("success", true)
        .put("type", t)
        .put("deleted", deleted)
        .put("name", name);
  }

  /**
   * Import one element. Returns result object with success/type/name/log.
   *
   * @param session logged-in KEEP session used for privilege checks; may be null
   */
  static JsonObject importOne(
      DxlImporter importer, Database db, String type, String dxl, KeepJnxSession session)
      throws Exception {
    return importOne(importer, db, type, dxl, session, DxlDesignPatch.Mode.UPSERT, null);
  }

  static JsonObject importOne(
      DxlImporter importer,
      Database db,
      String type,
      String dxl,
      KeepJnxSession session,
      DxlDesignPatch.Mode mode)
      throws Exception {
    return importOne(importer, db, type, dxl, session, mode, null);
  }

  /**
   * Importer-only pass used by {@code POST /validate}. Applies the same DXL prep and {@link
   * DxlDesignPatch} path as {@link #importOne}, without privilege checks, signing, or compile. The
   * database must be a throwaway NSF — never the validate target.
   */
  static void dryRunImport(
      DxlImporter importer, Database db, String type, String dxl, String preferredName)
      throws Exception {
    String raw = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
    if ("launchsettings".equals(raw)) {
      if (dxl == null || dxl.isBlank()) {
        throw new KeepExceptionWrongDataRequest("dxl is required for type launchsettings");
      }
      DxlDesignPatch.importLaunchSettings(importer, dxl, db);
      return;
    }
    String t = DesignBulkTypes.normalize(type);
    if ("dbicon".equals(t)) {
      t = "image";
    }
    if (!DesignBulkTypes.isKnown(t)) {
      throw new KeepExceptionWrongDataRequest("Unknown design element type: " + type);
    }
    if (dxl == null || dxl.isBlank()) {
      throw new KeepExceptionWrongDataRequest("dxl is required for type " + t);
    }
    DxlDesignPatch.Mode mode = DxlDesignPatch.Mode.UPSERT;
    switch (t) {
      case "acl" -> {
        DesignDxl.requireRootOnly(dxl, "acl");
        DxlDesignPatch.importAcl(importer, dxl, db);
      }
      case "applicationproperties" -> {
        String root = DesignDxl.requireRootOnlyReturningLocalName(dxl, "note", "database");
        if ("database".equalsIgnoreCase(root)) {
          DxlDesignPatch.importWithDbProperties(importer, dxl, db, mode);
        } else {
          DxlDesignPatch.importDesign(importer, dxl, db, mode);
        }
      }
      case "sharedactions" -> {
        dxl = DesignDxl.ensureSharedActionsDxl(dxl, preferredName);
        DesignDxl.requireSharedActionsSingleton(DesignDxl.requireSharedActionsName(dxl));
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "sharedfield" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "subform", "form", "page" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "frameset" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "view", "folder" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "agent", "databasescript", "scriptlibrary", "about", "using", "navigator" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, JavaDesignCompile.dxlForImport(t, dxl), db, mode);
      }
      case "webcontent" -> {
        String name =
            DesignDxl.requireDesignName(
                dxl, "note", "fileresource", "navigator", "webservice", "agent", "appletresource");
        WebContent.requireOutsideWebInf(name);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "javasource" -> {
        dxl = JavaSourceKinds.alignToFileName(DxlImportFixes.prepareIncoming(db, t, dxl));
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      case "image" -> {
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
      }
      default -> DxlDesignPatch.importDesign(importer, dxl, db, mode);
    }
  }

  static JsonObject importOne(
      DxlImporter importer,
      Database db,
      String type,
      String dxl,
      KeepJnxSession session,
      DxlDesignPatch.Mode mode,
      String preferredName)
      throws Exception {
    String t = type == null ? "" : type.trim().toLowerCase(java.util.Locale.ROOT);
    if ("launchsettings".equals(t)) {
      if (dxl == null || dxl.isBlank()) {
        throw new KeepExceptionWrongDataRequest("dxl is required for type launchsettings");
      }
      if (session != null) {
        DesignAccess.requireWritePrivileges(session, db, "applicationproperties", dxl);
      }
      DxlDesignPatch.importLaunchSettings(importer, dxl, db);
      return new JsonObject().put("success", true).put("type", "launchsettings");
    }
    t = DesignBulkTypes.normalize(type);
    if ("dbicon".equals(t)) {
      t = "image";
    }
    if (!DesignBulkTypes.isKnown(t)) {
      throw new KeepExceptionWrongDataRequest("Unknown design element type: " + type);
    }
    if (dxl == null || dxl.isBlank()) {
      throw new KeepExceptionWrongDataRequest("dxl is required for type " + t);
    }
    if (mode == null) {
      mode = DxlDesignPatch.Mode.UPSERT;
    }
    if (session != null) {
      DesignAccess.requireWritePrivileges(session, db, t, dxl);
    }

    String name = null;
    CommentUpdate comments =
        CommentUpdate.preserve(
            DesignElementLookup.existingComment(db, t, DesignDxl.designName(dxl), dxl));
    WriteTrace trace = new WriteTrace();

    switch (t) {
      case "acl" -> {
        DesignDxl.requireRootOnly(dxl, "acl");
        DxlDesignPatch.importAcl(importer, dxl, db);
      }
      case "applicationproperties" -> {
        String root = DesignDxl.requireRootOnlyReturningLocalName(dxl, "note", "database");
        if ("database".equalsIgnoreCase(root)) {
          DxlDesignPatch.importWithDbProperties(importer, dxl, db, mode);
        } else {
          DxlDesignPatch.importDesign(importer, dxl, db, mode);
        }
        DbProperties props = db.getDesign().getDatabaseProperties();
        if (props == null || props.getDocument() == null) {
          throw new KeepExceptionServer(
              "Application Properties missing after DXL import; cannot sign");
        }
        trace.accept(safeSign(props, dxl, comments));
      }
      case "about" -> {
        DesignDxl.requireRootOnly(dxl, "helpaboutdocument");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        AboutDocument el =
            db.getDesign()
                .getAboutDocument()
                .orElseThrow(() ->
                    new KeepExceptionServer("AboutDocument missing after DXL import; cannot sign"));
        if (dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
          compileLotusScript(el, "AboutDocument", "about");
        }
        trace.accept(safeSign(el, dxl, comments));
      }
      case "using" -> {
        DesignDxl.requireRootOnly(dxl, "helpusingdocument");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        UsingDocument el =
            db.getDesign()
                .getUsingDocument()
                .orElseThrow(() ->
                    new KeepExceptionServer("UsingDocument missing after DXL import; cannot sign"));
        if (dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
          compileLotusScript(el, "UsingDocument", "using");
        }
        trace.accept(safeSign(el, dxl, comments));
      }
      case "sharedactions" -> {
        dxl = DesignDxl.ensureSharedActionsDxl(dxl, preferredName);
        name = DesignDxl.requireSharedActionsName(dxl);
        DesignDxl.requireSharedActionsSingleton(name);
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        final String sharedActionsName = name;
        SharedActions el =
            SharedActionsNotes.find(db, sharedActionsName)
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "SharedActions %s missing after DXL import; cannot sign",
                        sharedActionsName));
        compileIfLotusScript(dxl, el, "SharedActions", sharedActionsName);
        trace.accept(safeSign(el, dxl, comments));
      }
      case "databasescript" -> {
        DesignDxl.requireRootOnly(dxl, "databasescript");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        DatabaseScriptLibrary el =
            db.getDesign()
                .getDatabaseScriptLibrary()
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "DatabaseScript missing after DXL import; cannot sign"));
        compileIfLotusScript(dxl, el, "DatabaseScript", "databasescript");
        trace.accept(safeSign(el, dxl, comments));
      }
      case "image" -> {
        name = DesignDxl.requireRootName(dxl, "imageresource");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        if (DesignElementLookup.isDbIconName(name)) {
          DbIcon.allowDesignRefresh(db);
          WorkspaceIcon.sync(db, importer, dxl);
        }
        trace.accept(
            signNamed(db.getDesign().getImageResource(name), "ImageResource", name, dxl, comments));
      }
      case "fileresource" -> {
        name = DesignDxl.requireRootName(dxl, "fileresource");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(
            signNamed(db.getDesign().getFileResource(name), "FileResource", name, dxl, comments));
      }
      case "stylesheet" -> {
        name = DesignDxl.requireRootName(dxl, "stylesheetresource");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(
            signNamed(db.getDesign().getStyleSheet(name), "StyleSheet", name, dxl, comments));
      }
      case "theme" -> {
        name = DesignDxl.requireDesignName(dxl, "theme", "note");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(signNamed(db.getDesign().getTheme(name), "Theme", name, dxl, comments));
      }
      case "scriptlibrary" -> {
        name = DesignDxl.requireRootName(dxl, "scriptlibrary");
        DesignCrud.refuseCrossKindName(db, "scriptlibrary", name);
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, JavaDesignCompile.dxlForImport(t, dxl), db, mode);
        Optional<ScriptLibrary> lib = DesignElementLookup.scriptLibrary(db, name);
        if (dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
          compileLotusScript(lib.orElse(null), "ScriptLibrary", name);
          trace.accept(signNamed(lib, "ScriptLibrary", name, dxl, comments));
        } else if (dxl.toLowerCase(Locale.ROOT).contains("<javaproject")
            && !dxl.contains("%%object%%.jar")) {
          // Design-element sign() stores an empty %%object%%.jar. Sign the note document instead.
          trace.accept(signRawNote(lib, "ScriptLibrary", name, dxl, comments));
        } else {
          // Design-element sign/save rewrites the library and drops JavaScript, SSJS and Java.
          trace.accept(signRawNote(lib, "ScriptLibrary", name, dxl, comments));
        }
      }
      case "sharedfield" -> {
        name = DesignDxl.requireRootName(dxl, "sharedfield");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> sharedField = db.getDesign().getSharedField(name);
        compileIfLotusScript(dxl, sharedField.orElse(null), "SharedField", name);
        trace.accept(signNamed(sharedField, "SharedField", name, dxl, comments));
      }
      case "sharedcolumn" -> {
        name = DesignDxl.requireRootName(dxl, "sharedcolumn");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> sharedColumn = db.getDesign().getSharedColumn(name);
        compileIfLotusScript(dxl, sharedColumn.orElse(null), "SharedColumn", name);
        trace.accept(signNamed(sharedColumn, "SharedColumn", name, dxl, comments));
      }
      case "subform" -> {
        name = DesignDxl.requireRootName(dxl, "subform");
        // Nested <table> inside <tablerow> is left alone by TableDxlFix (see wrapOrphanRuns).
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> subform = db.getDesign().getSubform(name);
        compileIfLotusScript(dxl, subform.orElse(null), "Subform", name);
        trace.accept(signNamed(subform, "Subform", name, dxl, comments));
      }
      case "form" -> {
        name = DesignDxl.requireRootName(dxl, "form");
        // Same tablerow orphans as subforms (e.g. OpenNTF GlobalOptions + <compositedata>).
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> form = db.getDesign().getForm(name);
        compileIfLotusScript(dxl, form.orElse(null), "Form", name);
        trace.accept(signNamed(form, "Form", name, dxl, comments));
      }
      case "page" -> {
        name = DesignDxl.requireRootName(dxl, "page");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> page = db.getDesign().getPage(name);
        compileIfLotusScript(dxl, page.orElse(null), "Page", name);
        trace.accept(signNamed(page, "Page", name, dxl, comments));
      }
      case "outline" -> {
        name = DesignDxl.requireRootName(dxl, "outline");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> outline = db.getDesign().getOutline(name);
        compileIfLotusScript(dxl, outline.orElse(null), "Outline", name);
        trace.accept(signNamed(outline, "Outline", name, dxl, comments));
      }
      case "frameset" -> {
        name = DesignDxl.requireRootName(dxl, "frameset");
        // Domino export can emit empty nested <frameset …/>; importer rejects those (6925).
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        // Sign after DxlImportFixes (column/row repair must land before the signature).
      }
      case "view" -> {
        name = DesignDxl.requireRootName(dxl, "view");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> view = db.getDesign().getView(name);
        if (view.isEmpty()) {
          String alias = DesignDxl.rootAlias(dxl);
          if (alias != null && !alias.isBlank()) {
            view = db.getDesign().getView(alias.trim());
          }
        }
        if (view.isEmpty()) {
          view = findViewByTitle(db, name);
        }
        compileIfLotusScript(dxl, view.orElse(null), "View", name);
        trace.accept(signNamed(view, "View", name, dxl, comments));
      }
      case "folder" -> {
        name = DesignDxl.requireRootName(dxl, "folder");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<? extends DesignElement> folder = db.getDesign().getFolder(name);
        compileIfLotusScript(dxl, folder.orElse(null), "Folder", name);
        trace.accept(signNamed(folder, "Folder", name, dxl, comments));
      }
      case "agent" -> {
        name = DesignDxl.requireRootName(dxl, "agent");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, JavaDesignCompile.dxlForImport(t, dxl), db, mode);
        Optional<DesignAgent> agent = db.getDesign().getAgent(name);
        if (dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
          compileLotusScript(agent.orElse(null), "Agent", name);
        }
        if (dxl.toLowerCase(Locale.ROOT).contains("<javaproject")) {
          // Design-element sign() stores an empty %%object%%.jar. Sign the note document instead.
          trace.accept(signRawNote(agent, "Agent", name, dxl, comments));
        } else {
          trace.accept(signNamed(agent, "Agent", name, dxl, comments));
        }
      }
      case "customcontrol" -> {
        String requested = DesignDxl.requireDesignName(dxl, "note", "fileresource");
        dxl = prepareXspWrite(db, "customcontrol", requested, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        CustomControls.Entry entry =
            CustomControls.find(db, requested)
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "CustomControl %s missing after DXL import; cannot sign", requested));
        name = entry.name();
        XPagesCompile.applyAfterImport(importer, db, "customcontrol", name);
        // Design-element sign/save rewrites the note and drops $ClassData0.
        SignOutcome signed =
            signRawNote(
                CustomControls.find(db, name)
                    .flatMap(found -> CustomControls.asDesignElement(db, found.document())),
                "CustomControl",
                name,
                dxl,
                comments);
        dropOrphanXspClasses(
            CustomControls.find(db, name)
                .flatMap(found -> CustomControls.asDesignElement(db, found.document())));
        trace.accept(signed);
      }
      case "webservice" -> {
        String requested =
            DesignDxl.requireDesignName(dxl, "note", "fileresource", "webservice", "agent");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        WebServices.Entry entry =
            WebServices.find(db, WebServices.Kind.PROVIDER, requested)
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "WebServiceProvider %s missing after DXL import; cannot sign", requested));
        name = entry.name();
        final String resolvedName = name;
        DesignElement el =
            WebServices.asDesignElement(db, entry.document())
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "WebServiceProvider %s not loadable as DesignElement after import",
                        resolvedName));
        if (WebServices.isLotusScript(db, entry.document(), WebServices.Kind.PROVIDER)
            || WebServices.isLotusScriptDxl(dxl, WebServices.Kind.PROVIDER)) {
          compileLotusScript(el, "WebServiceProvider", name);
        }
        trace.accept(signWebServiceNote(db, WebServices.Kind.PROVIDER, name, dxl, comments));
      }
      case "webserviceconsumer" -> {
        String requested =
            DesignDxl.requireDesignName(dxl, "note", "fileresource", "scriptlibrary", "webservice");
        DesignCrud.refuseCrossKindName(db, "webserviceconsumer", requested);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        WebServices.Entry entry =
            WebServices.find(db, WebServices.Kind.CONSUMER, requested)
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "WebServiceConsumer %s missing after DXL import; cannot sign", requested));
        name = entry.name();
        final String resolvedName = name;
        DesignElement el =
            WebServices.asDesignElement(db, entry.document())
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "WebServiceConsumer %s not loadable as DesignElement after import",
                        resolvedName));
        if (WebServices.isLotusScript(db, entry.document(), WebServices.Kind.CONSUMER)
            || WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER)) {
          compileLotusScript(el, "WebServiceConsumer", name);
        }
        trace.accept(signWebServiceNote(db, WebServices.Kind.CONSUMER, name, dxl, comments));
      }
      case "xpage" -> {
        name = DesignDxl.requireDesignName(dxl, "note", "fileresource", "xpage");
        dxl = prepareXspWrite(db, "xpage", name, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        XPagesCompile.applyAfterImport(importer, db, "xpage", name);
        // Document.sign keeps $ClassData0. Design-element save is the path that drops it.
        SignOutcome signed =
            signRawNote(db.getDesign().getXPage(name), "XPage", name, dxl, comments);
        dropOrphanXspClasses(db.getDesign().getXPage(name));
        trace.accept(signed);
      }
      case "wiringproperties" -> {
        name = DesignDxl.requireDesignName(dxl, "note", "fileresource");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(
            signNamed(
                db.getDesign().getWiringPropertiesElement(name),
                "WiringProperties",
                name,
                dxl,
                comments));
      }
      case "compositeapplication" -> {
        name = DesignDxl.requireDesignName(dxl, "note", "fileresource");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(
            signNamed(
                db.getDesign().getCompositeApplication(name),
                "CompositeApplication",
                name,
                dxl,
                comments));
      }
      case "compositecomponent" -> {
        name = DesignDxl.requireDesignName(dxl, "note", "fileresource");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        trace.accept(
            signNamed(
                db.getDesign().getCompositeComponent(name),
                "CompositeComponent",
                name,
                dxl,
                comments));
      }
      case "dataconnection" -> {
        String requestedDc =
            DesignDxl.requireDesignName(dxl, "dataconnection", "note", "fileresource");
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        BulkOnlyNotes.Entry entry =
            BulkOnlyNotes.find(db, "dataconnection", requestedDc)
                .orElseThrow(() ->
                    new KeepExceptionServer(
                        "dataconnection %s missing after DXL import; cannot sign", requestedDc));
        name = entry.name();
        final String resolvedName = name;
        Optional<DesignElement> elOpt = BulkOnlyNotes.asDesignElement(db, entry.document());
        if (elOpt.isPresent()) {
          trace.accept(safeSign(elOpt.get(), dxl, comments));
        } else {
          trace.accept(
              signStampedDocument(entry.document(), "dataconnection", resolvedName, dxl, comments));
        }
      }
      case "navigator" -> {
        name = DesignDxl.requireDesignName(dxl, "navigator", "note");
        dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        Optional<Navigator> navigator = db.getDesign().getNavigator(name);
        if (dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
          compileLotusScript(navigator.orElse(null), "Navigator", name);
        }
        trace.accept(signNamed(navigator, "Navigator", name, dxl, comments));
      }
      case "jar",
          "applet",
          "javasource",
          "webcontent",
          "xspproperties",
          "xpagesresource",
          "designnote" -> {
        String requested =
            "designnote".equals(t)
                ? DesignDxl.designNameOrPreferred(
                    dxl,
                    preferredName,
                    "note",
                    "fileresource",
                    "navigator",
                    "webservice",
                    "agent",
                    "appletresource")
                : DesignDxl.requireDesignName(
                    dxl,
                    "note",
                    "fileresource",
                    "navigator",
                    "webservice",
                    "agent",
                    "appletresource");
        if ("webcontent".equals(t)) {
          WebContent.requireOutsideWebInf(requested);
        }
        if ("webcontent".equals(t)
            || "xspproperties".equals(t)
            || "xpagesresource".equals(t)
            || "designnote".equals(t)
            || "javasource".equals(t)) {
          dxl = DxlImportFixes.prepareIncoming(db, t, dxl);
        }
        if ("javasource".equals(t)) {
          dxl = JavaSourceKinds.alignToFileName(dxl);
        }
        DxlDesignPatch.importDesign(importer, dxl, db, mode);
        final String bulkType = t;
        Optional<BulkOnlyNotes.Entry> found = BulkOnlyNotes.find(db, bulkType, requested);
        if (found.isEmpty() && "designnote".equals(bulkType)) {
          // Replication formulas and other residual notes often import without a stable
          // BulkOnlyNotes identity; treat as soft success (same spirit as LotusScript compile).
          name = requested;
          trace.warningOnly(
              String.format(
                  Locale.ROOT, "designnote %s missing after DXL import; skipped sign", requested));
        } else {
          BulkOnlyNotes.Entry entry =
              found.orElseThrow(() ->
                  new KeepExceptionServer(
                      "%s %s missing after DXL import; cannot sign", bulkType, requested));
          name = entry.name();
          final String resolvedName = name;
          Optional<DesignElement> elOpt = BulkOnlyNotes.asDesignElement(db, entry.document());
          if (elOpt.isPresent()) {
            trace.accept(safeSign(elOpt.get(), dxl, comments));
          } else {
            // Residual notes may not map to a JNX DesignElement; sign the document directly
            trace.accept(
                signStampedDocument(entry.document(), bulkType, resolvedName, dxl, comments));
          }
        }
      }
      default -> throw new KeepExceptionWrongDataRequest("Unsupported type: " + t);
    }

    // Domino DXL gaps corrected in one place — see docs/dxl-roundtrip-fixes.md
    String afterWarn = DxlImportFixes.afterImport(importer, db, t, name, dxl);
    // Hide-variant staging notes are renamed kyberhide*; repair runs after clone REPLACE.
    boolean hideStaging = name != null && name.startsWith("kyberhide");
    if ("frameset".equals(t) && name != null && !hideStaging) {
      String warn = finishFramesetRepair(importer, db, name, dxl, comments);
      if (warn != null && !warn.isBlank()) {
        throw new KeepExceptionServer("frameset repair failed for %s: %s", name, warn);
      }
    } else if (afterWarn != null && !afterWarn.isBlank() && !hideStaging) {
      throw new KeepExceptionServer("%s", afterWarn);
    }

    JsonObject result = new JsonObject().put("success", true).put("type", t);
    if (name != null) {
      result.put("name", name);
    }
    if (trace.signWarning != null && !trace.signWarning.isBlank()) {
      result.put("signWarning", trace.signWarning);
      KyberLog.warn(
          LOG,
          "import signWarning type="
              + t
              + " name="
              + name
              + " nsf="
              + KyberLog.nsf(db)
              + " "
              + trace.signWarning);
    }
    KyberLog.fine(
        LOG,
        "import ok type="
            + t
            + (name == null ? "" : " name=" + name)
            + " mode="
            + mode
            + " nsf="
            + KyberLog.nsf(db));
    return result;
  }

  static List<JsonObject> sortForImport(JsonArray elements) throws KeepExceptionWrongDataRequest {
    List<JsonObject> list = new ArrayList<>();
    if (elements == null) {
      return list;
    }
    for (int i = 0; i < elements.size(); i++) {
      Object o = elements.getValue(i);
      if (!(o instanceof JsonObject jo)) {
        throw new KeepExceptionWrongDataRequest("elements[" + i + "] must be an object");
      }
      list.add(jo);
    }
    list.sort(
        Comparator.comparingInt(
                (JsonObject jo) -> DesignBulkTypes.importOrder(jo.getString("type")))
            .thenComparing(jo -> jo.getString("name", ""), String.CASE_INSENSITIVE_ORDER));
    return list;
  }

  private static void compileIfLotusScript(String dxl, DesignElement el, String label, String name)
      throws KeepExceptionServer {
    if (dxl != null && dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
      compileLotusScript(el, label, name);
    }
  }

  /**
   * Compile LotusScript so a later run executes this source, not an empty module.
   *
   * <p>Soft-fails on compile errors: the DXL note is already stored. Per-note compile often fails
   * when {@code Use} dependencies are not imported yet; bulk {@link
   * DesignLotusScriptCompile#compileAll} retries in dependency order afterwards. Hard-failing here
   * made round-trip report false import failures for otherwise valid agents/libraries.
   */
  private static void compileLotusScript(DesignElement el, String label, String name)
      throws KeepExceptionServer {
    if (el == null) {
      throw new KeepExceptionServer("%s %s missing after DXL import; cannot compile", label, name);
    }
    if (!Boolean.TRUE.equals(COMPILE_AFTER_WRITE.get())) {
      return;
    }
    try {
      Document doc = el.getDocument();
      doc.compileLotusScript();
      doc.save();
    } catch (Exception ignored) {
      // Soft-fail — see method javadoc.
    }
  }

  /**
   * Keep live XPage source and classes when a REPLACE omitted them and the page source did not
   * change. Drop stale classes when the incoming source changed so compile can rebuild them.
   */
  private static String prepareXspWrite(Database db, String type, String name, String dxl) {
    if (db == null || name == null || name.isBlank() || dxl == null || dxl.isBlank()) {
      return dxl;
    }
    try {
      Optional<String> live = DesignElementLookup.exportDxl(db, type, name);
      if (live.isEmpty()) {
        return XPagesCompiled.alignClassIdentity(dxl);
      }
      return XPagesCompiled.prepareWrite(dxl, live.get());
    } catch (Exception e) {
      KyberLog.warn(
          LOG, "XPages prepare skipped type=" + type + " name=" + name + " " + e.getMessage());
      return dxl;
    }
  }

  /**
   * A compiled XPage whose {@code $ClassData0} did not survive import makes HTTP look up that item
   * and answer 404. The page source is still in {@code $FileData}. Dropping the orphan class items
   * lets the XPages runtime compile the page after the design is signed.
   */
  private static void dropOrphanXspClasses(Optional<? extends DesignElement> opt)
      throws KeepExceptionServer {
    if (opt.isEmpty()) {
      return;
    }
    try {
      Document doc = opt.get().getDocument();
      if (doc.hasItem("$ClassData0")) {
        return;
      }
      boolean dropped = false;
      if (doc.hasItem("$ClassIndexItem")) {
        doc.removeItem("$ClassIndexItem");
        dropped = true;
      }
      for (int i = 0; i < 8; i++) {
        for (String prefix : new String[] {"$ClassData", "$ClassSize"}) {
          String item = prefix + i;
          if (doc.hasItem(item)) {
            doc.removeItem(item);
            dropped = true;
          }
        }
      }
      if (!dropped) {
        return;
      }
      doc.sign();
      doc.save();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String lower = message.toLowerCase(Locale.ROOT);
      if (lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc")) {
        return;
      }
      throw new KeepExceptionServer("XPages class cleanup failed: %s", message);
    }
  }

  /**
   * HTTP web services check the note signature. Design-element sign and GET {@code wassignedby} can
   * both look signed while {@code ?WSDL} still returns {@code Document is not signed}.
   */
  private static SignOutcome signWebServiceNote(
      Database db, WebServices.Kind kind, String name, String dxl, CommentUpdate comments)
      throws KeepExceptionServer {
    String label = kind == WebServices.Kind.PROVIDER ? "WebServiceProvider" : "WebServiceConsumer";
    WebServices.Entry entry =
        WebServices.find(db, kind, name)
            .orElseThrow(() ->
                new KeepExceptionServer(
                    "%s %s missing after DXL import; cannot sign", label, name));
    try {
      Document doc = entry.document();
      comments.apply(doc, dxl);
      doc.sign();
      doc.save();
      if (!liveSigned(doc)) {
        throw new KeepExceptionServer("%s %s is not signed", label, name);
      }
      return SignOutcome.signed();
    } catch (KeepExceptionServer e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("%s %s sign failed: %s", label, name, message);
    }
  }

  private static boolean liveSigned(Document doc) {
    if (doc == null) {
      return false;
    }
    try {
      if (doc.isSigned()) {
        return true;
      }
    } catch (Exception ignored) {
      // Fall through to verifySignature.
    }
    try {
      Document.SignatureData data = doc.verifySignature();
      return data != null && data.getSigner() != null && !data.getSigner().isBlank();
    } catch (Exception ignored) {
      return false;
    }
  }

  /** Sign the note itself. Design-element save drops non-LotusScript library source. */
  private static SignOutcome signRawNote(
      Optional<? extends DesignElement> opt,
      String label,
      String name,
      String dxl,
      CommentUpdate comments)
      throws KeepExceptionServer {
    return writeRawNote(opt, label, name, dxl, comments, true);
  }

  private static SignOutcome writeRawNote(
      Optional<? extends DesignElement> opt,
      String label,
      String name,
      String dxl,
      CommentUpdate comments,
      boolean sign)
      throws KeepExceptionServer {
    DesignElement el =
        opt.orElseThrow(() ->
            new KeepExceptionServer("%s %s missing after DXL import; cannot sign", label, name));
    try {
      Document doc = el.getDocument();
      comments.apply(doc, dxl);
      if (sign) {
        doc.sign();
      }
      doc.save();
      return SignOutcome.signed();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String lower = message.toLowerCase(Locale.ROOT);
      if (lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc")) {
        return SignOutcome.failed(message);
      }
      throw new KeepExceptionServer("Sign failed: %s", message);
    }
  }

  private static Optional<? extends DesignElement> findViewByTitle(Database db, String name) {
    if (db == null || name == null || name.isBlank()) {
      return Optional.empty();
    }
    String wanted = name.trim();
    try {
      return db.getDesign()
          .getViews()
          .filter(v -> {
            try {
              String title = v.getTitle();
              if (title != null && title.equalsIgnoreCase(wanted)) {
                return true;
              }
              // Domino folder-style names: match last segment or alias-style underscore form
              if (title != null) {
                int slash = Math.max(title.lastIndexOf('\\'), title.lastIndexOf('/'));
                if (slash >= 0 && title.substring(slash + 1).equalsIgnoreCase(wanted)) {
                  return true;
                }
              }
              return wanted.equalsIgnoreCase(title);
            } catch (Exception e) {
              return false;
            }
          })
          .map(v -> (DesignElement) v)
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /**
   * Sign rebuilds {@code $FrameSet}. Re-import this note's DXL by UNID, then re-apply sizes.
   * Hide-variant finalize must run the same repair: REPLACE of the clone otherwise leaves nested
   * framesets empty after {@link FramesetDxlFix#applyAfterImport}.
   */
  static String finishFramesetRepair(
      DxlImporter importer, Database db, String name, String dxl, CommentUpdate comments) {
    if (importer == null || db == null || name == null || name.isBlank() || dxl == null) {
      return null;
    }
    CommentUpdate stamp = comments != null ? comments : CommentUpdate.preserve(null);
    String warning = DxlImportFixes.afterImport(db, "frameset", name, dxl);
    Optional<Frameset> live = FramesetDxlFix.findImported(db, name, dxl);
    try {
      // Sign after the first size repair so the signature covers repaired layout when possible.
      // Resolve by UNID / title+hide: getFrameset(name) hits the wrong hide-variant sibling.
      SignOutcome signed = signNamed(live, "Frameset", name, dxl, stamp);
      if (signed.warning() != null) {
        warning = warning == null ? signed.warning() : warning + "; " + signed.warning();
      }
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      warning = warning == null ? message : warning + "; " + message;
    }
    warning = replaceFramesetDxl(importer, db, name, dxl, warning, true);
    // Last REPLACE can drop hide='mobile'. Restore $Flags after size repair.
    String hideWarn = FramesetDxlFix.restoreClientHide(db, name, dxl);
    if (hideWarn != null && !hideWarn.isBlank()) {
      warning = warning == null ? hideWarn : warning + "; " + hideWarn;
    }
    // Hide restore and layout save can rewrite signed items. Cover the final note.
    try {
      live = FramesetDxlFix.findImported(db, name, dxl);
      SignOutcome signed = signNamed(live, "Frameset", name, dxl, stamp);
      if (signed.warning() != null) {
        warning = warning == null ? signed.warning() : warning + "; " + signed.warning();
      }
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      warning = warning == null ? message : warning + "; " + message;
    }
    // Sign rebuilds $FrameSet. Re-apply DXL sizes after the last sign so columns/rows survive.
    String afterSign = DxlImportFixes.afterImport(db, "frameset", name, dxl);
    if (afterSign != null && !afterSign.isBlank()) {
      warning = warning == null ? afterSign : warning + "; " + afterSign;
    }
    // Sign and JNX size save flatten nested framesets and can rewrite columns/rows.
    // REPLACE the incoming DXL last so nest and sizes survive. Do not sign after that REPLACE.
    live = FramesetDxlFix.findImported(db, name, dxl);
    String liveDxl = live.isPresent() ? FramesetDxlFix.exportDxl(db, live.get()) : null;
    if (liveDxl == null
        || !FramesetDxlFix.nestMatches(liveDxl, dxl)
        || !FramesetDxlFix.sizeFingerprint(liveDxl).equals(FramesetDxlFix.sizeFingerprint(dxl))) {
      warning = replaceFramesetDxl(importer, db, name, dxl, warning, false);
      hideWarn = FramesetDxlFix.restoreClientHide(db, name, dxl);
      if (hideWarn != null && !hideWarn.isBlank()) {
        warning = warning == null ? hideWarn : warning + "; " + hideWarn;
      }
    }
    return FramesetDxlFix.withoutSignatureWarnings(warning);
  }

  private static String replaceFramesetDxl(
      DxlImporter importer,
      Database db,
      String name,
      String dxl,
      String warning,
      boolean repairSizes) {
    try {
      String prepared = DxlImportFixes.prepareIncoming(db, "frameset", dxl);
      Optional<Frameset> live = FramesetDxlFix.findImported(db, name, dxl);
      String existing = live.isPresent() ? FramesetDxlFix.exportDxl(db, live.get()) : null;
      String toImport =
          existing != null ? DesignUpsert.preserveIdentity(prepared, existing) : prepared;
      DxlDesignPatch.Mode repairMode =
          NoteIds.unidFromDxl(toImport) != null
              ? DxlDesignPatch.Mode.REPLACE
              : DxlDesignPatch.Mode.UPSERT;
      DxlDesignPatch.importDesign(importer, toImport, db, repairMode);
      if (repairSizes) {
        String again = DxlImportFixes.afterImport(db, "frameset", name, toImport);
        if (again != null && !again.isBlank()) {
          warning = warning == null ? again : warning + "; " + again;
        }
      }
    } catch (Exception e) {
      String ignored = DxlImportFixes.afterImport(db, "frameset", name, dxl);
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      warning = warning == null ? message : warning + "; " + message;
      if (ignored != null && !ignored.isBlank()) {
        warning = warning + "; " + ignored;
      }
    }
    return warning;
  }

  private static SignOutcome signNamed(
      Optional<? extends DesignElement> opt,
      String label,
      String name,
      String dxl,
      CommentUpdate comments)
      throws KeepExceptionServer {
    DesignElement el =
        opt.orElseThrow(() ->
            new KeepExceptionServer("%s %s missing after DXL import; cannot sign", label, name));
    return safeSign(el, dxl, comments);
  }

  /** Sign + save. Soft-fails on inconsistent DXL signatures (0x2dc) so bulk import can continue. */
  private static SignOutcome signStampedDocument(
      Document doc, String type, String name, String dxl, CommentUpdate comments)
      throws KeepExceptionServer {
    try {
      comments.apply(doc, dxl);
      doc.sign();
      doc.save();
      return SignOutcome.signed();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String lower = message.toLowerCase(Locale.ROOT);
      if (lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc")) {
        try {
          doc.save();
        } catch (Exception ignored) {
          // imported DXL may still be usable unsigned
        }
        return SignOutcome.failed(message);
      }
      throw new KeepExceptionServer("%s %s sign failed: %s", type, name, message);
    }
  }

  private static SignOutcome safeSign(DesignElement el, String dxl, CommentUpdate comments)
      throws KeepExceptionServer {
    try {
      comments.apply(el, dxl);
      el.sign();
      el.save();
      return SignOutcome.signed();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String lower = message.toLowerCase(Locale.ROOT);
      if (lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc")) {
        try {
          el.save();
        } catch (Exception ignored) {
          // imported DXL may still be usable unsigned
        }
        return SignOutcome.failed(message);
      }
      throw new KeepExceptionServer("Sign failed: %s", message);
    }
  }

  private record SignOutcome(String warning) {
    private static SignOutcome signed() {
      return new SignOutcome(null);
    }

    private static SignOutcome failed(String warning) {
      return new SignOutcome(warning);
    }
  }

  private static final class WriteTrace {
    private String signWarning;

    private void accept(SignOutcome outcome) {
      if (outcome == null) {
        return;
      }
      if (outcome.warning() != null && !outcome.warning().isBlank()) {
        signWarning = outcome.warning();
      }
    }

    private void warningOnly(String warning) {
      signWarning = warning;
    }
  }
}
