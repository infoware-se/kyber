package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.ScriptLibrary;
import com.hcl.domino.dxl.DxlExporter;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compile LotusScript after DXL import.
 *
 * <p>Script libraries are compiled in {@code Use}-dependency order (callees first), with retry
 * passes. Web service consumers and providers compile next, then libraries retry so a library that
 * {@code Use}s a consumer can see {@code PostData}. Forms/views/agents compile after libraries.
 */
final class DesignLotusScriptCompile {

  private static final Pattern USE_STMT =
      Pattern.compile("(?im)^\\s*Use\\s+(?:\"([^\"]+)\"|&quot;(.+?)&quot;)");
  private static final Pattern USELSX_STMT =
      Pattern.compile("(?im)^\\s*UseLSX\\s+(?:\"([^\"]+)\"|&quot;(.+?)&quot;)");

  /** Provider LotusScript lives in {@code $AssistAction} as base64 {@code rawitemdata}. */
  private static final Pattern RAW_ITEM =
      Pattern.compile("(?is)<rawitemdata\\b[^>]*>(.*?)</rawitemdata>");

  private DesignLotusScriptCompile() {}

  /** Result shape for {@code PUT /import} when no design notes were written. */
  static JsonObject emptyResult() {
    return new JsonObject()
        .put("compiledCount", 0)
        .put("skippedCount", 0)
        .put("errorCount", 0)
        .put("compiled", new JsonArray())
        .put("skipped", new JsonArray())
        .put("errors", new JsonArray());
  }

  static JsonObject compileAll(Database db) {
    JsonArray compiled = new JsonArray();
    JsonArray skipped = new JsonArray();
    JsonArray errors = new JsonArray();
    Set<String> done = new HashSet<>();

    compileScriptLibrariesOrdered(db, compiled, skipped, errors, done);
    compileWebServices(db, WebServices.Kind.CONSUMER, compiled, skipped, errors, done);
    compileWebServices(db, WebServices.Kind.PROVIDER, compiled, skipped, errors, done);
    // Libraries such as IASAgentHandler Use a web service consumer. Compiling the library
    // before that consumer leaves Call ….PostData as "Not a sub or function name". Retry
    // libraries after consumers and providers are compiled.
    compileScriptLibrariesOrdered(db, compiled, skipped, errors, done);

    db.getDesign()
        .getDatabaseScriptLibrary()
        .ifPresent(
            el -> compileOne(db, el, "databasescript", null, compiled, skipped, errors, done));

    SharedActionsNotes.stream(db)
        .forEach(el ->
            compileOne(
                db,
                el,
                "sharedactions",
                SharedActionsNotes.nameOf(el),
                compiled,
                skipped,
                errors,
                done));

    DxlExporter exporter = DxlExportOptions.create(db);
    compileStream(
        db, exporter, db.getDesign().getAgents(), "agent", compiled, skipped, errors, done);
    compileStream(db, exporter, db.getDesign().getForms(), "form", compiled, skipped, errors, done);
    compileStream(
        db, exporter, db.getDesign().getSubforms(), "subform", compiled, skipped, errors, done);
    compileStream(db, exporter, db.getDesign().getViews(), "view", compiled, skipped, errors, done);
    compileStream(
        db, exporter, db.getDesign().getFolders(), "folder", compiled, skipped, errors, done);
    compileStream(db, exporter, db.getDesign().getPages(), "page", compiled, skipped, errors, done);
    compileStream(
        db, exporter, db.getDesign().getOutlines(), "outline", compiled, skipped, errors, done);
    compileStream(
        db, exporter, db.getDesign().getFramesets(), "frameset", compiled, skipped, errors, done);
    compileStream(
        db,
        exporter,
        db.getDesign().getSharedFields(),
        "sharedfield",
        compiled,
        skipped,
        errors,
        done);
    compileStream(
        db,
        exporter,
        db.getDesign().getSharedColumns(),
        "sharedcolumn",
        compiled,
        skipped,
        errors,
        done);
    db.getDesign()
        .getAboutDocument()
        .ifPresent(
            el -> compileSingleton(db, exporter, el, "about", compiled, skipped, errors, done));
    db.getDesign()
        .getUsingDocument()
        .ifPresent(
            el -> compileSingleton(db, exporter, el, "using", compiled, skipped, errors, done));
    compileStream(
        db, exporter, db.getDesign().getNavigators(), "navigator", compiled, skipped, errors, done);

    return new JsonObject()
        .put("compiledCount", compiled.size())
        .put("skippedCount", skipped.size())
        .put("errorCount", errors.size())
        .put("compiled", compiled)
        .put("skipped", skipped)
        .put("errors", errors);
  }

  /**
   * Bottom-up: libraries with no {@code Use} first, then dependents. Three passes so late successes
   * unlock the next tier.
   */
  private static void compileScriptLibrariesOrdered(
      Database db, JsonArray compiled, JsonArray skipped, JsonArray errors, Set<String> done) {
    List<ScriptLibrary> libs = db.getDesign().getScriptLibraries().toList();
    if (libs.isEmpty()) {
      return;
    }

    DxlExporter exporter = DxlExportOptions.create(db);
    Map<String, ScriptLibrary> byName = new LinkedHashMap<>();
    Map<String, List<String>> uses = new HashMap<>();

    for (ScriptLibrary lib : libs) {
      if (WebServices.isConsumer(lib.getDocument())) {
        continue;
      }
      String name = primaryTitle(lib.getTitle());
      if (name == null || name.isBlank()) {
        continue;
      }
      byName.put(name.toLowerCase(Locale.ROOT), lib);
      uses.put(name.toLowerCase(Locale.ROOT), extractUses(exporter, lib));
    }

    List<String> order = topologicalOrder(byName.keySet(), uses);

    for (int pass = 0; pass < 3; pass++) {
      int before = done.size();
      for (String key : order) {
        ScriptLibrary lib = byName.get(key);
        if (lib == null) {
          continue;
        }
        String title = primaryTitle(lib.getTitle());
        compileScriptLibrary(db, exporter, lib, title, compiled, skipped, errors, done);
      }
      // Also any lib missing from order (cycle / unnamed edge)
      for (Map.Entry<String, ScriptLibrary> e : byName.entrySet()) {
        if (!order.contains(e.getKey())) {
          String title = primaryTitle(e.getValue().getTitle());
          compileScriptLibrary(db, exporter, e.getValue(), title, compiled, skipped, errors, done);
        }
      }
      if (done.size() == before) {
        break;
      }
    }
  }

  private static List<String> extractUses(DxlExporter exporter, ScriptLibrary lib) {
    try {
      List<String> out = new ArrayList<>();
      for (String dep : usedModules(exporter.exportDocument(lib.getDocument()))) {
        out.add(dep.toLowerCase(Locale.ROOT));
      }
      return out;
    } catch (Exception ignored) {
      // fall through — unordered compile still attempted
      return new ArrayList<>();
    }
  }

  /** {@code Use "…"} module names in source order. */
  static List<String> usedModules(String dxl) {
    return matchModules(USE_STMT, dxl);
  }

  /** {@code UseLSX "…"} module names in source order. */
  static List<String> usedLsxModules(String dxl) {
    return matchModules(USELSX_STMT, dxl);
  }

  private static List<String> matchModules(Pattern pattern, String dxl) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    if (dxl == null || dxl.isBlank()) {
      return new ArrayList<>();
    }
    collectModules(pattern, dxl, out);
    Matcher raw = RAW_ITEM.matcher(dxl);
    while (raw.find()) {
      String decoded = decodeRawItem(raw.group(1));
      if (decoded != null) {
        collectModules(pattern, decoded, out);
      }
    }
    return new ArrayList<>(out);
  }

  private static void collectModules(Pattern pattern, String source, Set<String> out) {
    Matcher m = pattern.matcher(source);
    while (m.find()) {
      String dep = m.group(1) != null ? m.group(1) : m.group(2);
      if (dep != null && !dep.isBlank()) {
        out.add(dep.trim());
      }
    }
  }

  private static String decodeRawItem(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String b64 = raw.replaceAll("\\s+", "");
    if (b64.isEmpty()) {
      return null;
    }
    try {
      return new String(Base64.getDecoder().decode(b64), StandardCharsets.ISO_8859_1);
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }

  /** Kahn-style topo sort; leftover nodes (cycles) appended in name order. */
  private static List<String> topologicalOrder(Set<String> nodes, Map<String, List<String>> uses) {
    Map<String, Integer> indegree = new HashMap<>();
    Map<String, List<String>> dependents = new HashMap<>();
    for (String n : nodes) {
      indegree.put(n, 0);
      dependents.put(n, new ArrayList<>());
    }
    for (String n : nodes) {
      for (String dep : uses.getOrDefault(n, List.of())) {
        if (!nodes.contains(dep)) {
          continue; // external / missing
        }
        dependents.get(dep).add(n);
        indegree.put(n, indegree.get(n) + 1);
      }
    }

    List<String> queue = new ArrayList<>();
    for (String n : nodes) {
      if (indegree.get(n) == 0) {
        queue.add(n);
      }
    }
    queue.sort(String.CASE_INSENSITIVE_ORDER);

    List<String> order = new ArrayList<>();
    while (!queue.isEmpty()) {
      String n = queue.remove(0);
      order.add(n);
      List<String> nexts = new ArrayList<>(dependents.get(n));
      nexts.sort(String.CASE_INSENSITIVE_ORDER);
      for (String d : nexts) {
        int v = indegree.get(d) - 1;
        indegree.put(d, v);
        if (v == 0) {
          queue.add(d);
          queue.sort(String.CASE_INSENSITIVE_ORDER);
        }
      }
    }

    List<String> leftover = new ArrayList<>();
    for (String n : nodes) {
      if (!order.contains(n)) {
        leftover.add(n);
      }
    }
    leftover.sort(String.CASE_INSENSITIVE_ORDER);
    order.addAll(leftover);
    return order;
  }

  private static void compileSingleton(
      Database db,
      DxlExporter exporter,
      DesignElement el,
      String type,
      JsonArray compiled,
      JsonArray skipped,
      JsonArray errors,
      Set<String> done) {
    if (el == null) {
      return;
    }
    if (!shouldCompileLotusScript(exporter, el, type)) {
      skipNotLotusScript(type, type, skipped, done);
      return;
    }
    compileOne(db, el, type, type, compiled, skipped, errors, done);
  }

  private static void compileStream(
      Database db,
      DxlExporter exporter,
      Stream<? extends DesignElement> stream,
      String type,
      JsonArray compiled,
      JsonArray skipped,
      JsonArray errors,
      Set<String> done) {
    List<DesignElement> list = new ArrayList<>();
    try {
      var it = stream.iterator();
      while (true) {
        DesignElement el;
        try {
          if (!it.hasNext()) {
            break;
          }
          el = it.next();
        } catch (RuntimeException skippedEl) {
          continue;
        }
        if (el != null) {
          list.add(el);
        }
      }
    } catch (RuntimeException ignored) {
      // e.g. frameset Optional.empty — skip remaining of this type
    }
    for (DesignElement el : list) {
      try {
        String title = titleOf(el);
        if (!shouldCompileLotusScript(exporter, el, type)) {
          skipNotLotusScript(type, title, skipped, done);
          continue;
        }
        compileOne(db, el, type, title, compiled, skipped, errors, done);
      } catch (RuntimeException skippedEl) {
        // keep compiling other elements
      }
    }
  }

  /**
   * Formula, simple-action, and Java agents throw {@code Note item not found (0x222)} from {@code
   * compileLotusScript}. Shared fields without LotusScript do the same. Per-element import already
   * compiles only agents whose DXL contains {@code <lotusscript>}. Frameset {@code
   * compileLotusScript} rebuilds {@code $FrameSet} and flattens nested framesets.
   */
  static boolean shouldCompileLotusScript(DxlExporter exporter, DesignElement el, String type) {
    if (el == null) {
      return false;
    }
    if (!"agent".equals(type)
        && !"sharedfield".equals(type)
        && !"sharedcolumn".equals(type)
        && !"frameset".equals(type)
        && !"about".equals(type)
        && !"using".equals(type)
        && !"navigator".equals(type)) {
      return true;
    }
    try {
      String dxl = exporter.exportDocument(el.getDocument());
      if ("agent".equals(type)) {
        return AgentKinds.LOTUSSCRIPT.equals(AgentKinds.detect(dxl));
      }
      return dxl != null && dxl.toLowerCase(Locale.ROOT).contains("<lotusscript");
    } catch (Exception e) {
      return false;
    }
  }

  static boolean isLotusScriptAgentDxl(String dxl) {
    return AgentKinds.LOTUSSCRIPT.equals(AgentKinds.detect(dxl));
  }

  private static void skipNotLotusScript(
      String type, String title, JsonArray skipped, Set<String> done) {
    String key = type + "|" + (title == null ? "" : title);
    if (done.contains(key)) {
      return;
    }
    JsonObject row = new JsonObject().put("type", type);
    if (title != null && !title.isBlank()) {
      row.put("name", title);
    }
    row.put("message", "not LotusScript");
    skipped.add(row);
    done.add(key);
  }

  /**
   * Compile LotusScript web service consumers and providers. {@code compileAll} previously walked
   * consumers as script libraries and skipped them as {@code not LotusScript}; providers were not
   * walked at all.
   */
  private static void compileWebServices(
      Database db,
      WebServices.Kind kind,
      JsonArray compiled,
      JsonArray skipped,
      JsonArray errors,
      Set<String> done) {
    String type = kind == WebServices.Kind.CONSUMER ? "webserviceconsumer" : "webservice";
    for (WebServices.Entry entry : WebServices.list(db, kind)) {
      String title = entry.name();
      if (!WebServices.isLotusScript(db, entry.document(), kind)) {
        skipNotLotusScript(type, title, skipped, done);
        continue;
      }
      try {
        DesignElement el = WebServices.asDesignElement(db, entry.document()).orElse(null);
        if (el == null) {
          skipNotLotusScript(type, title, skipped, done);
          continue;
        }
        compileOne(db, el, type, title, compiled, skipped, errors, done);
      } catch (RuntimeException skippedEl) {
        // keep compiling other web services
      }
    }
  }

  /**
   * {@code compileLotusScript} on a JavaScript, SSJS, or Java library rewrites the note and
   * Designer then hangs while reading it. Only LotusScript libraries are compiled.
   */
  private static void compileScriptLibrary(
      Database db,
      DxlExporter exporter,
      ScriptLibrary lib,
      String title,
      JsonArray compiled,
      JsonArray skipped,
      JsonArray errors,
      Set<String> done) {
    if (!isLotusScriptLibrary(exporter, lib)) {
      String key = "scriptlibrary|" + (title == null ? "" : title);
      if (done.contains(key)) {
        return;
      }
      JsonObject row = new JsonObject().put("type", "scriptlibrary");
      if (title != null && !title.isBlank()) {
        row.put("name", title);
      }
      row.put("message", "not LotusScript");
      skipped.add(row);
      done.add(key);
      return;
    }
    compileOne(db, lib, "scriptlibrary", title, compiled, skipped, errors, done);
  }

  static boolean isLotusScriptDxl(String dxl) {
    return ScriptLibraryKinds.LOTUSSCRIPT.equals(ScriptLibraryKinds.detect(dxl));
  }

  private static boolean isLotusScriptLibrary(DxlExporter exporter, ScriptLibrary lib) {
    try {
      return isLotusScriptDxl(exporter.exportDocument(lib.getDocument()));
    } catch (Exception e) {
      return false;
    }
  }

  private static void compileOne(
      Database db,
      DesignElement el,
      String type,
      String name,
      JsonArray compiled,
      JsonArray skipped,
      JsonArray errors,
      Set<String> done) {
    String key = type + "|" + (name == null ? "" : name);
    if (done.contains(key)) {
      return;
    }

    JsonObject row = new JsonObject().put("type", type);
    if (name != null && !name.isBlank()) {
      row.put("name", name);
    }
    try {
      Document doc = el.getDocument();
      doc.compileLotusScript();
      doc.save();
      try {
        if ("webservice".equals(type) || "webserviceconsumer".equals(type)) {
          // Design-element sign can leave a compiled provider HTTP-unsigned.
          doc.sign();
          doc.save();
          if (!doc.isSigned()) {
            row.put("message", "sign after compile left the note unsigned");
            errors.add(row);
            return;
          }
        } else {
          el.sign();
          el.save();
        }
      } catch (Exception signEx) {
        if ("webservice".equals(type) || "webserviceconsumer".equals(type)) {
          String message = signEx.getMessage() == null ? signEx.toString() : signEx.getMessage();
          row.put("message", "sign after compile failed: " + message);
          errors.add(row);
          return;
        }
        // Keep compiled code even if re-sign fails (inconsistent field signatures).
      }
      String missing = missingUseMessage(db, doc);
      if (missing != null) {
        row.put("message", missing);
        removeRowsWithKey(errors, type, name);
        errors.add(row);
        return;
      }
      if ("databasescript".equals(type) && liveDatabaseScriptHasOptionPublic(db, doc)) {
        row.put("message", DatabaseScriptDxlFix.OPTION_PUBLIC_MESSAGE);
        removeRowsWithKey(errors, type, name);
        errors.add(row);
        return;
      }
      compiled.add(row);
      done.add(key);
      removeRowsWithKey(errors, type, name);
      removeRowsWithKey(skipped, type, name);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String missing = missingUseMessage(db, el.getDocument());
      if (missing != null) {
        message = message + "; " + missing;
      }
      row.put("message", message);
      if (isBenign(message)) {
        skipped.add(row);
        done.add(key); // nothing to retry
      } else {
        // leave out of done so a later pass can retry (Use deps may land)
        // But avoid flooding errors array — only record on final failure.
        // Caller does multiple passes; we replace prior error for same key.
        removeRowsWithKey(errors, type, name);
        errors.add(row);
      }
    }
  }

  /**
   * Designer reports {@code Error loading USE or USELSX module: LogHandler}. Domino compile often
   * returns only {@code LotusScript Error - Syntax Error. (error code: 0x2f13)}. Provider {@code
   * Use} lines are read from decoded {@code $AssistAction} {@code rawitemdata}.
   */
  static boolean liveDatabaseScriptHasOptionPublic(Database db, Document doc) {
    if (db == null || doc == null) {
      return false;
    }
    try {
      String dxl = DxlExportOptions.create(db).exportDocument(doc);
      return DatabaseScriptDxlFix.hasOptionPublic(dxl);
    } catch (Exception e) {
      return false;
    }
  }

  static String missingUseMessage(Database db, Document doc) {
    if (db == null || doc == null) {
      return null;
    }
    String dxl;
    try {
      dxl = DxlExportOptions.create(db).exportDocument(doc);
    } catch (Exception e) {
      return null;
    }
    List<String> missingUse = new ArrayList<>();
    List<String> missingLsx = new ArrayList<>();
    for (String name : usedModules(dxl)) {
      if (!useModulePresent(db, name)) {
        missingUse.add(name);
      }
    }
    for (String name : usedLsxModules(dxl)) {
      if (!useLsxPresent(db, name)) {
        missingLsx.add(name);
      }
    }
    if (missingUse.isEmpty() && missingLsx.isEmpty()) {
      return null;
    }
    StringBuilder out = new StringBuilder();
    if (!missingUse.isEmpty()) {
      out.append("missing Use: ").append(String.join(", ", missingUse));
    }
    if (!missingLsx.isEmpty()) {
      if (out.length() > 0) {
        out.append("; ");
      }
      out.append("missing UseLSX: ").append(String.join(", ", missingLsx));
    }
    return out.toString();
  }

  private static boolean useModulePresent(Database db, String name) {
    if (DesignElementLookup.scriptLibrary(db, name).isPresent()) {
      return true;
    }
    return WebServices.find(db, WebServices.Kind.CONSUMER, name).isPresent();
  }

  private static boolean useLsxPresent(Database db, String name) {
    if (name != null && name.startsWith("*")) {
      return true;
    }
    return DesignElementLookup.scriptLibrary(db, name).isPresent();
  }

  private static void removeRowsWithKey(JsonArray arr, String type, String name) {
    for (int i = arr.size() - 1; i >= 0; i--) {
      JsonObject o = arr.getJsonObject(i);
      if (o == null) {
        continue;
      }
      if (!type.equals(o.getString("type"))) {
        continue;
      }
      String n = o.getString("name", "");
      String want = name == null ? "" : name;
      if (n.equals(want)) {
        arr.remove(i);
      }
    }
  }

  private static String titleOf(DesignElement el) {
    if (el instanceof DesignElement.NamedDesignElement named) {
      return primaryTitle(named.getTitle());
    }
    return null;
  }

  /** First segment of {@code Name|Alias}. */
  private static String primaryTitle(String title) {
    if (title == null || title.isBlank()) {
      return title;
    }
    int pipe = title.indexOf('|');
    return (pipe >= 0 ? title.substring(0, pipe) : title).trim();
  }

  private static boolean isBenign(String message) {
    if (message == null || message.isBlank()) {
      return true;
    }
    String lower = message.toLowerCase(Locale.ROOT);
    return lower.contains("no lotusscript")
        || lower.contains("does not contain lotusscript")
        || lower.contains("does not contain any lotusscript")
        || lower.contains("not contain lotusscript")
        || lower.contains("no script")
        || lower.contains("no lotus script")
        || lower.contains("nothing to compile")
        || lower.contains("cannot be compiled")
        || lower.contains("not a lotusscript")
        || lower.contains("7014")
        || lower.contains("7016");
  }
}
