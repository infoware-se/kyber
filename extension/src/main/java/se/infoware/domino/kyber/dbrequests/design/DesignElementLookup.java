package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.Frameset;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.keep.exceptions.ErrorClassification;
import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/** Existence checks and DXL export for design CRUD create/update modes. */
final class DesignElementLookup {

  private static final Logger LOG = KyberLog.of(DesignElementLookup.class);

  static final String DBICON_NAME = "$DBIcon";

  private DesignElementLookup() {}

  static boolean exists(Database db, String type, String name) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if (DesignBulkTypes.isSingleton(t) || "dbicon".equals(t)) {
      return existsSingleton(db, t);
    }
    if (name == null || name.isBlank()) {
      return false;
    }
    String n = name.trim();
    if ("webcontent".equals(t)) {
      WebContent.requireOutsideWebInf(n);
    }
    if ("image".equals(t)) {
      normalizeImageNameCheck(n);
    }
    return switch (t) {
      case "form" -> db.getDesign().getForm(n).isPresent();
      case "page" -> db.getDesign().getPage(n).isPresent();
      case "outline" -> db.getDesign().getOutline(n).isPresent();
      case "frameset" -> {
        try {
          yield db.getDesign().getFrameset(n).isPresent();
        } catch (RuntimeException e) {
          yield false;
        }
      }
      case "view" -> db.getDesign().getView(n).isPresent();
      case "folder" -> db.getDesign().getFolder(n).isPresent();
      case "subform" -> db.getDesign().getSubform(n).isPresent();
      case "sharedfield" -> db.getDesign().getSharedField(n).isPresent();
      case "sharedcolumn" -> db.getDesign().getSharedColumn(n).isPresent();
      case "sharedactions" -> SharedActionsNotes.find(db, n).isPresent();
      case "agent" -> db.getDesign().getAgent(n).isPresent();
      case "scriptlibrary" -> scriptLibrary(db, n).isPresent();
      case "image" -> db.getDesign().getImageResource(n).isPresent();
      case "dbicon" -> db.getDesign().getImageResource(DBICON_NAME).isPresent();
      case "fileresource" -> db.getDesign().getFileResource(n).isPresent();
      case "stylesheet" -> db.getDesign().getStyleSheet(n).isPresent();
      case "theme" -> db.getDesign().getTheme(n).isPresent();
      case "jar",
          "applet",
          "javasource",
          "dataconnection",
          "webcontent",
          "xpagesresource",
          "designnote" ->
          BulkOnlyNotes.find(db, t, n).isPresent();
      case "navigator" -> db.getDesign().getNavigator(n).isPresent();
      case "xpage" -> db.getDesign().getXPage(n).isPresent();
      case "customcontrol" -> CustomControls.find(db, n).isPresent();
      case "webservice" -> WebServices.find(db, WebServices.Kind.PROVIDER, n).isPresent();
      case "webserviceconsumer" -> WebServices.find(db, WebServices.Kind.CONSUMER, n).isPresent();
      case "wiringproperties" -> db.getDesign().getWiringPropertiesElement(n).isPresent();
      case "compositeapplication" -> db.getDesign().getCompositeApplication(n).isPresent();
      case "compositecomponent" -> db.getDesign().getCompositeComponent(n).isPresent();
      default -> throw new KeepExceptionWrongDataRequest("Unsupported type for exists: " + t);
    };
  }

  static boolean existsSingleton(Database db, String type) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    return switch (t) {
      case "about" -> db.getDesign().getAboutDocument().isPresent();
      case "using" -> db.getDesign().getUsingDocument().isPresent();
      case "databasescript" -> db.getDesign().getDatabaseScriptLibrary().isPresent();
      case "xspproperties" ->
          BulkOnlyNotes.find(db, "xspproperties", "WEB-INF/xsp.properties").isPresent();
      case "dbicon" -> db.getDesign().getImageResource(DBICON_NAME).isPresent();
      case "applicationproperties" -> {
        var props = db.getDesign().getDatabaseProperties();
        yield props != null && props.getDocument() != null;
      }
      case "acl" -> true;
      default -> throw new KeepExceptionWrongDataRequest("Unsupported singleton: " + t);
    };
  }

  /**
   * Comment currently stored on the named note, or null when the note is missing or has none.
   * Failures are ignored so a write can continue and leave the imported comment as it is.
   */
  static String existingComment(Database db, String type, String name) {
    try {
      String t = DesignBulkTypes.normalize(type);
      String lookup = name;
      if ("dbicon".equals(t) || (name != null && DBICON_NAME.equalsIgnoreCase(name.trim()))) {
        t = "dbicon";
        lookup = DBICON_NAME;
      }
      if (!exists(db, t, lookup)) {
        return null;
      }
      return exportDxl(db, t, lookup, null).map(DesignPayload::commentText).orElse(null);
    } catch (Exception e) {
      return null;
    }
  }

  static String existingComment(Database db, String type, String name, String hintDxl) {
    try {
      String t = DesignBulkTypes.normalize(type);
      String lookup = name;
      if ("dbicon".equals(t) || (name != null && DBICON_NAME.equalsIgnoreCase(name.trim()))) {
        t = "dbicon";
        lookup = DBICON_NAME;
      }
      if (!exists(db, t, lookup)) {
        return null;
      }
      return exportDxl(db, t, lookup, hintDxl).map(DesignPayload::commentText).orElse(null);
    } catch (Exception e) {
      return null;
    }
  }

  static Optional<String> exportDxl(Database db, String type, String name) throws Exception {
    return exportDxl(db, type, name, null);
  }

  static Optional<String> exportDxl(Database db, String type, String name, String hintDxl)
      throws Exception {
    String t = DesignBulkTypes.normalize(type);
    DxlExporter exporter = DxlExportOptions.create(db);
    if ("webcontent".equals(t)) {
      WebContent.requireOutsideWebInf(name);
    }
    if ("image".equals(t)) {
      normalizeImageNameCheck(name);
    }
    if ("dbicon".equals(t)) {
      Optional<? extends DesignElement> opt = db.getDesign().getImageResource(DBICON_NAME);
      return exportDoc(exporter, opt.map(DesignElement::getDocument));
    }
    if (DesignBulkTypes.isSingleton(t)) {
      return exportSingleton(db, t, exporter);
    }
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }
    String n = name.trim();
    return switch (t) {
      case "form",
          "page",
          "outline",
          "frameset",
          "view",
          "folder",
          "subform",
          "sharedfield",
          "sharedcolumn",
          "agent",
          "scriptlibrary",
          "image",
          "navigator" ->
          exportHideSibling(db, exporter, t, n, hintDxl);
      case "sharedactions" ->
          exportDoc(exporter, SharedActionsNotes.find(db, n).map(DesignElement::getDocument));
      case "fileresource" ->
          exportDoc(exporter, db.getDesign().getFileResource(n).map(DesignElement::getDocument));
      case "stylesheet" ->
          exportDoc(exporter, db.getDesign().getStyleSheet(n).map(DesignElement::getDocument));
      case "theme" ->
          exportDoc(exporter, db.getDesign().getTheme(n).map(DesignElement::getDocument));
      case "xpage" ->
          exportDoc(exporter, db.getDesign().getXPage(n).map(DesignElement::getDocument));
      case "wiringproperties" ->
          exportDoc(
              exporter,
              db.getDesign().getWiringPropertiesElement(n).map(DesignElement::getDocument));
      case "compositeapplication" ->
          exportDoc(
              exporter, db.getDesign().getCompositeApplication(n).map(DesignElement::getDocument));
      case "compositecomponent" ->
          exportDoc(
              exporter, db.getDesign().getCompositeComponent(n).map(DesignElement::getDocument));
      case "customcontrol" ->
          exportDoc(exporter, CustomControls.find(db, n).map(CustomControls.Entry::document));
      case "webservice" ->
          exportDoc(
              exporter,
              WebServices.find(db, WebServices.Kind.PROVIDER, n).map(WebServices.Entry::document));
      case "webserviceconsumer" ->
          exportDoc(
              exporter,
              WebServices.find(db, WebServices.Kind.CONSUMER, n).map(WebServices.Entry::document));
      case "jar",
          "applet",
          "javasource",
          "dataconnection",
          "webcontent",
          "xpagesresource",
          "designnote" ->
          exportDoc(exporter, BulkOnlyNotes.find(db, t, n).map(BulkOnlyNotes.Entry::document));
      default -> Optional.empty();
    };
  }

  static String repairExportedDxl(Database db, String type, String name, String dxl) {
    String repaired = SharedColumnDxlFix.restoreExportedDxl(db, type, name, dxl);
    if ("image".equals(type)) {
      return ImageDxlFix.restoreExportedDxl(repaired, name);
    }
    return JavaDesignCompile.restoreExportedDxl(db, type, name, repaired);
  }

  /**
   * Resolve one frameset. {@code hide} {@code null} means the query omitted {@code client=} and
   * {@code hide=}: a unique title is enough, several hide siblings are a conflict. Incoming DXL
   * UNID or {@code hide=} wins over the query when present.
   */
  static Frameset requireFrameset(Database db, String name, String hide, String dxl)
      throws Exception {
    DesignElement el = HideSiblings.require(db, "frameset", name, hide, dxl);
    if (el instanceof Frameset fs) {
      return fs;
    }
    throw new KeepExceptionNotFound("Frameset not found: " + name);
  }

  private static Optional<String> exportHideSibling(
      Database db, DxlExporter exporter, String type, String name, String hintDxl)
      throws Exception {
    try {
      String hint =
          hintDxl != null && !hintDxl.isBlank() ? hintDxl : HideSiblings.hintDxl(type, name, null);
      Optional<DesignElement> found = HideSiblings.find(db, type, name, hint);
      if (found.isPresent()) {
        return exportDoc(exporter, Optional.of(found.get().getDocument()));
      }
      if (HideSiblings.countByTitle(db, type, name) > 1) {
        return Optional.empty();
      }
      return switch (type) {
        case "form" ->
            exportDoc(exporter, db.getDesign().getForm(name).map(DesignElement::getDocument));
        case "page" ->
            exportDoc(exporter, db.getDesign().getPage(name).map(DesignElement::getDocument));
        case "outline" ->
            exportDoc(exporter, db.getDesign().getOutline(name).map(DesignElement::getDocument));
        case "frameset" ->
            exportDoc(exporter, db.getDesign().getFrameset(name).map(DesignElement::getDocument));
        case "view" ->
            exportDoc(exporter, db.getDesign().getView(name).map(DesignElement::getDocument));
        case "folder" ->
            exportDoc(exporter, db.getDesign().getFolder(name).map(DesignElement::getDocument));
        case "subform" ->
            exportDoc(exporter, db.getDesign().getSubform(name).map(DesignElement::getDocument));
        case "sharedfield" ->
            exportDoc(
                exporter, db.getDesign().getSharedField(name).map(DesignElement::getDocument));
        case "sharedcolumn" ->
            exportDoc(
                exporter, db.getDesign().getSharedColumn(name).map(DesignElement::getDocument));
        case "agent" ->
            exportDoc(exporter, db.getDesign().getAgent(name).map(DesignElement::getDocument));
        case "scriptlibrary" ->
            exportDoc(exporter, scriptLibrary(db, name).map(DesignElement::getDocument));
        case "image" ->
            exportDoc(
                exporter, db.getDesign().getImageResource(name).map(DesignElement::getDocument));
        case "navigator" ->
            exportDoc(exporter, db.getDesign().getNavigator(name).map(DesignElement::getDocument));
        default -> Optional.empty();
      };
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  /** Delete one named design note; {@link KeepExceptionNotFound} when missing. */
  static void deleteNamed(Database db, String type, String name) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if ("image".equals(t)) {
      normalizeImageNameCheck(name);
    }
    if (HideSiblings.supports(t)
        && name != null
        && HideSiblings.countByTitle(db, t, name.trim()) > 1) {
      // Same-hide copies: Domino's name getter returns one note, so the caller drains the group.
      boolean removed =
          switch (t) {
            case "form" -> deleteOpt(db.getDesign().getForm(name.trim()));
            case "page" -> deleteOpt(db.getDesign().getPage(name.trim()));
            case "outline" -> deleteOpt(db.getDesign().getOutline(name.trim()));
            case "frameset" -> deleteOpt(db.getDesign().getFrameset(name.trim()));
            case "view" -> deleteOpt(db.getDesign().getView(name.trim()));
            case "folder" -> deleteOpt(db.getDesign().getFolder(name.trim()));
            case "subform" -> deleteOpt(db.getDesign().getSubform(name.trim()));
            case "sharedfield" -> deleteOpt(db.getDesign().getSharedField(name.trim()));
            case "sharedcolumn" -> deleteOpt(db.getDesign().getSharedColumn(name.trim()));
            case "agent" -> deleteOpt(db.getDesign().getAgent(name.trim()));
            case "scriptlibrary" -> deleteOpt(scriptLibrary(db, name.trim()));
            case "image" -> deleteOpt(db.getDesign().getImageResource(name.trim()));
            case "navigator" -> deleteOpt(db.getDesign().getNavigator(name.trim()));
            default -> false;
          };
      if (!removed) {
        throw new KeepExceptionNotFound(typeLabel(t) + " not found: " + name);
      }
      return;
    }
    deleteNamed(db, type, name, null, false);
  }

  static void deleteNamed(Database db, String type, String name, String hide, boolean hideSpecified)
      throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest(typeLabel(t) + " name is required");
    }
    if ("image".equals(t)) {
      normalizeImageNameCheck(name);
    }
    if ("webcontent".equals(t)) {
      WebContent.requireOutsideWebInf(name);
    }
    String n = name.trim();
    boolean removed =
        switch (t) {
          case "form",
              "page",
              "outline",
              "frameset",
              "view",
              "folder",
              "subform",
              "sharedfield",
              "sharedcolumn",
              "agent",
              "scriptlibrary",
              "image",
              "navigator" -> {
            try {
              if (hideSpecified) {
                HideSiblings.require(db, t, n, hide, null).delete();
                yield true;
              }
              if (HideSiblings.ambiguous(db, t, n)) {
                throw KeepException.status(
                    typeLabel(t) + " name is shared by hide variants; pass client=: " + n,
                    ErrorClassification.CONFLICT);
              }
              yield deleteHideFallback(db, t, n);
            } catch (KeepException e) {
              throw e;
            } catch (RuntimeException e) {
              yield false;
            }
          }
          case "sharedactions" -> {
            var opt = SharedActionsNotes.find(db, n);
            if (opt.isEmpty()) {
              yield false;
            }
            opt.get().delete();
            yield true;
          }
          case "fileresource" -> deleteOpt(db.getDesign().getFileResource(n));
          case "stylesheet" -> deleteOpt(db.getDesign().getStyleSheet(n));
          case "theme" -> deleteOpt(db.getDesign().getTheme(n));
          case "xpage" -> deleteOpt(db.getDesign().getXPage(n));
          case "wiringproperties" -> deleteOpt(db.getDesign().getWiringPropertiesElement(n));
          case "compositeapplication" -> deleteOpt(db.getDesign().getCompositeApplication(n));
          case "compositecomponent" -> deleteOpt(db.getDesign().getCompositeComponent(n));
          case "customcontrol" -> {
            var opt = CustomControls.find(db, n);
            if (opt.isEmpty()) {
              yield false;
            }
            var el = CustomControls.asDesignElement(db, opt.get().document());
            if (el.isPresent()) {
              el.get().delete();
            } else {
              opt.get().document().delete();
            }
            yield true;
          }
          case "webservice" -> {
            var opt = WebServices.find(db, WebServices.Kind.PROVIDER, n);
            if (opt.isEmpty()) {
              yield false;
            }
            var el = WebServices.asDesignElement(db, opt.get().document());
            if (el.isPresent()) {
              el.get().delete();
            } else {
              opt.get().document().delete();
            }
            yield true;
          }
          case "webserviceconsumer" -> {
            var opt = WebServices.find(db, WebServices.Kind.CONSUMER, n);
            if (opt.isEmpty()) {
              yield false;
            }
            var el = WebServices.asDesignElement(db, opt.get().document());
            if (el.isPresent()) {
              el.get().delete();
            } else {
              opt.get().document().delete();
            }
            yield true;
          }
          case "jar",
              "applet",
              "javasource",
              "dataconnection",
              "webcontent",
              "xpagesresource",
              "designnote" -> {
            ResidualDesign.delete(db, t, n);
            yield true;
          }
          default -> throw new KeepExceptionWrongDataRequest("Unsupported type for delete: " + t);
        };
    if (!removed) {
      throw new KeepExceptionNotFound(typeLabel(t) + " not found: " + n);
    }
    KyberLog.info(LOG, "delete type=" + t + " name=" + n + " nsf=" + KyberLog.nsf(db));
  }

  private static boolean deleteHideFallback(Database db, String type, String name)
      throws Exception {
    return switch (type) {
      case "form" -> deleteOpt(db.getDesign().getForm(name));
      case "page" -> deleteOpt(db.getDesign().getPage(name));
      case "outline" -> deleteOpt(db.getDesign().getOutline(name));
      case "frameset" -> deleteOpt(db.getDesign().getFrameset(name));
      case "view" -> deleteOpt(db.getDesign().getView(name));
      case "folder" -> deleteOpt(db.getDesign().getFolder(name));
      case "subform" -> deleteOpt(db.getDesign().getSubform(name));
      case "sharedfield" -> deleteOpt(db.getDesign().getSharedField(name));
      case "sharedcolumn" -> deleteOpt(db.getDesign().getSharedColumn(name));
      case "agent" -> deleteOpt(db.getDesign().getAgent(name));
      case "scriptlibrary" -> deleteOpt(scriptLibrary(db, name));
      case "image" -> deleteOpt(db.getDesign().getImageResource(name));
      case "navigator" -> deleteOpt(db.getDesign().getNavigator(name));
      default -> false;
    };
  }

  /** Named script-library lookup that ignores Web Service Consumer notes. */
  static Optional<com.hcl.domino.design.ScriptLibrary> scriptLibrary(Database db, String name) {
    if (db == null || name == null || name.isBlank()) {
      return Optional.empty();
    }
    Optional<com.hcl.domino.design.ScriptLibrary> lib =
        db.getDesign().getScriptLibrary(name.trim());
    if (lib.isEmpty() || WebServices.isConsumer(lib.get().getDocument())) {
      return Optional.empty();
    }
    return lib;
  }

  private static boolean deleteOpt(Optional<? extends DesignElement> opt) throws Exception {
    if (opt.isEmpty()) {
      return false;
    }
    opt.get().delete();
    return true;
  }

  private static Optional<String> exportDoc(
      DxlExporter exporter, Optional<? extends com.hcl.domino.data.Document> doc) throws Exception {
    if (doc.isEmpty()) {
      return Optional.empty();
    }
    com.hcl.domino.data.Document note = doc.get();
    String dxl = exporter.exportDocument(note);
    if (DesignDxl.rootLocalName(dxl) == null) {
      dxl = ResidualDesign.fallbackNoteDxl(note);
    }
    Database parent = null;
    try {
      parent = note.getParentDatabase();
    } catch (Exception ignored) {
      parent = null;
    }
    String root = DesignDxl.rootLocalName(dxl);
    String type = root == null ? "" : root.toLowerCase(Locale.ROOT);
    if ("imageresource".equals(type)) {
      type = "image";
    }
    String repaired = repairExportedDxl(parent, type, DesignDxl.designName(dxl), dxl);
    return Optional.of(SignatureDxlFix.restoreExportedDxl(note, repaired));
  }

  private static Optional<String> exportSingleton(Database db, String type, DxlExporter exporter)
      throws Exception {
    return switch (type) {
      case "about" ->
          exportDoc(exporter, db.getDesign().getAboutDocument().map(AboutDocument::getDocument));
      case "using" ->
          exportDoc(exporter, db.getDesign().getUsingDocument().map(UsingDocument::getDocument));
      case "databasescript" ->
          exportDoc(
              exporter,
              db.getDesign().getDatabaseScriptLibrary().map(DatabaseScriptLibrary::getDocument));
      case "xspproperties" ->
          exportDoc(
              exporter,
              BulkOnlyNotes.find(db, "xspproperties", "WEB-INF/xsp.properties")
                  .map(BulkOnlyNotes.Entry::document));
      case "dbicon" ->
          exportDoc(
              exporter,
              db.getDesign().getImageResource(DBICON_NAME).map(DesignElement::getDocument));
      default -> Optional.empty();
    };
  }

  static boolean isDbIconName(String name) {
    return name != null && DBICON_NAME.equalsIgnoreCase(name.trim());
  }

  static String normalizeImageNameCheck(String name) throws KeepExceptionWrongDataRequest {
    if (isDbIconName(name)) {
      throw new KeepExceptionWrongDataRequest(
          "$DBIcon is a singleton - use /dbicon instead of /images");
    }
    return name;
  }

  static String typeLabel(String type) {
    String t = DesignBulkTypes.normalize(type);
    if (t.isEmpty()) {
      return type;
    }
    return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
  }
}
