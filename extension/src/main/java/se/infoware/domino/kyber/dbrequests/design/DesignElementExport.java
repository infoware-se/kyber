package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DbProperties;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.SharedActions;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlExporter;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Export of design notes as CRUD-identical DXL.
 *
 * <p>Data documents and agent run data ({@code document}, {@code agentdata}) are not included.
 * Import of the exported notes is {@link DesignElementImport}.
 */
final class DesignElementExport {

  private DesignElementExport() {}

  static JsonArray exportAll(Database db) throws Exception {
    return exportAll(db, null);
  }

  /**
   * @param skipped when non-null, receives {@code {type, name?, message}} for notes that were not
   *     written to the returned array. A typed export failure is omitted here when the same name is
   *     later exported (for example as {@code designnote}).
   */
  static JsonArray exportAll(Database db, JsonArray skipped) throws Exception {
    DxlExporter exporter = DxlExportOptions.create(db);
    JsonArray elements = new JsonArray();
    Set<String> exportedUnids = new HashSet<>();

    exportSingleton(
        elements,
        "acl",
        () -> {
          StringWriter sw = new StringWriter();
          exporter.exportACL(db, sw);
          String dxl = sw.toString();
          if (dxl == null || dxl.isBlank()) {
            return Optional.empty();
          }
          return Optional.of(dxl);
        });

    exportSingleton(
        elements,
        "applicationproperties",
        () -> {
          DbProperties props = db.getDesign().getDatabaseProperties();
          if (props == null || props.getDocument() == null) {
            return Optional.empty();
          }
          trackUnid(exportedUnids, props.getDocument());
          return Optional.of(exporter.exportDocument(props.getDocument()));
        });

    exportSingleton(
        elements,
        "about",
        () -> {
          Optional<AboutDocument> opt = db.getDesign().getAboutDocument();
          if (opt.isEmpty()) {
            return Optional.empty();
          }
          trackUnid(exportedUnids, opt.get().getDocument());
          return Optional.of(exporter.exportDocument(opt.get().getDocument()));
        });

    exportSingleton(
        elements,
        "using",
        () -> {
          Optional<UsingDocument> opt = db.getDesign().getUsingDocument();
          if (opt.isEmpty()) {
            return Optional.empty();
          }
          trackUnid(exportedUnids, opt.get().getDocument());
          return Optional.of(exporter.exportDocument(opt.get().getDocument()));
        });

    exportSharedActions(elements, db, exporter, exportedUnids);

    exportSingleton(
        elements,
        "databasescript",
        () -> {
          Optional<DatabaseScriptLibrary> opt = db.getDesign().getDatabaseScriptLibrary();
          if (opt.isEmpty()) {
            return Optional.empty();
          }
          trackUnid(exportedUnids, opt.get().getDocument());
          return Optional.of(exporter.exportDocument(opt.get().getDocument()));
        });

    exportLaunchSettings(elements, db, exporter, exportedUnids);

    try {
      Optional<? extends DesignElement> icon =
          db.getDesign().getImageResource(DesignElementLookup.DBICON_NAME);
      if (icon.isPresent()) {
        trackUnid(exportedUnids, icon.get().getDocument());
        String dxl = exporter.exportDocument(icon.get().getDocument());
        if (dxl != null && !dxl.isBlank()) {
          elements.add(exportedDbIcon(dxl, false));
        }
      }
    } catch (RuntimeException ignored) {
      // residual export can still pick the note up
    }

    exportNamed(
        elements, "image", db.getDesign().getImageResources(), exporter, exportedUnids, skipped);
    exportNamed(
        elements,
        "fileresource",
        db.getDesign().getFileResources(),
        exporter,
        exportedUnids,
        skipped);
    exportNamed(
        elements, "stylesheet", db.getDesign().getStyleSheets(), exporter, exportedUnids, skipped);
    exportNamed(elements, "theme", db.getDesign().getThemes(), exporter, exportedUnids, skipped);
    exportScriptLibraries(elements, db, exporter, exportedUnids, skipped);
    exportNamed(
        elements,
        "sharedfield",
        db.getDesign().getSharedFields(),
        exporter,
        exportedUnids,
        skipped);
    exportNamed(
        elements,
        "sharedcolumn",
        db.getDesign().getSharedColumns(),
        exporter,
        exportedUnids,
        skipped);
    exportNamed(
        elements, "subform", db.getDesign().getSubforms(), exporter, exportedUnids, skipped);
    exportNamed(elements, "form", db.getDesign().getForms(), exporter, exportedUnids, skipped);
    exportNamed(elements, "page", db.getDesign().getPages(), exporter, exportedUnids, skipped);
    exportNamed(
        elements, "outline", db.getDesign().getOutlines(), exporter, exportedUnids, skipped);
    exportNamedSafe(
        elements, "navigator", db.getDesign().getNavigators(), exporter, exportedUnids, skipped);
    // JNX FramesetImpl can throw on missing frameset version (Optional.empty); skip bad
    // notes so bulk GET continues — residual notes may still appear as designnote.
    exportNamedSafe(
        elements, "frameset", db.getDesign().getFramesets(), exporter, exportedUnids, skipped);
    exportNamed(elements, "view", db.getDesign().getViews(), exporter, exportedUnids, skipped);
    exportNamed(elements, "folder", db.getDesign().getFolders(), exporter, exportedUnids, skipped);
    exportNamed(elements, "agent", db.getDesign().getAgents(), exporter, exportedUnids, skipped);
    exportCustomControls(elements, db, exporter, exportedUnids);
    exportWebServices(elements, db, exporter, exportedUnids);
    exportNamed(elements, "xpage", db.getDesign().getXPages(), exporter, exportedUnids, skipped);
    exportNamedSafe(
        elements,
        "wiringproperties",
        db.getDesign().getWiringPropertiesElements(),
        exporter,
        exportedUnids,
        skipped);
    exportNamedSafe(
        elements,
        "compositeapplication",
        db.getDesign().getCompositeApplications(),
        exporter,
        exportedUnids,
        skipped);
    exportNamedSafe(
        elements,
        "compositecomponent",
        db.getDesign().getCompositeComponents(),
        exporter,
        exportedUnids,
        skipped);
    exportBulkOnly(elements, db, exporter, exportedUnids, skipped);
    forgetRecoveredSkips(elements, skipped);

    return elements;
  }

  /**
   * Type + name inventory without DXL bodies. Used for presence round-trip (second pass) so Domino
   * does not re-serialize every note. Keys align with {@link #exportAll} naming; hollow notes that
   * full export would skip may still appear here (harmless extras for presence KPI).
   */
  static JsonArray exportKeys(Database db) throws Exception {
    JsonArray elements = new JsonArray();
    Set<String> seenUnids = new HashSet<>();

    elements.add(keyElement("acl", null));
    try {
      DbProperties props = db.getDesign().getDatabaseProperties();
      if (props != null && props.getDocument() != null) {
        trackUnid(seenUnids, props.getDocument());
        elements.add(keyElement("applicationproperties", null));
      }
    } catch (RuntimeException ignored) {
      // continue
    }
    try {
      Optional<AboutDocument> about = db.getDesign().getAboutDocument();
      if (about.isPresent()) {
        trackUnid(seenUnids, about.get().getDocument());
        elements.add(keyElement("about", null));
      }
    } catch (RuntimeException ignored) {
      // continue
    }
    try {
      Optional<UsingDocument> using = db.getDesign().getUsingDocument();
      if (using.isPresent()) {
        trackUnid(seenUnids, using.get().getDocument());
        elements.add(keyElement("using", null));
      }
    } catch (RuntimeException ignored) {
      // continue
    }
    try {
      Optional<DatabaseScriptLibrary> script = db.getDesign().getDatabaseScriptLibrary();
      if (script.isPresent()) {
        trackUnid(seenUnids, script.get().getDocument());
        elements.add(keyElement("databasescript", null));
      }
    } catch (RuntimeException ignored) {
      // continue
    }
    addLaunchSettingsKey(elements, db, seenUnids);

    try {
      Optional<? extends DesignElement> icon =
          db.getDesign().getImageResource(DesignElementLookup.DBICON_NAME);
      if (icon.isPresent()) {
        trackUnid(seenUnids, icon.get().getDocument());
        elements.add(dbIconKey(false));
      }
    } catch (RuntimeException ignored) {
      // continue
    }

    for (SharedActions el : SharedActionsNotes.list(db)) {
      trackUnid(seenUnids, el.getDocument());
      elements.add(keyElement("sharedactions", SharedActionsNotes.nameOf(el)));
    }

    addNamedKeys(elements, "image", db.getDesign().getImageResources(), seenUnids, false);
    addNamedKeys(elements, "fileresource", db.getDesign().getFileResources(), seenUnids, false);
    addNamedKeys(elements, "stylesheet", db.getDesign().getStyleSheets(), seenUnids, false);
    addNamedKeys(elements, "theme", db.getDesign().getThemes(), seenUnids, false);
    addNamedKeys(elements, "scriptlibrary", db.getDesign().getScriptLibraries(), seenUnids, true);
    addNamedKeys(elements, "sharedfield", db.getDesign().getSharedFields(), seenUnids, false);
    addNamedKeys(elements, "sharedcolumn", db.getDesign().getSharedColumns(), seenUnids, false);
    addNamedKeys(elements, "subform", db.getDesign().getSubforms(), seenUnids, false);
    addNamedKeys(elements, "form", db.getDesign().getForms(), seenUnids, false);
    addNamedKeys(elements, "page", db.getDesign().getPages(), seenUnids, false);
    addNamedKeys(elements, "outline", db.getDesign().getOutlines(), seenUnids, false);
    addNamedKeysSafe(elements, "navigator", db.getDesign().getNavigators(), seenUnids);
    addNamedKeysSafe(elements, "frameset", db.getDesign().getFramesets(), seenUnids);
    addNamedKeys(elements, "view", db.getDesign().getViews(), seenUnids, false);
    addNamedKeys(elements, "folder", db.getDesign().getFolders(), seenUnids, false);
    addNamedKeys(elements, "agent", db.getDesign().getAgents(), seenUnids, false);
    addNamedKeys(elements, "xpage", db.getDesign().getXPages(), seenUnids, false);
    addNamedKeysSafe(
        elements, "wiringproperties", db.getDesign().getWiringPropertiesElements(), seenUnids);
    addNamedKeysSafe(
        elements, "compositeapplication", db.getDesign().getCompositeApplications(), seenUnids);
    addNamedKeysSafe(
        elements, "compositecomponent", db.getDesign().getCompositeComponents(), seenUnids);

    for (CustomControls.Entry entry : CustomControls.list(db)) {
      trackUnid(seenUnids, entry.document());
      elements.add(keyElement("customcontrol", entry.name()));
    }
    for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.PROVIDER)) {
      trackUnid(seenUnids, entry.document());
      elements.add(keyElement("webservice", entry.name()));
    }
    for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.CONSUMER)) {
      trackUnid(seenUnids, entry.document());
      elements.add(keyElement("webserviceconsumer", entry.name()));
    }

    for (BulkOnlyNotes.Entry entry : BulkOnlyNotes.list(db, seenUnids)) {
      trackUnid(seenUnids, entry.document());
      elements.add(keyElement(entry.type(), entry.name()));
    }
    return elements;
  }

  private static JsonObject keyElement(String type, String name) {
    JsonObject row = new JsonObject().put("type", type);
    if (name != null && !name.isBlank()) {
      row.put("name", name);
    }
    return row;
  }

  private static void addNamedKeys(
      JsonArray elements,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream,
      Set<String> seenUnids,
      boolean skipWebServiceConsumers) {
    if (stream == null) {
      return;
    }
    List<? extends DesignElement.NamedDesignElement> list;
    try {
      Stream<? extends DesignElement.NamedDesignElement> filtered =
          stream.filter(el -> el.getTitle() != null && !el.getTitle().isBlank());
      if (skipWebServiceConsumers) {
        filtered = filtered.filter(el -> !WebServices.isConsumer(el.getDocument()));
      }
      list =
          filtered
              .sorted(
                  Comparator.comparing(
                      DesignElement.NamedDesignElement::getTitle, String.CASE_INSENSITIVE_ORDER))
              .toList();
    } catch (RuntimeException ex) {
      return;
    }
    for (DesignElement.NamedDesignElement el : list) {
      String title = el.getTitle();
      if ("agent".equals(type)) {
        title = DesignDxl.unwrapAgentTitle(title);
      }
      if (title == null || title.isBlank()) {
        continue;
      }
      boolean alreadyExported = alreadyTracked(seenUnids, el.getDocument());
      trackUnid(seenUnids, el.getDocument());
      if (skipDbIconImage(type, title)) {
        if (!alreadyExported) {
          elements.add(dbIconKey(hasDbIcon(elements)));
        }
        continue;
      }
      elements.add(keyElement(type, title));
    }
  }

  private static void addNamedKeysSafe(
      JsonArray elements,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream,
      Set<String> seenUnids) {
    if (stream == null) {
      return;
    }
    var it = stream.iterator();
    while (true) {
      DesignElement.NamedDesignElement el;
      try {
        if (!it.hasNext()) {
          break;
        }
        el = it.next();
      } catch (RuntimeException skipped) {
        continue;
      }
      try {
        if (el == null || el.getTitle() == null || el.getTitle().isBlank()) {
          continue;
        }
        String title = el.getTitle();
        trackUnid(seenUnids, el.getDocument());
        elements.add(keyElement(type, title));
      } catch (RuntimeException skipped) {
        // continue
      }
    }
  }

  @FunctionalInterface
  private interface SingletonExport {
    Optional<String> export() throws Exception;
  }

  private static void exportSingleton(JsonArray elements, String type, SingletonExport exporter)
      throws Exception {
    Optional<String> dxl = exporter.export();
    if (dxl.isEmpty() || dxl.get().isBlank()) {
      return;
    }
    elements.add(exportedElement(type, null, dxl.get()));
  }

  /** One exported note. {@code noteId} is the hex Domino writes in the DXL, omitted when absent. */
  static JsonObject exportedElement(String type, String name, String dxl) {
    JsonObject row = new JsonObject().put("type", type);
    if (name != null && !name.isBlank()) {
      row.put("name", name);
    }
    String noteId = NoteIds.fromDxl(dxl);
    if (noteId != null) {
      row.put("noteId", noteId);
    }
    String unid = NoteIds.unidFromDxl(dxl);
    if (unid != null) {
      row.put("unid", unid);
    }
    return row.put("dxl", dxl);
  }

  /**
   * Singleton {@code $DBIcon} or an extra clone. Extra clones set {@code clone=true} so a later
   * chunked {@code PUT /import} can stage them without treating a lone singleton update as a clone.
   */
  static JsonObject exportedDbIcon(String dxl, boolean clone) {
    JsonObject row = exportedElement("dbicon", DesignElementLookup.DBICON_NAME, dxl);
    if (clone) {
      row.put("clone", true);
    }
    return row;
  }

  static JsonObject dbIconKey(boolean clone) {
    JsonObject row = keyElement("dbicon", DesignElementLookup.DBICON_NAME);
    if (clone) {
      row.put("clone", true);
    }
    return row;
  }

  static boolean hasDbIcon(JsonArray elements) {
    if (elements == null) {
      return false;
    }
    for (int i = 0; i < elements.size(); i++) {
      JsonObject row = elements.getJsonObject(i);
      if (row != null && "dbicon".equals(row.getString("type"))) {
        return true;
      }
    }
    return false;
  }

  private static void exportLaunchSettings(
      JsonArray elements, Database db, DxlExporter exporter, Set<String> exportedUnids) {
    Optional<Document> icon = WorkspaceIcon.iconNote(db);
    if (icon.isEmpty()) {
      return;
    }
    trackUnid(exportedUnids, icon.get());
    try {
      String iconDxl = exporter.exportDocument(icon.get());
      String dxl = WorkspaceIcon.launchSettingsDxl(iconDxl);
      if (dxl == null || dxl.isBlank()) {
        dxl = WorkspaceIcon.launchSettingsDxl(icon.get());
      }
      if (dxl == null || dxl.isBlank()) {
        return;
      }
      elements.add(exportedElement("launchsettings", null, dxl));
    } catch (Exception ignored) {
      // residual export must not pick up the icon note
    }
  }

  private static void addLaunchSettingsKey(JsonArray elements, Database db, Set<String> seenUnids) {
    Optional<Document> icon = WorkspaceIcon.iconNote(db);
    if (icon.isEmpty()) {
      return;
    }
    trackUnid(seenUnids, icon.get());
    try {
      String dxl =
          WorkspaceIcon.launchSettingsDxl(DxlExportOptions.create(db).exportDocument(icon.get()));
      if (dxl == null || dxl.isBlank()) {
        dxl = WorkspaceIcon.launchSettingsDxl(icon.get());
      }
      if (dxl != null && !dxl.isBlank()) {
        elements.add(keyElement("launchsettings", null));
      }
    } catch (Exception ignored) {
      // keys stay without launch settings
    }
  }

  private static void exportSharedActions(
      JsonArray elements, Database db, DxlExporter exporter, Set<String> exportedUnids)
      throws Exception {
    List<SharedActions> list = SharedActionsNotes.list(db);
    // Also export notes that lack a resolvable name (rare) so they are not lost.
    List<SharedActions> unnamed =
        SharedActionsNotes.stream(db).filter(el -> SharedActionsNotes.nameOf(el) == null).toList();
    for (SharedActions el : list) {
      trackUnid(exportedUnids, el.getDocument());
      elements.add(
          exportedElement(
              "sharedactions",
              SharedActionsNotes.nameOf(el),
              exporter.exportDocument(el.getDocument())));
    }
    for (SharedActions el : unnamed) {
      trackUnid(exportedUnids, el.getDocument());
      elements.add(
          exportedElement("sharedactions", null, exporter.exportDocument(el.getDocument())));
    }
  }

  private static void exportNamed(
      JsonArray elements,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream,
      DxlExporter exporter,
      Set<String> exportedUnids,
      JsonArray skipped)
      throws Exception {
    List<? extends DesignElement.NamedDesignElement> list =
        stream
            .filter(el -> el.getTitle() != null && !el.getTitle().isBlank())
            .sorted(
                Comparator.comparing(
                    DesignElement.NamedDesignElement::getTitle, String.CASE_INSENSITIVE_ORDER))
            .toList();
    for (DesignElement.NamedDesignElement el : list) {
      String dxl = exporter.exportDocument(el.getDocument());
      if (DesignDxl.designName(dxl) == null) {
        continue;
      }
      String title = el.getTitle();
      if ("agent".equals(type)) {
        title = DesignDxl.unwrapAgentTitle(title);
      }
      if (skipDbIconImage(type, title)) {
        exportDbIconImage(elements, el.getDocument(), dxl, exportedUnids, skipped);
        continue;
      }
      if (!hasRoundTripBody(dxl)) {
        // Source NSF unchanged — only omit from bulk payload; see skipped[].
        recordSkip(skipped, type, title, HOLLOW_DXL_SKIP);
        continue;
      }
      trackUnid(exportedUnids, el.getDocument());
      elements.add(exportedElement(type, title, dxl));
    }
  }

  private static boolean skipDbIconImage(String type, String title) {
    return "image".equals(type) && DesignElementLookup.isDbIconName(title);
  }

  /**
   * The singleton {@code $DBIcon} is already exported as {@code type=dbicon}. Extra image notes
   * with that title are clones: emit them as {@code dbicon} too, never as {@code image}.
   */
  private static void exportDbIconImage(
      JsonArray elements, Document doc, String dxl, Set<String> exportedUnids, JsonArray skipped) {
    if (alreadyTracked(exportedUnids, doc)) {
      trackUnid(exportedUnids, doc);
      return;
    }
    if (!hasRoundTripBody(dxl)) {
      recordSkip(skipped, "dbicon", DesignElementLookup.DBICON_NAME, HOLLOW_DXL_SKIP);
      return;
    }
    trackUnid(exportedUnids, doc);
    elements.add(exportedDbIcon(dxl, hasDbIcon(elements)));
  }

  /**
   * Like {@link #exportNamed} but tolerates JNX wrappers that throw while iterating (e.g. framesets
   * with unsupported/missing version). Failed notes are left for {@link #exportBulkOnly}.
   */
  private static void exportNamedSafe(
      JsonArray elements,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream,
      DxlExporter exporter,
      Set<String> exportedUnids,
      JsonArray skipped) {
    List<DesignElement.NamedDesignElement> list = new ArrayList<>();
    try {
      var it = stream.iterator();
      while (true) {
        DesignElement.NamedDesignElement el;
        try {
          if (!it.hasNext()) {
            break;
          }
          el = it.next();
        } catch (RuntimeException failed) {
          recordSkip(skipped, type, null, failed);
          continue;
        }
        try {
          if (el != null && el.getTitle() != null && !el.getTitle().isBlank()) {
            list.add(el);
          }
        } catch (RuntimeException failed) {
          recordSkip(skipped, type, titleOrNull(el), failed);
        }
      }
    } catch (RuntimeException failed) {
      // entire enumeration failed; bulk catch-all may still export raw notes
      recordSkip(skipped, type, null, failed);
      return;
    }
    list.sort(
        Comparator.comparing(
            DesignElement.NamedDesignElement::getTitle, String.CASE_INSENSITIVE_ORDER));
    for (DesignElement.NamedDesignElement el : list) {
      try {
        Document doc = el.getDocument();
        String dxl = exporter.exportDocument(doc);
        if (DesignDxl.designName(dxl) == null) {
          continue;
        }
        String title = el.getTitle();
        if ("agent".equals(type)) {
          title = DesignDxl.unwrapAgentTitle(title);
        }
        if (!hasRoundTripBody(dxl)) {
          recordSkip(skipped, type, title, HOLLOW_DXL_SKIP);
          continue;
        }
        trackUnid(exportedUnids, doc);
        elements.add(exportedElement(type, title, dxl));
      } catch (Exception failed) {
        // leave UNID untracked so exportBulkOnly can try raw DXL
        recordSkip(skipped, type, titleOrNull(el), failed);
      }
    }
  }

  private static String titleOrNull(DesignElement.NamedDesignElement el) {
    if (el == null) {
      return null;
    }
    try {
      String title = el.getTitle();
      return title == null || title.isBlank() ? null : title;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  static void recordSkip(JsonArray skipped, String type, String name, Throwable error) {
    if (error == null) {
      return;
    }
    recordSkip(
        skipped, type, name, error.getMessage() == null ? error.toString() : error.getMessage());
  }

  static void recordSkip(JsonArray skipped, String type, String name, String message) {
    if (skipped == null || message == null || message.isBlank()) {
      return;
    }
    JsonObject row = new JsonObject().put("type", type).put("message", message);
    if (name != null && !name.isBlank()) {
      row.put("name", name);
    }
    skipped.add(row);
  }

  /** Drop a typed skip when that name was exported anyway (often as designnote). */
  private static void forgetRecoveredSkips(JsonArray elements, JsonArray skipped) {
    if (skipped == null || skipped.isEmpty()) {
      return;
    }
    Set<String> names = new HashSet<>();
    for (int i = 0; i < elements.size(); i++) {
      String name = elements.getJsonObject(i).getString("name");
      if (name != null && !name.isBlank()) {
        names.add(name.trim().toLowerCase(Locale.ROOT));
      }
    }
    for (int i = skipped.size() - 1; i >= 0; i--) {
      String name = skipped.getJsonObject(i).getString("name");
      if (name != null && !name.isBlank() && names.contains(name.trim().toLowerCase(Locale.ROOT))) {
        skipped.remove(i);
      }
    }
  }

  private static void exportCustomControls(
      JsonArray elements, Database db, DxlExporter exporter, Set<String> exportedUnids)
      throws Exception {
    for (CustomControls.Entry entry : CustomControls.list(db)) {
      trackUnid(exportedUnids, entry.document());
      elements.add(
          exportedElement(
              "customcontrol", entry.name(), exporter.exportDocument(entry.document())));
    }
  }

  private static void exportWebServices(
      JsonArray elements, Database db, DxlExporter exporter, Set<String> exportedUnids)
      throws Exception {
    for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.PROVIDER)) {
      trackUnid(exportedUnids, entry.document());
      elements.add(
          exportedElement("webservice", entry.name(), exporter.exportDocument(entry.document())));
    }
    for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.CONSUMER)) {
      trackUnid(exportedUnids, entry.document());
      elements.add(
          exportedElement(
              "webserviceconsumer", entry.name(), exporter.exportDocument(entry.document())));
    }
  }

  /** Script libraries excluding Web Service Consumers (those use type webserviceconsumer). */
  private static void exportScriptLibraries(
      JsonArray elements,
      Database db,
      DxlExporter exporter,
      Set<String> exportedUnids,
      JsonArray skipped)
      throws Exception {
    List<? extends DesignElement.NamedDesignElement> list =
        db.getDesign()
            .getScriptLibraries()
            .filter(el -> el.getTitle() != null && !el.getTitle().isBlank())
            .filter(el -> !WebServices.isConsumer(el.getDocument()))
            .sorted(
                Comparator.comparing(
                    DesignElement.NamedDesignElement::getTitle, String.CASE_INSENSITIVE_ORDER))
            .toList();
    for (DesignElement.NamedDesignElement el : list) {
      String dxl = exporter.exportDocument(el.getDocument());
      if (DesignDxl.designName(dxl) == null) {
        continue;
      }
      if (!hasRoundTripBody(dxl)) {
        recordSkip(skipped, "scriptlibrary", el.getTitle(), HOLLOW_DXL_SKIP);
        continue;
      }
      trackUnid(exportedUnids, el.getDocument());
      elements.add(exportedElement("scriptlibrary", el.getTitle(), dxl));
    }
  }

  private static void exportBulkOnly(
      JsonArray elements,
      Database db,
      DxlExporter exporter,
      Set<String> exportedUnids,
      JsonArray skipped)
      throws Exception {
    for (BulkOnlyNotes.Entry entry : BulkOnlyNotes.list(db, exportedUnids, skipped)) {
      try {
        String dxl = exporter.exportDocument(entry.document());
        if (!hasExportableDxl(dxl)) {
          dxl = ResidualDesign.exportDxl(db, entry.document());
        }
        if (!hasExportableDxl(dxl)) {
          // Residual notes that typed GET cannot serialize still belong in skipped[].
          recordSkip(skipped, entry.type(), entry.name(), EMPTY_DXL_SKIP);
          continue;
        }
        if (!hasRoundTripBody(dxl)) {
          recordSkip(skipped, entry.type(), entry.name(), HOLLOW_DXL_SKIP);
          continue;
        }
        JsonObject roundTrip = residualRoundTrip(entry.type(), entry.name(), dxl);
        if (roundTrip == null) {
          if ("designnote".equalsIgnoreCase(entry.type())) {
            recordSkip(skipped, entry.type(), entry.name(), EMPTY_DXL_SKIP);
          }
          continue;
        }
        trackUnid(exportedUnids, entry.document());
        String noteId = NoteIds.fromDxl(dxl);
        if (noteId != null) {
          roundTrip.put("noteId", noteId);
        }
        if ("dbicon".equals(roundTrip.getString("type")) && hasDbIcon(elements)) {
          roundTrip.put("clone", true);
        }
        roundTrip.put("dxl", dxl);
        elements.add(roundTrip);
      } catch (Exception failed) {
        recordSkip(skipped, entry.type(), entry.name(), failed);
      }
    }
  }

  /**
   * Residual note to put in a round trip. Data documents ({@code document}, {@code agentdata}) are
   * never included. Untitled design with no name stays out. A named note whose DXL root is a real
   * design element is emitted as that type.
   *
   * @return element without {@code dxl}, or null when the note must not be exported
   */
  static JsonObject residualRoundTrip(String classifiedType, String fallbackName, String dxl) {
    String root = DesignDxl.rootLocalName(dxl);
    if (root == null || isDataDxlRoot(root)) {
      return null;
    }
    String type = classifiedType == null ? "" : classifiedType.trim().toLowerCase(Locale.ROOT);
    String name = fallbackName == null ? "" : fallbackName.trim();
    // Residual notes can export as an unnamed <note>. Keep them under the UNID key.
    if (DesignDxl.designName(dxl) == null) {
      if ("designnote".equals(type) && designNoteRoot(root) && !name.isEmpty()) {
        return dbIconRoundTrip(type, name);
      }
      return null;
    }
    if ("designnote".equals(type) && !designNoteRoot(root)) {
      String typed = apiTypeForRoot(root);
      String named = peekDesignName(dxl);
      if (typed == null || named == null) {
        return null;
      }
      return dbIconRoundTrip(typed, named);
    }
    if (name.isEmpty()) {
      return null;
    }
    return dbIconRoundTrip(type, name);
  }

  /** {@code $DBIcon} notes stay on {@code type=dbicon}, including residual image rows. */
  private static JsonObject dbIconRoundTrip(String type, String name) {
    if (("image".equals(type) || "dbicon".equals(type)) && DesignElementLookup.isDbIconName(name)) {
      return new JsonObject().put("type", "dbicon").put("name", DesignElementLookup.DBICON_NAME);
    }
    return new JsonObject().put("type", type).put("name", name);
  }

  private static boolean isDataDxlRoot(String root) {
    return switch (root.toLowerCase(Locale.ROOT)) {
      case "document", "agentdata" -> true;
      default -> false;
    };
  }

  private static boolean designNoteRoot(String root) {
    return switch (root.toLowerCase(Locale.ROOT)) {
      case "note", "fileresource", "navigator", "webservice", "agent", "appletresource" -> true;
      default -> false;
    };
  }

  private static String apiTypeForRoot(String root) {
    return switch (root.toLowerCase(Locale.ROOT)) {
      case "view" -> "view";
      case "folder" -> "folder";
      case "form" -> "form";
      case "page" -> "page";
      case "subform" -> "subform";
      case "outline" -> "outline";
      case "frameset" -> "frameset";
      case "agent" -> "agent";
      case "scriptlibrary" -> "scriptlibrary";
      case "imageresource" -> "image";
      case "sharedfield" -> "sharedfield";
      case "sharedcolumn" -> "sharedcolumn";
      default -> null;
    };
  }

  private static String peekDesignName(String dxl) {
    java.util.regex.Matcher name =
        java.util.regex.Pattern.compile(
                "(?is)<[A-Za-z][A-Za-z0-9_]*\\b[^>]*\\bname\\s*=\\s*['\"]([^'\"]+)['\"]")
            .matcher(dxl);
    if (!name.find()) {
      return null;
    }
    String value = name.group(1).trim();
    return value.isEmpty() ? null : value;
  }

  /**
   * Stable {@code skipped[].message} when Domino's DXLExporter returns a named design shell with no
   * importable payload. The source NSF is untouched; only the bulk export omits the note.
   */
  static final String HOLLOW_DXL_SKIP =
      "DXL exporter omitted payload (named shell only); source NSF unchanged";

  /** Residual note whose DXLExporter output has no design root. */
  static final String EMPTY_DXL_SKIP =
      "DXL exporter returned no design payload; source NSF unchanged";

  /**
   * True when exported DXL carries a payload Domino can re-import. Applies a hollow check only to
   * {@code scriptlibrary} and {@code imageresource} — all other roots stay as today. Named shells
   * with only {@code noteinfo}/{@code updatedby}/$FileSize metadata are not round-trippable.
   */
  static boolean hasRoundTripBody(String dxl) {
    if (!hasExportableDxl(dxl)) {
      return false;
    }
    String root = DesignDxl.rootLocalName(dxl);
    if (root == null) {
      return true;
    }
    String lower = dxl.toLowerCase(Locale.ROOT);
    return switch (root.toLowerCase(Locale.ROOT)) {
      case "scriptlibrary" ->
          java.util.regex.Pattern.compile("<(javascript|lotusscript|java|code)\\b")
              .matcher(lower)
              .find();
      case "imageresource" -> {
        if (java.util.regex.Pattern.compile("<(gif|png|jpeg|jpg)\\b").matcher(lower).find()) {
          yield true;
        }
        var items =
            java.util.regex.Pattern.compile("(?i)<item\\b[^>]*\\bname\\s*=\\s*['\"]([^'\"]+)['\"]")
                .matcher(dxl);
        while (items.find()) {
          String name = items.group(1);
          if (!"$FileModDT".equalsIgnoreCase(name) && !"$FileSize".equalsIgnoreCase(name)) {
            yield true;
          }
        }
        yield false;
      }
      default -> true;
    };
  }

  /** True when DXL contains a real note (not prolog-only / whitespace). */
  private static boolean hasExportableDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return false;
    }
    String s = dxl.trim();
    if (s.regionMatches(true, 0, "<?xml", 0, 5)) {
      int end = s.indexOf("?>");
      if (end >= 0) {
        s = s.substring(end + 2).trim();
      }
    }
    if (s.isEmpty()) {
      return false;
    }
    String lower = s.toLowerCase(Locale.ROOT);
    return hasTag(lower, "note")
        || hasTag(lower, "database")
        || hasTag(lower, "form")
        || hasTag(lower, "view")
        || hasTag(lower, "agent")
        || hasTag(lower, "page")
        || hasTag(lower, "subform")
        || hasTag(lower, "outline")
        || hasTag(lower, "frameset")
        || hasTag(lower, "folder")
        || hasTag(lower, "imageresource")
        || hasTag(lower, "scriptlibrary")
        || hasTag(lower, "sharedactions")
        || hasTag(lower, "sharedfield")
        || hasTag(lower, "sharedcolumn")
        || hasTag(lower, "fileresource")
        || hasTag(lower, "stylesheetresource")
        || hasTag(lower, "theme")
        // Resources > Applets / Data Connections (bulk residual path)
        || hasTag(lower, "appletresource")
        || hasTag(lower, "dataconnection");
  }

  /** {@code <agent} must not match {@code <agentdata}. */
  private static boolean hasTag(String lower, String tag) {
    return java.util.regex.Pattern.compile("<" + tag + "\\b").matcher(lower).find();
  }

  private static boolean alreadyTracked(Set<String> exportedUnids, Document doc) {
    if (exportedUnids == null || doc == null) {
      return false;
    }
    try {
      String unid = doc.getUNID();
      return unid != null && !unid.isBlank() && exportedUnids.contains(unid);
    } catch (Exception ignored) {
      return false;
    }
  }

  private static void trackUnid(Set<String> exportedUnids, Document doc) {
    if (exportedUnids == null || doc == null) {
      return;
    }
    try {
      String unid = doc.getUNID();
      if (unid != null && !unid.isBlank()) {
        exportedUnids.add(unid);
      }
    } catch (Exception ignored) {
      // ignore
    }
  }
}
