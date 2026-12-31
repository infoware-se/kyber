package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

/**
 * Resolves starter DXL:
 *
 * <ol>
 *   <li>If {@code kyber.nsf} (or configured default NSF) is openable and has at least one element
 *       of the type (and kind, when kinded) — optional {@code template} query picks by
 *       case-insensitive name; otherwise the first match in case-insensitive name order. The
 *       database icon is not a template. About and Using are not templates while they still contain
 *       the usage text written when this database is created.
 *   <li>Else classpath {@code /defaults/{type}.dxl} (embedded JAR fallback). A {@code template}
 *       name that is not found in the NSF is an error (no silent JAR fallback).
 * </ol>
 *
 * <p>Product starters in the JAR are edited via a local {@code kyber_jar.nsf} and the tools under
 * {@code tools/} (seed / sync). That NSF is not part of runtime resolution.
 *
 * <p>Kinded types:
 *
 * <ul>
 *   <li>{@code scriptlibrary} - kind lotusscript|javascript|ssjs|java
 *   <li>{@code agent} - kind lotusscript|formula|simpleaction|java|importedjava
 *   <li>{@code javasource} - kind class|interface|enum (Code &gt; Java)
 * </ul>
 */
final class DesignDefaults {

  private static final String PROPERTIES = "/kyber.properties";
  private static final String PROP_NSF = "kyber.defaultNsf";
  private static final String FALLBACK_NSF = "kyber.nsf";

  private static final String[] EMBEDDED_TYPES = {
    "about",
    "agent",
    "customcontrol",
    "compositeapplication",
    "compositecomponent",
    "databasescript",
    "dataconnection",
    "fileresource",
    "webcontent",
    "folder",
    "form",
    "frameset",
    "image",
    "jar",
    "applet",
    "javasource",
    "navigator",
    "outline",
    "page",
    "scriptlibrary",
    "sharedactions",
    "sharedcolumn",
    "sharedfield",
    "stylesheet",
    "subform",
    "theme",
    "using",
    "view",
    "webservice",
    "webserviceconsumer",
    "wiringproperties",
    "xpage",
    "xpagesresource",
    "xspproperties"
  };

  private DesignDefaults() {}

  static String defaultNsfPath() {
    try (InputStream in = DesignDefaults.class.getResourceAsStream(PROPERTIES)) {
      if (in == null) {
        return FALLBACK_NSF;
      }
      Properties p = new Properties();
      p.load(in);
      String path = p.getProperty(PROP_NSF, FALLBACK_NSF);
      return path == null || path.isBlank() ? FALLBACK_NSF : path.trim();
    } catch (Exception e) {
      return FALLBACK_NSF;
    }
  }

  static String normalizeType(String type) throws KeepExceptionWrongDataRequest {
    if (type == null || type.isBlank()) {
      throw new KeepExceptionWrongDataRequest("type path parameter is required");
    }
    String t = DesignBulkTypes.normalize(type);
    if (DesignBulkTypes.isKnown(t)) {
      return t;
    }
    if (t.endsWith("s")) {
      String singular = t.substring(0, t.length() - 1);
      if (DesignBulkTypes.isKnown(singular)) {
        return singular;
      }
    }
    if (t.endsWith("ies")) {
      String singular = t.substring(0, t.length() - 3) + "y";
      if (DesignBulkTypes.isKnown(singular)) {
        return singular;
      }
    }
    throw new KeepExceptionWrongDataRequest("Unknown design type: " + type);
  }

  static Set<String> embeddedTypes() {
    Set<String> out = new LinkedHashSet<>();
    for (String t : EMBEDDED_TYPES) {
      if (classpathDxl(t).isPresent()) {
        out.add(t);
      }
    }
    return out;
  }

  static Optional<String> classpathDxl(String type) {
    return classpathDxl(type, null);
  }

  static Optional<String> classpathDxl(String type, String kind) {
    String key = DesignBulkTypes.normalize(type);
    String resource = "/defaults/" + key + ".dxl";
    if (kind != null && !kind.isBlank() && isKindedType(key)) {
      try {
        String suffix = embeddedSuffix(key, kind);
        if (!suffix.isEmpty()) {
          resource = "/defaults/" + key + suffix + ".dxl";
        }
      } catch (KeepExceptionWrongDataRequest e) {
        return Optional.empty();
      }
    }
    try (InputStream in = DesignDefaults.class.getResourceAsStream(resource)) {
      if (in == null) {
        return Optional.empty();
      }
      return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /**
   * Infoware logo applied as the database icon when an NSF is created. Not a {@code /defaults}
   * starter — {@code $DBIcon} is the database tile, and {@code defaults/blank} stays the Domino
   * blank snapshot.
   */
  static Optional<String> productDbIconDxl() {
    try (InputStream in = DesignDefaults.class.getResourceAsStream("/defaults/kyber-dbicon.dxl")) {
      if (in == null) {
        return Optional.empty();
      }
      return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /**
   * List starter templates for a type: NSF matches (KyberEnabled defaults DB) plus embedded JAR
   * names when present.
   */
  static JsonObject listTemplates(KeepJnxSession session, String type, String kind)
      throws KeepExceptionWrongDataRequest {
    String key = normalizeType(type);
    String resolvedKind = isKindedType(key) ? normalizeKind(key, kind) : null;
    JsonArray templates = new JsonArray();
    Optional<Database> dbOpt = tryOpenDefaultsDb(session);
    if (dbOpt.isPresent()) {
      try {
        for (JsonObject el : nsfMatches(dbOpt.get(), key, resolvedKind)) {
          JsonObject row =
              new JsonObject()
                  .put("name", el.getString("name", ""))
                  .put("source", "nsf")
                  .put("type", key);
          if (resolvedKind != null) {
            row.put("kind", resolvedKind);
          } else if (isKindedType(key)) {
            String detected = detectKind(key, el.getString("dxl", ""));
            if (detected != null) {
              row.put("kind", detected);
            }
          }
          templates.add(row);
        }
      } catch (Exception ignored) {
        // NSF templates optional when open fails mid-export
      }
    }
    Optional<String> embedded = classpathDxl(key, resolvedKind);
    if (embedded.isPresent()) {
      JsonObject row =
          new JsonObject()
              .put("name", defaultNameFor(key, resolvedKind))
              .put("source", "api")
              .put("type", key);
      if (resolvedKind != null) {
        row.put("kind", resolvedKind);
      }
      templates.add(row);
    }
    return new JsonObject()
        .put("type", key)
        .put("kind", resolvedKind)
        .put("templates", templates)
        .put("count", templates.size());
  }

  /** Resolve starter DXL without writing — same rules as empty create. */
  static JsonObject preview(KeepJnxSession session, String type, String kind, String templateName)
      throws KeepExceptionWrongDataRequest {
    return resolveOne(session, type, kind, templateName);
  }

  private static List<JsonObject> nsfMatches(Database db, String type, String resolvedKind)
      throws Exception {
    JsonArray exported = DesignElementExport.exportAll(db);
    List<JsonObject> matches = new ArrayList<>();
    for (int i = 0; i < exported.size(); i++) {
      JsonObject el = exported.getJsonObject(i);
      String t = DesignBulkTypes.normalize(el.getString("type", ""));
      if (!type.equals(t) || !countsAsStarter(el)) {
        continue;
      }
      if (resolvedKind != null) {
        String detected = detectKind(type, el.getString("dxl", ""));
        if (detected == null || !resolvedKind.equals(detected)) {
          continue;
        }
      }
      matches.add(el);
    }
    return matches;
  }

  static JsonObject resolveOne(KeepJnxSession session, String type)
      throws KeepExceptionWrongDataRequest {
    return resolveOne(session, type, null, null);
  }

  static JsonObject resolveOne(KeepJnxSession session, String type, String kind)
      throws KeepExceptionWrongDataRequest {
    return resolveOne(session, type, kind, null);
  }

  /**
   * Resolve one starter. For kinded types, {@code kind} selects the language/action variant.
   * Prefers an NSF element of matching type/kind; {@code templateName} selects by case-insensitive
   * name when set; otherwise the first alphabetical NSF match. Else JAR — unless {@code
   * templateName} was set and missing from the NSF.
   */
  static JsonObject resolveOne(
      KeepJnxSession session, String type, String kind, String templateName)
      throws KeepExceptionWrongDataRequest {
    String key = normalizeType(type);
    String resolvedKind = isKindedType(key) ? normalizeKind(key, kind) : null;
    String wantTemplate = blankToNull(templateName);

    Optional<JsonObject> fromNsf = fromNsf(session, key, resolvedKind, wantTemplate);
    if (fromNsf.isPresent()) {
      return fromNsf.get();
    }
    if (wantTemplate != null) {
      throw new KeepExceptionWrongDataRequest(
          "No template named '"
              + wantTemplate
              + "' for type '"
              + key
              + (resolvedKind != null ? "' kind '" + resolvedKind : "")
              + "' in "
              + defaultNsfPath());
    }
    Optional<String> embedded = classpathDxl(key, resolvedKind);
    if (embedded.isEmpty()) {
      throw new KeepExceptionWrongDataRequest(
          "No default DXL for type '"
              + key
              + (resolvedKind != null ? "' kind '" + resolvedKind : "")
              + "' (not in "
              + defaultNsfPath()
              + " and not in the API)");
    }
    JsonObject out =
        new JsonObject()
            .put("type", key)
            .put("name", "Default")
            .put("dxl", embedded.get())
            .put("source", "api");
    if (resolvedKind != null) {
      out.put("kind", resolvedKind);
      out.put("name", defaultNameFor(key, resolvedKind));
    }
    return out;
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static boolean isKindedType(String type) {
    return "scriptlibrary".equals(type) || "agent".equals(type) || "javasource".equals(type);
  }

  private static String normalizeKind(String type, String kind)
      throws KeepExceptionWrongDataRequest {
    if ("scriptlibrary".equals(type)) {
      return ScriptLibraryKinds.normalize(kind);
    }
    if ("agent".equals(type)) {
      return AgentKinds.normalize(kind);
    }
    if ("javasource".equals(type)) {
      return JavaSourceKinds.normalize(kind);
    }
    throw new KeepExceptionWrongDataRequest("type does not support kind: " + type);
  }

  private static String embeddedSuffix(String type, String kind)
      throws KeepExceptionWrongDataRequest {
    if ("scriptlibrary".equals(type)) {
      return ScriptLibraryKinds.embeddedSuffix(kind);
    }
    if ("agent".equals(type)) {
      return AgentKinds.embeddedSuffix(kind);
    }
    if ("javasource".equals(type)) {
      return JavaSourceKinds.embeddedSuffix(kind);
    }
    return "";
  }

  private static String detectKind(String type, String dxl) {
    if ("scriptlibrary".equals(type)) {
      return ScriptLibraryKinds.detect(dxl);
    }
    if ("agent".equals(type)) {
      return AgentKinds.detect(dxl);
    }
    if ("javasource".equals(type)) {
      return JavaSourceKinds.detect(dxl);
    }
    return null;
  }

  private static String detectOrDefault(String type, String dxl) {
    if ("scriptlibrary".equals(type)) {
      return ScriptLibraryKinds.detectOrDefault(dxl);
    }
    if ("agent".equals(type)) {
      return AgentKinds.detectOrDefault(dxl);
    }
    if ("javasource".equals(type)) {
      return JavaSourceKinds.detectOrDefault(dxl);
    }
    return null;
  }

  private static String defaultNameFor(String type, String kind)
      throws KeepExceptionWrongDataRequest {
    if ("scriptlibrary".equals(type)) {
      return switch (ScriptLibraryKinds.normalize(kind)) {
        case ScriptLibraryKinds.JAVASCRIPT -> "Default-ClientJs";
        case ScriptLibraryKinds.SSJS -> "Default-Ssjs";
        case ScriptLibraryKinds.JAVA -> "Default-Java";
        default -> "Default-LotusScript";
      };
    }
    if ("agent".equals(type)) {
      return AgentKinds.defaultName(kind);
    }
    if ("javasource".equals(type)) {
      return JavaSourceKinds.defaultName(kind);
    }
    if ("sharedactions".equals(type)) {
      return "Default-SharedActions";
    }
    return "Default";
  }

  private static Optional<JsonObject> fromNsf(
      KeepJnxSession session, String type, String resolvedKind, String templateName) {
    Optional<Database> dbOpt = tryOpenDefaultsDb(session);
    if (dbOpt.isEmpty()) {
      return Optional.empty();
    }
    try {
      JsonArray exported = DesignElementExport.exportAll(dbOpt.get());
      List<JsonObject> matches = new ArrayList<>();
      for (int i = 0; i < exported.size(); i++) {
        JsonObject el = exported.getJsonObject(i);
        String t = DesignBulkTypes.normalize(el.getString("type", ""));
        if (!type.equals(t) || !countsAsStarter(el)) {
          continue;
        }
        if (templateName == null && isXPagesProjectTemplate(type, el.getString("name"))) {
          continue;
        }
        if (resolvedKind != null) {
          String detected = detectKind(type, el.getString("dxl", ""));
          if (detected == null || !resolvedKind.equals(detected)) {
            continue;
          }
        }
        matches.add(el);
      }
      if (matches.isEmpty()) {
        return Optional.empty();
      }
      JsonObject picked =
          templateName != null ? pickByName(matches, templateName) : pickFirstByName(matches);
      if (picked == null) {
        return Optional.empty();
      }
      return Optional.of(copyWithSource(picked, "nsf", resolvedKind));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /** The stock database icon is not a design template. */
  static boolean countsAsStarter(JsonObject el) {
    if (el == null) {
      return false;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if ("image".equals(type) && DesignElementLookup.isDbIconName(el.getString("name"))) {
      return false;
    }
    if (("about".equals(type) || "using".equals(type))
        && DefaultsDatabaseHelp.isUsageText(el.getString("dxl"))) {
      return false;
    }
    return true;
  }

  /**
   * The first alphabetical XPages resource on a defaults NSF is {@code .classpath}. Empty create of
   * another file name must not copy those Eclipse bytes. {@code template=} can still pick a project
   * file.
   */
  static boolean isXPagesProjectTemplate(String type, String name) {
    if (!"xpagesresource".equals(DesignBulkTypes.normalize(type)) || name == null) {
      return false;
    }
    return XPagesProject.isSkeletonName(name);
  }

  /** First match by case-insensitive name (then natural order). Mutates {@code matches} order. */
  static JsonObject pickFirstByName(List<JsonObject> matches) {
    matches.sort(
        Comparator.comparing(
            el -> el.getString("name", ""),
            String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder())));
    return matches.get(0);
  }

  /**
   * Case-insensitive name match. Returns null when no element has that name. When several share the
   * same name ignoring case, prefers the same order as {@link #pickFirstByName}.
   */
  static JsonObject pickByName(List<JsonObject> matches, String templateName) {
    if (templateName == null || templateName.isBlank() || matches == null || matches.isEmpty()) {
      return null;
    }
    List<JsonObject> named = new ArrayList<>();
    for (JsonObject el : matches) {
      if (templateName.equalsIgnoreCase(el.getString("name", ""))) {
        named.add(el);
      }
    }
    if (named.isEmpty()) {
      return null;
    }
    return pickFirstByName(named);
  }

  private static JsonObject copyWithSource(JsonObject el, String source, String resolvedKind) {
    JsonObject out = new JsonObject();
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    out.put("type", type);
    String name = el.getString("name");
    if (name != null && !name.isBlank()) {
      out.put("name", name);
    }
    String dxl = el.getString("dxl", "");
    out.put("dxl", dxl);
    out.put("source", source);
    if (isKindedType(type)) {
      out.put(
          "kind",
          resolvedKind != null && !resolvedKind.isBlank()
              ? resolvedKind
              : detectOrDefault(type, dxl));
    }
    return out;
  }

  private static Optional<Database> tryOpenDefaultsDb(KeepJnxSession session) {
    String nsfPath = defaultNsfPath();
    try {
      DominoClient client = session.getClient();
      String server = "";
      String path = nsfPath;
      int bang = nsfPath.indexOf("!!");
      if (bang >= 0) {
        server = nsfPath.substring(0, bang);
        path = nsfPath.substring(bang + 2);
      }
      client.openDatabase(server, path);
      Database db = session.getDatabaseDomino(nsfPath);
      if (!DesignCatalog.has(db)) {
        return Optional.empty();
      }
      return Optional.of(db);
    } catch (Exception e) {
      return Optional.empty();
    }
  }
}
