package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.DocumentClass;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.DesignElement;
import io.vertx.core.json.JsonArray;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Bulk-only / residual design notes not covered by typed CRUD exporters.
 *
 * <p>After Navigators and known flag/title types, remaining {@link DocumentClass#ALLNONDATA} design
 * notes with a usable identity are exported as {@code designnote}. Data documents are omitted.
 * Notes that DXLExporter cannot serialize (prolog-only) are skipped so bulk matches COM {@code
 * SelectAllDesignElements}.
 */
final class BulkOnlyNotes {

  /** NotesConstants.DESIGN_FLAG_WEBSERVICE */
  private static final char FLAG_WEBSERVICE = '{';

  /** NotesConstants.DESIGN_FLAG_CONNECTION_RESOURCE */
  private static final char FLAG_CONNECTION = 'k';

  /** NotesConstants.DESIGN_FLAG_JAVA_RESOURCE */
  private static final char FLAG_JAVA_RESOURCE = '@';

  private static final Set<String> XPAGES_PROJECT_FILES =
      Set.of(
          "plugin.xml",
          "meta-inf/manifest.mf",
          ".classpath",
          ".project",
          "build.properties",
          "faces-config.xml",
          "web.xml");

  private BulkOnlyNotes() {}

  record Entry(String type, String name, Document document) {}

  static List<Entry> list(Database db, Set<String> alreadyExportedUnids) {
    return list(db, alreadyExportedUnids, null);
  }

  static List<Entry> list(Database db, Set<String> alreadyExportedUnids, JsonArray skipped) {
    Set<String> seen =
        alreadyExportedUnids == null ? new HashSet<>() : new HashSet<>(alreadyExportedUnids);
    List<Entry> out = new ArrayList<>();

    Set<String> typed = typedOwnedUnids(db);
    for (Document doc : designDocuments(db, skipped)) {
      String unid = unidOf(doc);
      if (unid != null && (seen.contains(unid) || typed.contains(unid))) {
        continue;
      }
      if (isHandledElsewhere(doc) || isDataDocument(doc) || isReplicationFormula(doc)) {
        continue;
      }

      String title = titleOf(doc);
      if (title == null || title.isBlank()) {
        // Still round-trip untitled design notes (e.g. some formulas) via UNID key
        if (unid == null) {
          continue;
        }
        title = "unid:" + unid;
      }

      String flags = itemText(doc, "$Flags");
      if (flags == null) {
        flags = "";
      }
      String flagsExt = itemText(doc, "$FlagsExt");
      if (flagsExt == null) {
        flagsExt = "";
      }

      String type = classify(title, flags, flagsExt);
      if (unid != null) {
        seen.add(unid);
      }
      out.add(new Entry(type, title, doc));
    }

    out.sort(
        Comparator.comparing(Entry::type, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static Optional<Entry> find(Database db, String type, String name) {
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }
    String wanted = name.trim().toLowerCase(Locale.ROOT);
    String t = type == null ? "" : DesignBulkTypes.normalize(type);
    if ("webcontent".equals(t) && WebContent.isWebInfPath(name)) {
      return Optional.empty();
    }
    // Do not call list() — that classifies every design note and historically ran
    // Document.allItems() for replication-formula detection (HideVariant 408 on teamrm145).
    Optional<Entry> anyName = Optional.empty();
    Set<String> typed = typedOwnedUnids(db);
    for (Document doc : designDocuments(db, null)) {
      if (isDataDocument(doc) || isReplicationFormula(doc)) {
        continue;
      }
      String title = titleOf(doc);
      String unid = unidOf(doc);
      if (title == null || title.isBlank()) {
        if (unid == null) {
          continue;
        }
        title = "unid:" + unid;
      }
      if (!title.equalsIgnoreCase(wanted)) {
        continue;
      }
      if (unid != null && typed.contains(unid)) {
        continue;
      }
      if (isHandledElsewhere(doc)) {
        continue;
      }
      String flags = itemText(doc, "$Flags");
      if (flags == null) {
        flags = "";
      }
      String flagsExt = itemText(doc, "$FlagsExt");
      if (flagsExt == null) {
        flagsExt = "";
      }
      String classified = classify(title, flags, flagsExt);
      Entry entry = new Entry(classified, title, doc);
      if (!t.isEmpty() && t.equalsIgnoreCase(classified)) {
        return Optional.of(entry);
      }
      if (anyName.isEmpty()) {
        anyName = Optional.of(entry);
      }
    }
    // After import, classification may differ; match by name across residual types.
    return anyName;
  }

  static Optional<DesignElement> asDesignElement(Database db, Document doc) {
    String unid = unidOf(doc);
    if (unid == null || unid.isBlank()) {
      return Optional.empty();
    }
    return db.getDesign().getDesignElementByUNID(unid);
  }

  /**
   * Prefer specific bulk types; otherwise {@code designnote} catch-all so nothing titled is
   * dropped.
   */
  static String classify(String title, String flags, String flagsExt) {
    String lower = title.toLowerCase(Locale.ROOT).replace('\\', '/');
    if (lower.startsWith("unid:")) {
      return "designnote";
    }
    if ("web-inf/xsp.properties".equals(lower)) {
      return "xspproperties";
    }
    if (flags.indexOf(FLAG_WEBSERVICE) >= 0) {
      // Providers are exported via WebServices CRUD / typed bulk; should already be skipped
      return "webservice";
    }
    if (flags.indexOf(FLAG_CONNECTION) >= 0) {
      return "dataconnection";
    }
    if (flags.indexOf(FLAG_JAVA_RESOURCE) >= 0) {
      // Resources > Applets (shared Java / applet resource). Code > Jars use "34567Cg~,".
      return "applet";
    }
    // Code > Jars (Designer "Import Jar"): $Flags like "34567Cg~,"
    if (lower.endsWith(".jar") && flags.indexOf(',') >= 0) {
      return "jar";
    }
    // Code > Java (class/interface/enum): $Flags like "34567Cg~["
    if (lower.endsWith(".java") && flags.indexOf('[') >= 0) {
      return "javasource";
    }
    if (WebContent.isWebContent(lower, flagsExt)) {
      return "webcontent";
    }
    // XPages project files use $Flags ~C4g. A root name such as kyber-empty.txt is still that type.
    if (flags != null && flags.contains("C4g")) {
      return "xpagesresource";
    }
    if (lower.startsWith("web-inf/")
        || lower.startsWith(".settings/")
        || lower.startsWith("icons/")
        || lower.startsWith("local/")
        || lower.startsWith("lib/")
        || lower.endsWith(".properties")
        || lower.endsWith(".xsp-config")
        || XPAGES_PROJECT_FILES.contains(lower)) {
      return "xpagesresource";
    }
    return "designnote";
  }

  /** Data notes and agent run data are not design and are not exported. */
  private static boolean isDataDocument(Document doc) {
    try {
      Set<DocumentClass> classes = doc.getDocumentClass();
      if (classes == null) {
        return false;
      }
      return classes.contains(DocumentClass.DATA) || classes.contains(DocumentClass.DOCUMENT);
    } catch (Exception ignored) {
      return false;
    }
  }

  /**
   * Replication formulas are not application design; Domino export/import is not reliable. Prefer
   * {@link DocumentClass#REPLFORMULA}; also treat notes that carry {@code $ReplFormula} as
   * formulas. Avoid {@link Document#allItems()} — that path blocked Vert.x workers for minutes when
   * {@link #find} / delete walked large NSFs.
   */
  private static boolean isReplicationFormula(Document doc) {
    try {
      Set<DocumentClass> classes = doc.getDocumentClass();
      if (classes != null && classes.contains(DocumentClass.REPLFORMULA)) {
        return true;
      }
    } catch (Exception ignored) {
      // fall through
    }
    try {
      return doc.hasItem("$ReplFormula");
    } catch (Exception ignored) {
      return false;
    }
  }

  /**
   * UNIDs already owned by typed CRUD. Residual list/get must not treat a form, agent, or file
   * resource as a {@code designnote} just because {@link #classify} falls through.
   */
  static Set<String> typedOwnedUnids(Database db) {
    Set<String> owned = new HashSet<>();
    if (db == null) {
      return owned;
    }
    try {
      var design = db.getDesign();
      addNamedUnids(owned, named(design::getForms));
      addNamedUnids(owned, named(design::getPages));
      addNamedUnids(owned, named(design::getFramesets));
      addNamedUnids(owned, named(design::getViews));
      addNamedUnids(owned, named(design::getFolders));
      addNamedUnids(owned, named(design::getSubforms));
      addNamedUnids(owned, named(design::getAgents));
      addNamedUnids(owned, named(design::getOutlines));
      addNamedUnids(owned, named(design::getNavigators));
      addNamedUnids(owned, named(design::getScriptLibraries));
      addNamedUnids(owned, named(design::getSharedFields));
      addNamedUnids(owned, named(design::getSharedColumns));
      addNamedUnids(owned, named(design::getImageResources));
      addNamedUnids(owned, named(design::getFileResources));
      addNamedUnids(owned, named(design::getStyleSheets));
      addNamedUnids(owned, named(design::getThemes));
      addNamedUnids(owned, named(design::getXPages));
      addNamedUnids(owned, named(design::getWiringPropertiesElements));
      addNamedUnids(owned, named(design::getCompositeApplications));
      addNamedUnids(owned, named(design::getCompositeComponents));
      try {
        design.getAboutDocument().ifPresent(el -> addUnid(owned, el.getDocument()));
      } catch (RuntimeException ignored) {
        // About may be missing.
      }
      try {
        design.getUsingDocument().ifPresent(el -> addUnid(owned, el.getDocument()));
      } catch (RuntimeException ignored) {
        // Using may be missing.
      }
      try {
        design.getDatabaseScriptLibrary().ifPresent(el -> addUnid(owned, el.getDocument()));
      } catch (RuntimeException ignored) {
        // Database script may be missing.
      }
      try {
        var props = design.getDatabaseProperties();
        if (props != null) {
          addUnid(owned, props.getDocument());
        }
      } catch (RuntimeException ignored) {
        // Database properties stay typed when present.
      }
      try {
        design
            .getImageResource(DesignElementLookup.DBICON_NAME)
            .ifPresent(el -> addUnid(owned, el.getDocument()));
      } catch (RuntimeException ignored) {
        // $DBIcon stays typed when present.
      }
    } catch (RuntimeException ignored) {
      // Residual listing still works when design collections cannot be opened.
    }
    try {
      for (var el : SharedActionsNotes.list(db)) {
        addUnid(owned, el.getDocument());
      }
    } catch (RuntimeException ignored) {
      // Shared Actions may be absent.
    }
    try {
      for (CustomControls.Entry entry : CustomControls.list(db)) {
        addUnid(owned, entry.document());
      }
    } catch (RuntimeException ignored) {
      // Custom controls are typed elsewhere.
    }
    try {
      for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.PROVIDER)) {
        addUnid(owned, entry.document());
      }
      for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.CONSUMER)) {
        addUnid(owned, entry.document());
      }
    } catch (RuntimeException ignored) {
      // Web services are typed elsewhere.
    }
    return owned;
  }

  private static java.util.stream.Stream<? extends DesignElement.NamedDesignElement> named(
      java.util.function.Supplier<
              ? extends java.util.stream.Stream<? extends DesignElement.NamedDesignElement>>
          getter) {
    try {
      return getter.get();
    } catch (RuntimeException ignored) {
      return java.util.stream.Stream.empty();
    }
  }

  private static void addNamedUnids(
      Set<String> owned,
      java.util.stream.Stream<? extends DesignElement.NamedDesignElement> stream) {
    if (stream == null) {
      return;
    }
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
          continue;
        }
        if (el != null) {
          addUnid(owned, el.getDocument());
        }
      }
    } catch (RuntimeException ignored) {
      // Keep walking the other typed collections.
    }
  }

  private static void addUnid(Set<String> owned, Document doc) {
    String unid = unidOf(doc);
    if (unid != null) {
      owned.add(unid);
    }
  }

  private static boolean isHandledElsewhere(Document doc) {
    if (CustomControls.isCustomControl(doc)) {
      return true;
    }
    if (WebServices.isProvider(doc) || WebServices.isConsumer(doc)) {
      return true;
    }
    try {
      Set<DocumentClass> classes = doc.getDocumentClass();
      if (classes != null && classes.contains(DocumentClass.ICON)) {
        return true;
      }
    } catch (Exception ignored) {
      // fall through
    }
    String title = titleOf(doc);
    if (title == null) {
      return false;
    }
    String flags = itemText(doc, "$Flags");
    if (flags == null) {
      flags = "";
    }
    // XPages (*gK)
    return flags.indexOf('K') >= 0 && title.toLowerCase(Locale.ROOT).endsWith(".xsp");
  }

  private static List<Document> designDocuments(Database db, JsonArray skipped) {
    List<Document> docs = new ArrayList<>();
    try {
      IDTable ids = db.getAllNoteIds(EnumSet.of(DocumentClass.ALLNONDATA), false);
      if (ids == null || ids.isEmpty()) {
        return docs;
      }
      for (Integer rawId : ids) {
        if (rawId == null) {
          continue;
        }
        try {
          db.getDocumentById(rawId).ifPresent(docs::add);
        } catch (Exception failed) {
          DesignElementExport.recordSkip(skipped, "designnote", "noteId:" + rawId, failed);
        }
      }
    } catch (Exception failed) {
      DesignElementExport.recordSkip(skipped, "designnote", null, failed);
    }
    return docs;
  }

  private static String unidOf(Document doc) {
    try {
      String unid = doc.getUNID();
      return unid == null || unid.isBlank() ? null : unid;
    } catch (Exception e) {
      return null;
    }
  }

  private static String titleOf(Document doc) {
    String title = itemText(doc, "$TITLE");
    if (title == null || title.isBlank()) {
      title = itemText(doc, "$Title");
    }
    if (title == null || title.isBlank()) {
      return null;
    }
    int pipe = title.indexOf('|');
    return (pipe >= 0 ? title.substring(0, pipe) : title).trim();
  }

  private static String itemText(Document doc, String itemName) {
    try {
      List<?> values = doc.getItemValue(itemName);
      if (values != null && !values.isEmpty() && values.get(0) != null) {
        String text = values.get(0).toString().trim();
        return text.isEmpty() ? null : text;
      }
    } catch (Exception ignored) {
      // missing
    }
    return null;
  }
}
