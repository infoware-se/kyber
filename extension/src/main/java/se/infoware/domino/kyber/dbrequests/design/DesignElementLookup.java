package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlExporter;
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
      case "scriptlibrary" -> db.getDesign().getScriptLibrary(n).isPresent();
      case "image" -> db.getDesign().getImageResource(n).isPresent();
      case "dbicon" -> db.getDesign().getImageResource(DBICON_NAME).isPresent();
      case "fileresource" -> db.getDesign().getFileResource(n).isPresent();
      case "stylesheet" -> db.getDesign().getStyleSheet(n).isPresent();
      case "theme" -> db.getDesign().getTheme(n).isPresent();
      case "jar", "applet", "javasource", "dataconnection", "webcontent", "xpagesresource",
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
      case "xspproperties" -> BulkOnlyNotes.find(db, "xspproperties", "WEB-INF/xsp.properties").isPresent();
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
      if ("dbicon".equals(t)
          || (name != null && DBICON_NAME.equalsIgnoreCase(name.trim()))) {
        t = "dbicon";
        lookup = DBICON_NAME;
      }
      if (!exists(db, t, lookup)) {
        return null;
      }
      return exportDxl(db, t, lookup).map(DesignPayload::commentText).orElse(null);
    } catch (Exception e) {
      return null;
    }
  }

  static Optional<String> exportDxl(Database db, String type, String name) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    DxlExporter exporter = DxlExportOptions.create(db);
    if ("dbicon".equals(t) || (name != null && DBICON_NAME.equalsIgnoreCase(name.trim()))) {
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
      case "form" -> exportDoc(exporter, db.getDesign().getForm(n).map(DesignElement::getDocument));
      case "page" -> exportDoc(exporter, db.getDesign().getPage(n).map(DesignElement::getDocument));
      case "outline" ->
          exportDoc(exporter, db.getDesign().getOutline(n).map(DesignElement::getDocument));
      case "frameset" -> {
        try {
          Optional<com.hcl.domino.design.Frameset> found =
              FramesetDxlFix.findImported(db, n, "<frameset name='" + n + "'/>");
          if (found.isPresent()) {
            yield exportDoc(exporter, Optional.of(found.get().getDocument()));
          }
          yield exportDoc(
              exporter, db.getDesign().getFrameset(n).map(DesignElement::getDocument));
        } catch (RuntimeException e) {
          yield Optional.empty();
        }
      }
      case "view" -> exportDoc(exporter, db.getDesign().getView(n).map(DesignElement::getDocument));
      case "folder" ->
          exportDoc(exporter, db.getDesign().getFolder(n).map(DesignElement::getDocument));
      case "subform" ->
          exportDoc(exporter, db.getDesign().getSubform(n).map(DesignElement::getDocument));
      case "sharedfield" ->
          exportDoc(exporter, db.getDesign().getSharedField(n).map(DesignElement::getDocument));
      case "sharedcolumn" ->
          exportDoc(exporter, db.getDesign().getSharedColumn(n).map(DesignElement::getDocument));
      case "sharedactions" ->
          exportDoc(
              exporter, SharedActionsNotes.find(db, n).map(DesignElement::getDocument));
      case "agent" ->
          exportDoc(exporter, db.getDesign().getAgent(n).map(DesignElement::getDocument));
      case "scriptlibrary" ->
          exportDoc(exporter, db.getDesign().getScriptLibrary(n).map(DesignElement::getDocument));
      case "image" ->
          exportDoc(exporter, db.getDesign().getImageResource(n).map(DesignElement::getDocument));
      case "fileresource" ->
          exportDoc(exporter, db.getDesign().getFileResource(n).map(DesignElement::getDocument));
      case "stylesheet" ->
          exportDoc(exporter, db.getDesign().getStyleSheet(n).map(DesignElement::getDocument));
      case "theme" ->
          exportDoc(exporter, db.getDesign().getTheme(n).map(DesignElement::getDocument));
      case "navigator" ->
          exportDoc(exporter, db.getDesign().getNavigator(n).map(DesignElement::getDocument));
      case "xpage" ->
          exportDoc(exporter, db.getDesign().getXPage(n).map(DesignElement::getDocument));
      case "wiringproperties" ->
          exportDoc(
              exporter,
              db.getDesign().getWiringPropertiesElement(n).map(DesignElement::getDocument));
      case "compositeapplication" ->
          exportDoc(
              exporter,
              db.getDesign().getCompositeApplication(n).map(DesignElement::getDocument));
      case "compositecomponent" ->
          exportDoc(
              exporter,
              db.getDesign().getCompositeComponent(n).map(DesignElement::getDocument));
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
      case "jar", "applet", "javasource", "dataconnection", "webcontent", "xpagesresource",
              "designnote" ->
          exportDoc(exporter, BulkOnlyNotes.find(db, t, n).map(BulkOnlyNotes.Entry::document));
      default -> Optional.empty();
    };
  }

  /** Delete one named design note; {@link KeepExceptionNotFound} when missing. */
  static void deleteNamed(Database db, String type, String name) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest(typeLabel(t) + " name is required");
    }
    String n = name.trim();
    boolean removed =
        switch (t) {
          case "form" -> deleteOpt(db.getDesign().getForm(n));
          case "page" -> deleteOpt(db.getDesign().getPage(n));
          case "outline" -> deleteOpt(db.getDesign().getOutline(n));
          case "frameset" -> {
            try {
              yield deleteOpt(db.getDesign().getFrameset(n));
            } catch (RuntimeException e) {
              yield false;
            }
          }
          case "view" -> deleteOpt(db.getDesign().getView(n));
          case "folder" -> deleteOpt(db.getDesign().getFolder(n));
          case "subform" -> deleteOpt(db.getDesign().getSubform(n));
          case "sharedfield" -> deleteOpt(db.getDesign().getSharedField(n));
          case "sharedcolumn" -> deleteOpt(db.getDesign().getSharedColumn(n));
          case "sharedactions" -> {
            var opt = SharedActionsNotes.find(db, n);
            if (opt.isEmpty()) {
              yield false;
            }
            opt.get().delete();
            yield true;
          }
          case "agent" -> deleteOpt(db.getDesign().getAgent(n));
          case "scriptlibrary" -> deleteOpt(db.getDesign().getScriptLibrary(n));
          case "image" -> deleteOpt(db.getDesign().getImageResource(n));
          case "fileresource" -> deleteOpt(db.getDesign().getFileResource(n));
          case "stylesheet" -> deleteOpt(db.getDesign().getStyleSheet(n));
          case "theme" -> deleteOpt(db.getDesign().getTheme(n));
          case "navigator" -> deleteOpt(db.getDesign().getNavigator(n));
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
          case "jar", "applet", "javasource", "dataconnection", "webcontent", "xpagesresource",
                  "designnote" -> {
            ResidualDesign.delete(db, t, n);
            yield true;
          }
          default ->
              throw new KeepExceptionWrongDataRequest("Unsupported type for delete: " + t);
        };
    if (!removed) {
      throw new KeepExceptionNotFound(typeLabel(t) + " not found: " + n);
    }
    KyberLog.info(LOG, "delete type=" + t + " name=" + n + " nsf=" + KyberLog.nsf(db));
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
    return Optional.of(exporter.exportDocument(doc.get()));
  }

  private static Optional<String> exportSingleton(Database db, String type, DxlExporter exporter)
      throws Exception {
    return switch (type) {
      case "about" ->
          exportDoc(
              exporter, db.getDesign().getAboutDocument().map(AboutDocument::getDocument));
      case "using" ->
          exportDoc(
              exporter, db.getDesign().getUsingDocument().map(UsingDocument::getDocument));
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
              exporter, db.getDesign().getImageResource(DBICON_NAME).map(DesignElement::getDocument));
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
