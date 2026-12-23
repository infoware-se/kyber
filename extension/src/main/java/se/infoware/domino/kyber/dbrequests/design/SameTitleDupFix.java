package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import se.infoware.domino.kyber.KyberLog;

/**
 * Source NSFs often keep two design notes with the same exact title and the same hide flags. Domino
 * UPSERT keeps one. Live export showed those copies are usually distinct DXL bodies, not identical
 * shells.
 *
 * <p>Strategy matches {@link HideVariantFix}: UPSERT the first under the real title; stage the
 * rest; {@code Document.copyToDatabase} to clone the primary; REPLACE the clone by UNID; delete
 * staging. Hide-variant rows are already staged before this pass.
 */
final class SameTitleDupFix {

  private static final Logger LOG = KyberLog.of(SameTitleDupFix.class);

  static final String FINAL_NAME = "kyber.sameTitleFinalName";

  /** Original DXL root {@code name}, including agent parentheses. */
  static final String FINAL_DXL_NAME = "kyber.sameTitleDxlName";

  private static final Set<String> TRUE_SINGLETONS =
      Set.of("acl", "applicationproperties", "about", "using", "databasescript");

  private SameTitleDupFix() {}

  static boolean needsFinalize(JsonObject el) {
    if (el == null) {
      return false;
    }
    String finalName = el.getString(FINAL_NAME);
    return finalName != null && !finalName.isBlank();
  }

  /**
   * Domino DXL import treats Shared Actions as a type singleton: CREATE under a staging name still
   * writes {@code $ACTIONS} and replaces the primary. Keep the extra DXL on the element and clone
   * at finalize instead of importing a staging note.
   */
  static boolean skipStagingImport(JsonObject el) {
    if (!needsFinalize(el)) {
      return false;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    // Shared Actions DXL import is a type singleton. Image / file-resource / dbicon lookup
    // soft-matches titles, so a staging CREATE often cannot be found again by the staging name.
    return "sharedactions".equals(type)
        || "image".equals(type)
        || "dbicon".equals(type)
        || "fileresource".equals(type);
  }

  static List<JsonObject> prepareBatch(List<JsonObject> elements, Map<String, Integer> nsfCounts) {
    if (elements == null || elements.isEmpty()) {
      return elements;
    }
    List<JsonObject> out = new ArrayList<>(elements.size());
    for (JsonObject el : elements) {
      out.add(el == null ? null : el.copy());
    }

    Map<String, Integer> claimed = nsfCounts == null || nsfCounts.isEmpty() ? Map.of() : nsfCounts;
    Map<String, List<Integer>> byExact = new LinkedHashMap<>();
    List<String> exactNames = new ArrayList<>(out.size());
    List<String> types = new ArrayList<>(out.size());

    for (int i = 0; i < out.size(); i++) {
      JsonObject el = out.get(i);
      if (el == null || el.getBoolean("delete", false) || alreadyStaged(el)) {
        exactNames.add("");
        types.add("");
        continue;
      }
      String type = DesignBulkTypes.normalize(el.getString("type", ""));
      if (type.isEmpty() || TRUE_SINGLETONS.contains(type)) {
        exactNames.add("");
        types.add("");
        continue;
      }
      String dxl = el.getString("dxl", "");
      String name = resolveName(type, el, dxl);
      exactNames.add(name);
      types.add(type);
      if (name.isEmpty()) {
        continue;
      }
      byExact
          .computeIfAbsent(type + "\0" + name.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
          .add(i);
    }

    int stagingSeq = 0;
    for (Map.Entry<String, List<Integer>> e : byExact.entrySet()) {
      List<Integer> idxs = e.getValue();
      // A lone type=dbicon payload updates the live singleton. NSF claims would stage that
      // update as a clone. Extra dbicon rows in the same batch still stage. Export marks
      // extra clones with clone=true so a later chunk can stage a lone extra row.
      boolean dbicon = e.getKey().startsWith("dbicon\0");
      int nsf = dbicon ? 0 : claimed.getOrDefault(e.getKey(), 0);
      boolean loneDbIconClone = dbicon && idxs.size() == 1 && isDbIconClone(out.get(idxs.get(0)));
      if (idxs.size() + nsf <= 1 && !loneDbIconClone) {
        continue;
      }
      boolean keepFirstUnstaged = nsf == 0;
      boolean first = true;
      boolean keptDbIconSingleton = false;
      KyberLog.info(
          LOG,
          "same-title group "
              + e.getKey().replace('\0', '|')
              + " batch="
              + idxs.size()
              + " nsf="
              + nsf);
      for (int i : idxs) {
        String finalName = exactNames.get(i);
        if (finalName.isEmpty()) {
          continue;
        }
        if (dbicon) {
          if (!isDbIconClone(out.get(i)) && !keptDbIconSingleton) {
            keptDbIconSingleton = true;
            continue;
          }
        } else if (keepFirstUnstaged && first) {
          first = false;
          continue;
        }
        first = false;
        stagingSeq++;
        String staging = stagingName(stagingSeq, finalName);
        JsonObject el = out.get(i);
        String type = types.get(i);
        String dxl = el.getString("dxl", "");
        String dxlName = rootNameAttribute(dxl);
        if (dxlName == null || dxlName.isBlank()) {
          dxlName = finalName;
        }
        try {
          if ("sharedactions".equals(type)) {
            dxl = DesignDxl.ensureSharedActionsDxl(dxl, finalName);
          }
          String root = DesignDxl.rootLocalName(dxl);
          String renamed =
              DesignDxl.withAlias(
                  DesignDxl.withName(
                      DesignDxl.forNewNote(dxl),
                      staging,
                      root == null || root.isBlank()
                          ? new String[] {"note"}
                          : new String[] {root, "note"}),
                  null);
          el.put("dxl", renamed);
        } catch (KeepExceptionWrongDataRequest ex) {
          throw new IllegalStateException(
              "SameTitleDupFix staging failed for "
                  + type
                  + " "
                  + finalName
                  + ": "
                  + ex.getMessage(),
              ex);
        }
        el.put("name", staging);
        el.put(FINAL_NAME, finalName);
        el.put(FINAL_DXL_NAME, dxlName);
      }
    }
    return out;
  }

  static Map<String, Integer> claimsFrom(Database db) {
    Map<String, Integer> claimed = new LinkedHashMap<>();
    if (db == null) {
      return claimed;
    }
    try {
      for (String type : DesignBulkTypes.REPO_DIR.keySet()) {
        if (TRUE_SINGLETONS.contains(type) || "dbicon".equals(type)) {
          continue;
        }
        for (Document doc : documentsOf(db, type)) {
          String name = liveName(type, doc);
          if (name == null || name.isBlank()) {
            continue;
          }
          String key = type + "\0" + name.trim().toLowerCase(Locale.ROOT);
          claimed.put(key, claimed.getOrDefault(key, 0) + 1);
        }
      }
    } catch (RuntimeException ignored) {
      // Empty / half-created NSF
    }
    return claimed;
  }

  static void finalizeIfStaged(DxlImporter importer, Database db, JsonObject el)
      throws KeepExceptionServer {
    if (db == null || el == null || importer == null || !needsFinalize(el)) {
      return;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    String finalName = el.getString(FINAL_NAME).trim();
    String staging = el.getString("name");
    if (staging == null || staging.isBlank()) {
      staging = DesignDxl.designName(el.getString("dxl", ""));
    }
    if (staging == null || staging.isBlank()) {
      throw new KeepExceptionServer(
          "staged %s missing staging name for same-title finalize to %s", type, finalName);
    }
    if (staging.equals(finalName)) {
      return;
    }

    Optional<Document> primary = findExactTitle(db, type, finalName);
    if (primary.isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing before same-title clone from staging %s", type, finalName, staging);
    }

    int before = countExactTitle(db, type, finalName);
    Document twin;
    try {
      twin = primary.get().copyToDatabase(db);
      if (twin == null) {
        throw new KeepExceptionServer("copyToDatabase returned null for %s %s", type, finalName);
      }
      twin.save();
    } catch (KeepExceptionServer e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "Same-title %s copyToDatabase for %s failed: %s", type, finalName, message);
    }
    int afterCopy = countExactTitle(db, type, finalName);
    if (afterCopy <= before) {
      throw new KeepExceptionServer(
          "Same-title %s copyToDatabase for %s did not create a sibling (before=%d after=%d)",
          type, finalName, before, afterCopy);
    }

    try {
      String stagingDxl = el.getString("dxl", "");
      if (stagingDxl == null || stagingDxl.isBlank()) {
        throw new KeepExceptionServer(
            "%s %s missing staged DXL before same-title body replace", type, staging);
      }
      if ("sharedactions".equals(type)) {
        stagingDxl = DesignDxl.ensureSharedActionsDxl(stagingDxl, finalName);
      }
      // DXL REPLACE of $DBIcon hits the live singleton even when noteinfo carries the clone
      // UNID. Park the clone under the staging title until every REPLACE pass is done.
      boolean dbIconClone = DesignElementLookup.isDbIconName(finalName);
      String replaceName = finalName;
      if (dbIconClone) {
        replaceName = staging.trim();
        renameImageTitle(db, twin, replaceName);
        twin = liveTwin(db, twin);
      }
      DxlExporter exporter = DxlExportOptions.create(db);
      String twinDxl = exporter.exportDocument(twin);
      String root = DesignDxl.rootLocalName(stagingDxl);
      String bodyName = el.getString(FINAL_DXL_NAME);
      if (bodyName == null || bodyName.isBlank()) {
        bodyName = finalName;
      }
      if (dbIconClone) {
        bodyName = replaceName;
      }
      String body =
          DesignDxl.withName(
              DesignDxl.forNewNote(stagingDxl),
              bodyName,
              root == null || root.isBlank() ? new String[] {"note"} : new String[] {root, "note"});
      body = DesignDxl.withAlias(body, null);
      body = DxlImportFixes.prepareIncoming(db, type, body);
      String toImport = DesignUpsert.preserveIdentity(body, twinDxl);
      DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
      restoreLanguage(db, twin, stagingDxl);
      if ("frameset".equals(type)) {
        String warn =
            DesignElementImport.finishFramesetRepair(
                importer,
                db,
                finalName,
                toImport,
                CommentUpdate.preserve(DesignElementLookup.existingComment(db, type, finalName)));
        if (warn != null && !warn.isBlank()) {
          throw new KeepExceptionServer(
              "Same-title frameset repair for %s failed: %s", finalName, warn);
        }
      } else {
        DxlImportFixes.afterImport(db, type, finalName, toImport);
      }
      restoreItemsFromDxl(db, twin, stagingDxl);
      restoreBinaryPayload(importer, db, twin, stagingDxl);
      dropInjectedMimeType(db, twin, stagingDxl, type);
      restoreLiveIdentity(importer, db, twin, stagingDxl);
      if (dbIconClone) {
        renameImageTitle(db, twin, finalName);
      }
    } catch (KeepExceptionServer e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "Same-title %s clone body replace for %s failed: %s", type, finalName, message);
    }

    if (!skipStagingImport(el)) {
      try {
        DesignElementImport.deleteOne(db, type, staging.trim());
      } catch (Exception e) {
        String message = e.getMessage() == null ? e.toString() : e.getMessage();
        throw new KeepExceptionServer(
            "Same-title %s staging delete %s failed: %s", type, staging, message);
      }
    }

    if (countExactTitle(db, type, finalName) < 2) {
      throw new KeepExceptionServer(
          "%s %s expected ≥2 same-title notes after clone finalize (from %s)",
          type, finalName, staging);
    }
  }

  static boolean isDbIconClone(JsonObject el) {
    return el != null && Boolean.TRUE.equals(el.getBoolean("clone", false));
  }

  private static boolean alreadyStaged(JsonObject el) {
    return HideVariantFix.needsFinalize(el)
        || ParenSoftNameFix.needsFinalize(el)
        || (el.getString(ImageSoftNameFix.FINAL_NAME) != null
            && !el.getString(ImageSoftNameFix.FINAL_NAME).isBlank());
  }

  private static String resolveName(String type, JsonObject el, String dxl) {
    String name = null;
    if ("sharedactions".equals(type)) {
      try {
        name = DesignDxl.sharedActionsName(dxl, el.getString("name"));
      } catch (Exception ignored) {
        name = el.getString("name");
      }
    } else {
      name = DesignDxl.designName(dxl);
      if (name == null || name.isBlank()) {
        name = el.getString("name");
      }
    }
    name = name == null ? "" : name.trim();
    if ("agent".equals(type)) {
      name = DesignDxl.unwrapAgentTitle(name);
    }
    return name == null ? "" : name.trim();
  }

  private static List<Document> documentsOf(Database db, String type) {
    List<Document> out = new ArrayList<>();
    try {
      var design = db.getDesign();
      switch (type) {
        case "form" -> addNamed(out, design.getForms());
        case "page" -> addNamed(out, design.getPages());
        case "frameset" -> addNamed(out, design.getFramesets());
        case "view" -> addNamed(out, design.getViews());
        case "folder" -> addNamed(out, design.getFolders());
        case "subform" -> addNamed(out, design.getSubforms());
        case "agent" -> addNamed(out, design.getAgents());
        case "outline" -> addNamed(out, design.getOutlines());
        case "navigator" -> addNamed(out, design.getNavigators());
        case "scriptlibrary" ->
            addNamed(
                out,
                design
                    .getScriptLibraries()
                    .filter(el -> !WebServices.isConsumer(el.getDocument())));
        case "sharedfield" -> addNamed(out, design.getSharedFields());
        case "sharedcolumn" -> addNamed(out, design.getSharedColumns());
        case "image", "dbicon" -> addNamed(out, design.getImageResources());
        case "fileresource" -> addNamed(out, design.getFileResources());
        case "stylesheet" -> addNamed(out, design.getStyleSheets());
        case "theme" -> addNamed(out, design.getThemes());
        case "xpage" -> addNamed(out, design.getXPages());
        case "sharedactions" -> {
          for (var el : SharedActionsNotes.list(db)) {
            out.add(el.getDocument());
          }
        }
        case "customcontrol" -> {
          for (CustomControls.Entry entry : CustomControls.list(db)) {
            out.add(entry.document());
          }
        }
        case "webservice" -> {
          for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.PROVIDER)) {
            out.add(entry.document());
          }
        }
        case "webserviceconsumer" -> {
          for (WebServices.Entry entry : WebServices.list(db, WebServices.Kind.CONSUMER)) {
            out.add(entry.document());
          }
        }
        default -> {
          for (BulkOnlyNotes.Entry entry : BulkOnlyNotes.list(db, Set.of())) {
            if (type.equals(entry.type())) {
              out.add(entry.document());
            }
          }
        }
      }
    } catch (RuntimeException ignored) {
      return out;
    }
    return out;
  }

  private static void addNamed(
      List<Document> out,
      java.util.stream.Stream<? extends DesignElement.NamedDesignElement> stream) {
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
        if (el != null && el.getDocument() != null) {
          out.add(el.getDocument());
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
  }

  private static String liveName(String type, Document doc) {
    if (doc == null) {
      return "";
    }
    if ("sharedactions".equals(type)) {
      String title = itemText(doc, "$TITLE");
      if (title != null && !title.isBlank()) {
        return title.trim();
      }
      String script = itemText(doc, "$$ScriptName");
      return script == null || script.isBlank() ? "$ACTIONS" : script.trim();
    }
    String title = itemText(doc, "$TITLE");
    if (title != null && !title.isBlank()) {
      String first = title.split("\\|", 2)[0].trim();
      return "agent".equals(type) ? DesignDxl.unwrapAgentTitle(first) : first;
    }
    return "";
  }

  private static Optional<Document> findExactTitle(Database db, String type, String want) {
    for (Document doc : documentsOf(db, type)) {
      if (want.equalsIgnoreCase(liveName(type, doc))) {
        return Optional.of(doc);
      }
    }
    return Optional.empty();
  }

  private static int countExactTitle(Database db, String type, String want) {
    int n = 0;
    for (Document doc : documentsOf(db, type)) {
      if (want.equalsIgnoreCase(liveName(type, doc))) {
        n++;
      }
    }
    return n;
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

  private static String stagingName(int seq, String finalName) {
    String staging = "kybersame" + seq + "x" + Integer.toHexString(finalName.hashCode());
    // CustomControls.isCustomControl requires $TITLE to end in .xsp.
    if (finalName != null && finalName.toLowerCase(Locale.ROOT).endsWith(".xsp")) {
      staging += ".xsp";
    }
    return staging;
  }

  private static String rootNameAttribute(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return null;
    }
    java.util.regex.Matcher root =
        java.util.regex.Pattern.compile("(?is)<([A-Za-z][\\w:.-]*)\\b([^>]*)>").matcher(dxl);
    if (!root.find()) {
      return null;
    }
    java.util.regex.Matcher name =
        java.util.regex.Pattern.compile("(?i)\\bname=(['\"])(.*?)\\1").matcher(root.group(2));
    if (!name.find()) {
      return null;
    }
    String value = name.group(2);
    return value == null || value.isBlank() ? null : value.trim();
  }

  /**
   * DXL REPLACE of a same-title clone often keeps the primary's item values. Image language copies
   * lose {@code $BabelInfo} / {@code $LastBuildTime}; shared-field copies keep the primary {@code
   * $TemplateBuildDate}. Write the staged DXL items back onto the clone.
   */
  static void restoreItemsFromDxl(Database db, Document twin, String dxl)
      throws KeepExceptionServer {
    if (db == null || twin == null || dxl == null || dxl.isBlank()) {
      return;
    }
    List<RestoredItem> items;
    try {
      items = itemsFromDxl(dxl);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title item parse failed: %s", message);
    }
    if (items.isEmpty()) {
      return;
    }
    try {
      Document live = twin;
      String unid = twin.getUNID();
      if (unid != null && !unid.isBlank()) {
        live = db.getDocumentByUNID(unid).orElse(twin);
      }
      Map<String, RestoredItem> liveItems = new LinkedHashMap<>();
      try {
        DxlExporter exporter = DxlExportOptions.create(db);
        for (RestoredItem liveItem : itemsFromDxl(exporter.exportDocument(live))) {
          liveItems.put(liveItem.name(), liveItem);
        }
      } catch (Exception ignored) {
        liveItems.clear();
      }
      boolean dirty = false;
      for (RestoredItem item : items) {
        RestoredItem current = liveItems.get(item.name());
        if (current != null && itemsEqual(item, current)) {
          continue;
        }
        Object value = item.value();
        if ("datetime".equals(item.kind()) && value instanceof String raw) {
          value = db.getParentDominoClient().createDateTime(dxlDateTimeToIso(raw));
        }
        live.replaceItemValue(item.name(), value);
        dirty = true;
      }
      if (dirty) {
        live.save();
      }
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title item restore failed: %s", message);
    }
  }

  static List<RestoredItem> itemsFromDxl(String dxl) throws Exception {
    List<RestoredItem> out = new ArrayList<>();
    if (dxl == null || dxl.isBlank()) {
      return out;
    }
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    factory.setValidating(false);
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setExpandEntityReferences(false);
    org.w3c.dom.Document xml =
        factory.newDocumentBuilder().parse(new InputSource(new StringReader(dxl)));
    Element root = xml.getDocumentElement();
    if (root == null) {
      return out;
    }
    NodeList nodes = root.getElementsByTagNameNS("*", "item");
    if (nodes.getLength() == 0) {
      nodes = root.getElementsByTagName("item");
    }
    for (int i = 0; i < nodes.getLength(); i++) {
      Node node = nodes.item(i);
      if (!(node instanceof Element item)) {
        continue;
      }
      String name = item.getAttribute("name");
      if (name == null || name.isBlank() || SKIP_RESTORE_ITEMS.contains(name)) {
        continue;
      }
      RestoredItem parsed = parseItem(name, item);
      if (parsed != null) {
        out.add(parsed);
      }
    }
    return out;
  }

  private static RestoredItem parseItem(String name, Element item) {
    Element payload = firstPayload(item);
    if (payload == null) {
      return null;
    }
    String kind = localName(payload);
    if ("text".equals(kind)) {
      return new RestoredItem(name, "text", payload.getTextContent());
    }
    if ("number".equals(kind)) {
      String raw = payload.getTextContent();
      if (raw == null || raw.isBlank()) {
        return null;
      }
      try {
        if (raw.contains(".") || raw.contains("e") || raw.contains("E")) {
          return new RestoredItem(name, "number", Double.parseDouble(raw.trim()));
        }
        return new RestoredItem(name, "number", Long.parseLong(raw.trim()));
      } catch (NumberFormatException ignored) {
        return new RestoredItem(name, "text", raw.trim());
      }
    }
    if ("datetime".equals(kind)) {
      String raw = payload.getTextContent();
      if (raw == null || raw.isBlank()) {
        return null;
      }
      return new RestoredItem(name, "datetime", raw.trim());
    }
    if ("textlist".equals(kind)) {
      return new RestoredItem(name, "textlist", childTexts(payload, "text"));
    }
    if ("numberlist".equals(kind) || "datetimelist".equals(kind)) {
      return null;
    }
    return null;
  }

  private static Element firstPayload(Element item) {
    NodeList children = item.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element el) {
        String kind = localName(el);
        if ("text".equals(kind)
            || "number".equals(kind)
            || "datetime".equals(kind)
            || "textlist".equals(kind)
            || "numberlist".equals(kind)
            || "datetimelist".equals(kind)
            || "rawitemdata".equals(kind)
            || "richtext".equals(kind)
            || "formula".equals(kind)) {
          if ("rawitemdata".equals(kind) || "richtext".equals(kind) || "formula".equals(kind)) {
            return null;
          }
          return el;
        }
      }
    }
    return null;
  }

  private static List<String> childTexts(Element parent, String childName) {
    List<String> out = new ArrayList<>();
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element el && childName.equals(localName(el))) {
        out.add(el.getTextContent() == null ? "" : el.getTextContent());
      }
    }
    return out;
  }

  private static String localName(Element el) {
    String local = el.getLocalName();
    if (local != null && !local.isBlank()) {
      return local.toLowerCase(Locale.ROOT);
    }
    String tag = el.getTagName();
    return tag == null ? "" : tag.toLowerCase(Locale.ROOT);
  }

  /**
   * JNX {@code createDateTime(String)} wants ISO-8601. Domino DXL writes {@code
   * 20250327T104459,52-05}.
   */
  static String dxlDateTimeToIso(String raw) {
    if (raw == null || raw.isBlank()) {
      return raw;
    }
    String value = raw.trim();
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile(
                "^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})(?:,(\\d{1,2}))?([+-]\\d{2})(\\d{2})?$")
            .matcher(value);
    if (!m.matches()) {
      return value;
    }
    String hundredths = m.group(7);
    String fraction = "";
    if (hundredths != null && !hundredths.isBlank()) {
      if (hundredths.length() == 1) {
        hundredths = hundredths + "0";
      }
      fraction = "." + hundredths;
    }
    String tzHours = m.group(8);
    String tzMinutes = m.group(9) == null || m.group(9).isBlank() ? "00" : m.group(9);
    return m.group(1)
        + "-"
        + m.group(2)
        + "-"
        + m.group(3)
        + "T"
        + m.group(4)
        + ":"
        + m.group(5)
        + ":"
        + m.group(6)
        + fraction
        + tzHours
        + ":"
        + tzMinutes;
  }

  static boolean itemsEqual(RestoredItem left, RestoredItem right) {
    if (left == null || right == null) {
      return false;
    }
    if (!left.kind().equals(right.kind())) {
      return false;
    }
    if ("textlist".equals(left.kind())) {
      return String.valueOf(left.value()).equals(String.valueOf(right.value()));
    }
    if ("datetime".equals(left.kind())) {
      return String.valueOf(left.value()).equals(String.valueOf(right.value()));
    }
    return String.valueOf(left.value()).equals(String.valueOf(right.value()));
  }

  /**
   * Image DXL REPLACE of a same-title clone can keep the primary gif/jpeg. Splice the staged
   * payload into the live clone DXL and REPLACE by UNID.
   */
  static void restoreBinaryPayload(DxlImporter importer, Database db, Document twin, String dxl)
      throws KeepExceptionServer {
    if (importer == null || db == null || twin == null || dxl == null || dxl.isBlank()) {
      return;
    }
    String want = BinaryDesignResource.extractFileData(dxl);
    if (want == null || want.isBlank()) {
      return;
    }
    want = want.replaceAll("\\s+", "");
    try {
      Document live = twin;
      String unid = twin.getUNID();
      if (unid != null && !unid.isBlank()) {
        live = db.getDocumentByUNID(unid).orElse(twin);
      }
      DxlExporter exporter = DxlExportOptions.create(db);
      String liveDxl = exporter.exportDocument(live);
      String have = BinaryDesignResource.extractFileData(liveDxl);
      if (have != null) {
        have = have.replaceAll("\\s+", "");
      }
      if (want.equals(have)) {
        return;
      }
      String patched = BinaryDesignResource.replaceFileData(liveDxl, want);
      String toImport = DesignUpsert.preserveIdentity(patched, liveDxl);
      DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title binary restore failed: %s", message);
    }
  }

  static void dropInjectedMimeType(Database db, Document twin, String dxl, String type)
      throws KeepExceptionServer {
    // File resources store MIME as $MimeType even when DXL only shows root mimetype=.
    // Dropping that item strips mimetype='image/svg+xml' from language copies.
    if ((!"image".equals(type) && !"dbicon".equals(type))
        || db == null
        || twin == null
        || dxl == null
        || dxl.contains("$MimeType")) {
      return;
    }
    try {
      Document live = liveTwin(db, twin);
      if (live.hasItem("$MimeType")) {
        live.removeItem("$MimeType");
        live.save();
      }
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title MimeType drop failed: %s", message);
    }
  }

  /**
   * One REPLACE after clone restore. Separate REPLACE passes dropped image {@code refresh='true'}
   * and file-resource {@code mimetype}. Apply item order, datetime {@code dst}, and those root
   * attributes together.
   */
  static void restoreLiveIdentity(DxlImporter importer, Database db, Document twin, String dxl)
      throws KeepExceptionServer {
    if (importer == null || db == null || twin == null || dxl == null || dxl.isBlank()) {
      return;
    }
    try {
      Document live = liveTwin(db, twin);
      DxlExporter exporter = DxlExportOptions.create(db);
      String liveDxl = exporter.exportDocument(live);
      String patched = patchLiveIdentity(liveDxl, dxl);
      if (patched.equals(liveDxl)) {
        return;
      }
      String toImport = DesignUpsert.preserveIdentity(patched, liveDxl);
      DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title identity restore failed: %s", message);
    }
  }

  static String patchLiveIdentity(String liveDxl, String sourceDxl) {
    if (liveDxl == null || liveDxl.isBlank() || sourceDxl == null || sourceDxl.isBlank()) {
      return liveDxl;
    }
    String patched = reorderItemsLike(liveDxl, sourceDxl);
    patched = restoreDatetimeDstInDxl(patched, sourceDxl);
    patched = copyRootAttrs(patched, sourceDxl);
    return patched;
  }

  static String restoreDatetimeDstInDxl(String liveDxl, String sourceDxl) {
    if (liveDxl == null || sourceDxl == null || !sourceDxl.contains("dst=")) {
      return liveDxl;
    }
    String patched = liveDxl;
    java.util.regex.Matcher src =
        java.util.regex.Pattern.compile(
                "(?is)<item\\s+name=(['\"])([^'\"]+)\\1[^>]*>\\s*<datetime\\s+dst=(['\"])true\\3>([^<]+)</datetime>")
            .matcher(sourceDxl);
    while (src.find()) {
      String item = src.group(2);
      String stamp = src.group(4);
      java.util.regex.Pattern liveItem =
          java.util.regex.Pattern.compile(
              "(?is)(<item\\s+name=(['\"])"
                  + java.util.regex.Pattern.quote(item)
                  + "\\2[^>]*>\\s*<datetime)( dst=(['\"])true\\4)?(>"
                  + java.util.regex.Pattern.quote(stamp)
                  + "</datetime>)");
      java.util.regex.Matcher m = liveItem.matcher(patched);
      if (m.find() && m.group(3) == null) {
        patched = m.replaceFirst("$1 dst='true'$5");
      }
    }
    return patched;
  }

  static String copyRootAttrs(String liveDxl, String sourceDxl) {
    if (liveDxl == null || sourceDxl == null) {
      return liveDxl;
    }
    String patched = liveDxl;
    for (String attr : List.of("mimetype", "refresh", "noquery")) {
      String want = rootAttr(sourceDxl, attr);
      if (want == null) {
        continue;
      }
      patched = setRootAttr(patched, attr, want);
    }
    return patched;
  }

  private static String rootAttr(String dxl, String attr) {
    if (dxl == null || dxl.isBlank() || attr == null || attr.isBlank()) {
      return null;
    }
    java.util.regex.Matcher root = ROOT_TAG.matcher(dxl);
    if (!root.find()) {
      return null;
    }
    java.util.regex.Matcher found =
        java.util.regex.Pattern.compile(
                "(?i)\\b" + java.util.regex.Pattern.quote(attr) + "=(['\"])(.*?)\\1")
            .matcher(root.group(2));
    if (!found.find()) {
      return null;
    }
    String value = found.group(2);
    return value == null || value.isBlank() ? null : value;
  }

  private static String setRootAttr(String dxl, String attr, String value) {
    if (dxl == null || dxl.isBlank() || attr == null || attr.isBlank()) {
      return dxl;
    }
    java.util.regex.Matcher root = ROOT_TAG.matcher(dxl);
    if (!root.find()) {
      return dxl;
    }
    String attrs = root.group(2);
    java.util.regex.Matcher found =
        java.util.regex.Pattern.compile(
                "(?i)(?:^|\\s)" + java.util.regex.Pattern.quote(attr) + "=(['\"])(.*?)\\1")
            .matcher(attrs);
    String updated;
    if (value == null || value.isBlank()) {
      if (!found.find()) {
        return dxl;
      }
      updated = attrs.substring(0, found.start()) + attrs.substring(found.end());
    } else if (found.find()) {
      updated =
          attrs.substring(0, found.start())
              + " "
              + attr
              + "='"
              + value.replace("'", "&apos;")
              + "'"
              + attrs.substring(found.end());
    } else {
      updated = attrs + " " + attr + "='" + value.replace("'", "&apos;") + "'";
    }
    return dxl.substring(0, root.start())
        + "<"
        + root.group(1)
        + updated
        + ">"
        + dxl.substring(root.end());
  }

  static String reorderItemsLike(String liveDxl, String sourceDxl) {
    List<String> want = itemNames(sourceDxl);
    List<String> have = itemNames(liveDxl);
    if (want.isEmpty() || want.equals(have)) {
      return liveDxl;
    }
    java.util.regex.Pattern item = java.util.regex.Pattern.compile("(?is)<item\\b[^>]*>.*?</item>");
    java.util.regex.Matcher liveMatch = item.matcher(liveDxl);
    Map<String, String> byName = new LinkedHashMap<>();
    List<String> liveBlocks = new ArrayList<>();
    while (liveMatch.find()) {
      String block = liveMatch.group();
      liveBlocks.add(block);
      String name = itemName(block);
      if (name != null && !byName.containsKey(name)) {
        byName.put(name, block);
      }
    }
    if (liveBlocks.isEmpty()) {
      return liveDxl;
    }
    List<String> ordered = new ArrayList<>();
    Set<String> used = new java.util.LinkedHashSet<>();
    for (String name : want) {
      String block = byName.get(name);
      if (block != null && used.add(name)) {
        ordered.add(block);
      }
    }
    for (String block : liveBlocks) {
      String name = itemName(block);
      if (name == null || used.add(name)) {
        ordered.add(block);
      }
    }
    if (ordered.size() != liveBlocks.size()) {
      return liveDxl;
    }
    java.util.regex.Matcher rewrite = item.matcher(liveDxl);
    StringBuffer out = new StringBuffer();
    int i = 0;
    while (rewrite.find()) {
      rewrite.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(ordered.get(i++)));
    }
    rewrite.appendTail(out);
    return out.toString();
  }

  private static List<String> itemNames(String dxl) {
    List<String> names = new ArrayList<>();
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile("(?is)<item\\s+name=(['\"])([^'\"]+)\\1").matcher(dxl);
    while (m.find()) {
      names.add(m.group(2));
    }
    return names;
  }

  private static String itemName(String block) {
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile("(?is)<item\\s+name=(['\"])([^'\"]+)\\1").matcher(block);
    return m.find() ? m.group(2) : null;
  }

  private static Document liveTwin(Database db, Document twin) {
    try {
      String unid = twin.getUNID();
      if (unid != null && !unid.isBlank()) {
        return db.getDocumentByUNID(unid).orElse(twin);
      }
    } catch (Exception ignored) {
      // keep twin
    }
    return twin;
  }

  private static void renameImageTitle(Database db, Document twin, String title)
      throws KeepExceptionServer {
    if (db == null || twin == null || title == null || title.isBlank()) {
      throw new KeepExceptionServer("same-title $DBIcon rename missing document or title");
    }
    try {
      Document live = liveTwin(db, twin);
      live.replaceItemValue("$TITLE", title);
      if (live.hasItem("$FileNames")) {
        live.replaceItemValue("$FileNames", title);
      }
      live.sign();
      live.save();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer("same-title $DBIcon rename to %s failed: %s", title, message);
    }
  }

  record RestoredItem(String name, String kind, Object value) {}

  /** Root tag matcher that keeps {@code >} inside quoted attribute values. */
  private static final java.util.regex.Pattern ROOT_TAG =
      java.util.regex.Pattern.compile(
          "(?is)<([A-Za-z][\\w:.-]*)\\b((?:[^>'\\\"]|'[^']*'|\\\"[^\\\"]*\\\")*)>");

  private static final Set<String> SKIP_RESTORE_ITEMS =
      Set.of(
          "$TITLE",
          "$Flags",
          "$FlagsExt",
          "$LANGUAGE",
          "$UpdatedBy",
          "$Revisions",
          "$DesignerVersion",
          "$$ScriptName",
          "$FileNames",
          "$FileData",
          "$ClassIndexItem");

  private static void restoreLanguage(Database db, Document twin, String dxl) {
    String lang = languageFromDxl(dxl);
    if (twin == null || lang == null || lang.isBlank()) {
      return;
    }
    try {
      Document live = twin;
      String unid = twin.getUNID();
      if (unid != null && !unid.isBlank()) {
        live = db.getDocumentByUNID(unid).orElse(twin);
      }
      live.replaceItemValue("$LANGUAGE", lang);
      live.save();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      KyberLog.warn(LOG, "same-title language restore failed lang=" + lang + " " + message);
    }
  }

  private static String languageFromDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    java.util.regex.Matcher item =
        java.util.regex.Pattern.compile(
                "(?is)<item\\s+name=(['\"])\\$LANGUAGE\\1[^>]*>\\s*<text>(.*?)</text>\\s*</item>")
            .matcher(dxl);
    if (item.find()) {
      String lang = item.group(2);
      return lang == null ? "" : lang.trim();
    }
    java.util.regex.Matcher root =
        java.util.regex.Pattern.compile("(?is)<([A-Za-z][\\w:.-]*)\\b([^>]*)>").matcher(dxl);
    if (!root.find()) {
      return "";
    }
    java.util.regex.Matcher langAttr =
        java.util.regex.Pattern.compile("(?i)\\blanguage=(['\"])(.*?)\\1").matcher(root.group(2));
    if (!langAttr.find()) {
      return "";
    }
    String lang = langAttr.group(2);
    return lang == null ? "" : lang.trim();
  }
}
