package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.DocumentClass;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.misc.NotesConstants;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Domino Web Service Providers ({@code $Flags} contains {@code {} }) and Consumers ({@code
 * $FlagsExt} contains {@code W}).
 *
 * <p>JNX has no {@code getWebServices()}; discovery scans {@link DocumentClass#ALLNONDATA}.
 * Consumers are special script libraries and are excluded from typed {@code /scriptlibraries}
 * listing/bulk so they appear under {@code /webserviceconsumers} instead.
 */
final class WebServices {

  /** NotesConstants.DESIGN_FLAG_WEBSERVICE */
  private static final char FLAG_PROVIDER = NotesConstants.DESIGN_FLAG_WEBSERVICE.charAt(0);

  /** NotesConstants.DESIGN_FLAGEXT_WEBSERVICELIB */
  private static final char FLAG_CONSUMER_EXT =
      NotesConstants.DESIGN_FLAGEXT_WEBSERVICELIB.charAt(0);

  private static final Pattern RAW_ITEM =
      Pattern.compile("(?is)<rawitemdata\\b[^>]*>(.*?)</rawitemdata>");

  enum Kind {
    PROVIDER,
    CONSUMER
  }

  private static final Pattern ASSIST_ACTION =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$AssistAction\\2[^>]*>\\s*<rawitemdata[^>]*>)(.*?)(</rawitemdata>)");
  private static final String CONSUMER_JAR_NAME = "%%webserviceresource%%.jar";
  private static final Pattern COMPILED_PROVIDER =
      Pattern.compile(
          "(?is)<item\\s+name=['\"]\\$(?:AgentHScript_O|AssistAction_Ex)['\"][^>]*>.*?</item>");
  private static final Pattern COMPILED_CONSUMER =
      Pattern.compile("(?is)<item\\s+name=['\"]\\$ScriptLib_O['\"][^>]*>.*?</item>");

  private WebServices() {}

  /**
   * Empty-create web service identity. Port type, LotusScript class, and WSDL service name follow
   * {@code ?name=}. The consumer starter does not keep {@code http://localhost}.
   */
  static String withName(String dxl, String wanted, Kind kind) {
    return withName(dxl, wanted, kind, null);
  }

  static String withName(String dxl, String wanted, Kind kind, Database db) {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank() || kind == null) {
      return dxl;
    }
    String typeName = DesignNames.javaTypeName(wanted);
    String serviceName = typeName + "Service";
    String out = dxl;
    if (kind == Kind.PROVIDER) {
      String previousType = firstNonBlank(itemTextDxl(out, "$WSPortClass"), "DefaultProvider");
      String previousService =
          firstNonBlank(itemTextDxl(out, "$WSEltName"), previousType + "Service");
      out = replaceItemText(out, "$WSPortType", typeName);
      out = replaceItemText(out, "$WSPortClass", typeName);
      out = replaceItemText(out, "$WSEltName", serviceName);
      out = rewriteAssistAction(out, previousType, typeName);
      out = COMPILED_PROVIDER.matcher(out).replaceAll("");
      return rewriteResourceJar(out, previousType, previousService, typeName, serviceName, "");
    }
    String previousType = firstNonBlank(itemTextDxl(out, "$WSPortClass"), "DefaultProvider");
    String previousService =
        firstNonBlank(itemTextDxl(out, "$WSEltName"), "DefaultProviderService");
    String endpoint = callableConsumerEndpoint(db, wanted, typeName);
    out =
        rewriteConsumerSource(out, previousType, previousService, typeName, serviceName, endpoint);
    out = COMPILED_CONSUMER.matcher(out).replaceAll("");
    return rewriteResourceJar(out, previousType, previousService, typeName, serviceName, endpoint);
  }

  /**
   * {@code $AssistAction} is a LotusScript CD record. Bytes 4 and 10 store payload lengths. A class
   * rename that changes the record length must update those fields, or import returns error 519.
   */
  private static void patchAssistHeader(byte[] raw) {
    if (raw == null || raw.length < 14) {
      return;
    }
    if ((raw[0] & 0xff) != 0x81 || (raw[1] & 0xff) != 0x02) {
      return;
    }
    putLittleEndian(raw, 4, raw.length - 2);
    putLittleEndian(raw, 10, raw.length - 14);
  }

  private static void putLittleEndian(byte[] raw, int offset, int value) {
    raw[offset] = (byte) (value & 0xff);
    raw[offset + 1] = (byte) ((value >> 8) & 0xff);
    raw[offset + 2] = (byte) ((value >> 16) & 0xff);
    raw[offset + 3] = (byte) ((value >> 24) & 0xff);
  }

  private static String replaceItemText(String dxl, String itemName, String wanted) {
    Pattern item =
        Pattern.compile(
            "(?is)(<item\\s+name=(['\"])"
                + Pattern.quote(itemName)
                + "\\2[^>]*>\\s*<text>)[^<]*(</text>)");
    Matcher matcher = item.matcher(dxl);
    if (!matcher.find()) {
      return dxl;
    }
    return matcher.replaceFirst(
        Matcher.quoteReplacement(matcher.group(1) + wanted + matcher.group(3)));
  }

  private static String rewriteAssistAction(String dxl, String previousType, String typeName) {
    Matcher action = ASSIST_ACTION.matcher(dxl);
    if (!action.find()) {
      return replaceNames(
          dxl, previousType, previousType + "Service", typeName, typeName + "Service");
    }
    try {
      byte[] raw = Base64.getDecoder().decode(action.group(3).replaceAll("\\s+", ""));
      String decoded = new String(raw, StandardCharsets.ISO_8859_1);
      String rewritten =
          replaceNames(
              decoded, previousType, previousType + "Service", typeName, typeName + "Service");
      byte[] next = rewritten.getBytes(StandardCharsets.ISO_8859_1);
      patchAssistHeader(next);
      String b64 = Base64.getEncoder().encodeToString(next);
      return dxl.substring(0, action.start(3)) + "\n" + b64 + "\n" + dxl.substring(action.end(3));
    } catch (IllegalArgumentException e) {
      return dxl;
    }
  }

  private static String rewriteConsumerSource(
      String dxl,
      String previousType,
      String previousService,
      String typeName,
      String serviceName,
      String endpoint) {
    return replaceNames(dxl, previousType, previousService, typeName, serviceName)
        .replace("http://localhost", endpoint == null ? "" : endpoint);
  }

  /**
   * LotusScript {@code Initialize} needs an absolute URL. A relative path is kept only when this
   * host name cannot be resolved.
   */
  static String callableConsumerEndpoint(Database db, String consumerName, String typeName) {
    String path = consumerEndpoint(db, consumerName, typeName);
    String host = httpHost(db);
    if (host == null || host.isBlank()) {
      return path;
    }
    return "https://" + host + path;
  }

  static String httpHost(Database db) {
    String server = serverHostName(db);
    return preferredHttpHost(
        canonicalHost(server),
        canonicalHost("127.0.0.1"),
        localCanonicalHost(),
        server,
        localHostName());
  }

  /**
   * Prefer a dotted DNS name. A Windows machine name such as {@code emb-mc16250} is not the HTTP
   * host that serves {@code ?OpenWebService}.
   */
  static String preferredHttpHost(String... candidates) {
    String fallback = null;
    if (candidates == null) {
      return null;
    }
    for (String candidate : candidates) {
      String host = usableHost(candidate);
      if (host == null) {
        continue;
      }
      if (host.indexOf('.') >= 0) {
        return host;
      }
      if (fallback == null) {
        fallback = host;
      }
    }
    return fallback;
  }

  private static String usableHost(String host) {
    if (host == null) {
      return null;
    }
    String trimmed = host.trim();
    if (trimmed.isEmpty()
        || "localhost".equalsIgnoreCase(trimmed)
        || "localhost.localdomain".equalsIgnoreCase(trimmed)) {
      return null;
    }
    return trimmed;
  }

  private static String canonicalHost(String name) {
    if (name == null || name.isBlank()) {
      return null;
    }
    try {
      return java.net.InetAddress.getByName(name.trim()).getCanonicalHostName();
    } catch (Exception ignored) {
      return null;
    }
  }

  private static String localCanonicalHost() {
    try {
      return java.net.InetAddress.getLocalHost().getCanonicalHostName();
    } catch (Exception ignored) {
      return null;
    }
  }

  private static String localHostName() {
    try {
      return java.net.InetAddress.getLocalHost().getHostName();
    } catch (Exception ignored) {
      return null;
    }
  }

  private static String serverHostName(Database db) {
    if (db == null) {
      return null;
    }
    try {
      String server = db.getServer();
      if (server == null || server.isBlank()) {
        return null;
      }
      int slash = server.indexOf('/');
      String host = slash < 0 ? server.trim() : server.substring(0, slash).trim();
      return host.isEmpty() ? null : host;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  /**
   * Empty create must leave a non-empty Initialize endpoint. Prefer a live provider on this NSF,
   * then a same-name provider path.
   */
  static String consumerEndpoint(Database db, String consumerName, String typeName) {
    String nsf = "";
    if (db != null) {
      try {
        String path = db.getRelativeFilePath();
        if (path != null && !path.isBlank()) {
          nsf = path.trim().replace('\\', '/');
        }
      } catch (RuntimeException ignored) {
        nsf = "";
      }
    }
    String provider = matchingProvider(db, consumerName, typeName);
    String file = provider == null || provider.isBlank() ? typeName : provider;
    if (nsf.isEmpty()) {
      return "/" + file + "?OpenWebService";
    }
    return "/" + nsf + "/" + file + "?OpenWebService";
  }

  private static String matchingProvider(Database db, String consumerName, String typeName) {
    if (db == null) {
      return typeName;
    }
    try {
      List<Entry> providers = list(db, Kind.PROVIDER);
      if (providers.isEmpty()) {
        return typeName;
      }
      for (Entry entry : providers) {
        if (entry.name().equalsIgnoreCase(consumerName)
            || entry.name().equalsIgnoreCase(typeName)) {
          return entry.name();
        }
      }
      return providers.get(0).name();
    } catch (RuntimeException ignored) {
      return typeName;
    }
  }

  private static String rewriteResourceJar(
      String dxl,
      String previousType,
      String previousService,
      String typeName,
      String serviceName,
      String endpoint) {
    int[] span = resourceJarFileData(dxl);
    if (span == null) {
      return dxl;
    }
    try {
      byte[] zip =
          Base64.getDecoder().decode(dxl.substring(span[0], span[1]).replaceAll("\\s+", ""));
      byte[] rewritten =
          rewriteZip(zip, previousType, previousService, typeName, serviceName, endpoint);
      String b64 = Base64.getEncoder().encodeToString(rewritten);
      String out = dxl.substring(0, span[0]) + "\n" + b64 + "\n" + dxl.substring(span[1]);
      return out.replaceFirst(
          "(name='%%webserviceresource%%\\.jar'\\s+size=')\\d+(')", "$1" + rewritten.length + "$2");
    } catch (Exception e) {
      return dxl;
    }
  }

  /** Start and end of the {@code %%webserviceresource%%.jar} {@code filedata} body. */
  private static int[] resourceJarFileData(String dxl) {
    if (dxl == null) {
      return null;
    }
    int name = indexOfIgnoreCase(dxl, CONSUMER_JAR_NAME);
    if (name < 0) {
      return null;
    }
    int filedata = indexOfIgnoreCase(dxl, "<filedata", name);
    if (filedata < 0) {
      return null;
    }
    int start = dxl.indexOf('>', filedata);
    if (start < 0) {
      return null;
    }
    start++;
    int end = indexOfIgnoreCase(dxl, "</filedata>", start);
    if (end < 0) {
      return null;
    }
    return new int[] {start, end};
  }

  private static int indexOfIgnoreCase(String text, String token) {
    return indexOfIgnoreCase(text, token, 0);
  }

  private static int indexOfIgnoreCase(String text, String token, int from) {
    return text.toLowerCase(Locale.ROOT).indexOf(token.toLowerCase(Locale.ROOT), from);
  }

  private static byte[] rewriteZip(
      byte[] zip,
      String previousType,
      String previousService,
      String typeName,
      String serviceName,
      String endpoint)
      throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
        ZipOutputStream out = new ZipOutputStream(bytes)) {
      ZipEntry entry;
      while ((entry = in.getNextEntry()) != null) {
        byte[] data = in.readAllBytes();
        String name =
            replaceNames(entry.getName(), previousType, previousService, typeName, serviceName);
        if (isTextEntry(entry.getName())) {
          String text = new String(data, StandardCharsets.UTF_8);
          text =
              replaceNames(text, previousType, previousService, typeName, serviceName)
                  .replace("http://localhost", endpoint == null ? "" : endpoint);
          data = text.getBytes(StandardCharsets.UTF_8);
        } else {
          data = rewriteUtfNames(data, previousType, previousService, typeName, serviceName);
        }
        ZipEntry next = new ZipEntry(name);
        out.putNextEntry(next);
        out.write(data);
        out.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static boolean isTextEntry(String name) {
    if (name == null) {
      return false;
    }
    String lower = name.toLowerCase(Locale.ROOT);
    return lower.endsWith(".wsdl")
        || lower.endsWith(".wsdd")
        || lower.endsWith(".properties")
        || lower.endsWith(".xml")
        || lower.endsWith(".digest")
        || lower.contains("wsdl");
  }

  /**
   * {@code lotus_domino_ws_APIS} stores the class name as a Java modified-UTF string. Replace the
   * payload and the two-byte length, or the published WSDL keeps {@code DefaultProvider}.
   */
  private static byte[] rewriteUtfNames(
      byte[] data,
      String previousType,
      String previousService,
      String typeName,
      String serviceName) {
    byte[] next = data;
    if (previousService != null && !previousService.isBlank()) {
      next = replaceUtf(next, previousService, serviceName);
    }
    next = replaceUtf(next, "DefaultProviderService", serviceName);
    if (previousType != null && !previousType.isBlank()) {
      next = replaceUtf(next, previousType, typeName);
    }
    return replaceUtf(next, "DefaultProvider", typeName);
  }

  private static String replaceNames(
      String text,
      String previousType,
      String previousService,
      String typeName,
      String serviceName) {
    if (text == null) {
      return "";
    }
    String out = text;
    if (previousService != null && !previousService.isBlank()) {
      out = out.replace(previousService, serviceName);
    }
    out = out.replace("DefaultProviderService", serviceName);
    if (previousType != null && !previousType.isBlank()) {
      out = out.replace(previousType, typeName);
    }
    return out.replace("DefaultProvider", typeName);
  }

  private static String itemTextDxl(String dxl, String itemName) {
    if (dxl == null || itemName == null || itemName.isBlank()) {
      return null;
    }
    Pattern item =
        Pattern.compile(
            "(?is)<item\\s+name=(['\"])"
                + Pattern.quote(itemName)
                + "\\1[^>]*>\\s*<text>([^<]*)</text>");
    Matcher matcher = item.matcher(dxl);
    if (!matcher.find()) {
      return null;
    }
    String text = matcher.group(2);
    return text == null || text.isBlank() ? null : text.trim();
  }

  private static String firstNonBlank(String value, String fallback) {
    return value == null || value.isBlank() ? fallback : value;
  }

  private static byte[] replaceUtf(byte[] data, String from, String to) {
    if (data == null || from == null || to == null) {
      return data;
    }
    byte[] src = from.getBytes(StandardCharsets.US_ASCII);
    byte[] dst = to.getBytes(StandardCharsets.US_ASCII);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    int i = 0;
    while (i < data.length) {
      if (i + 2 + src.length <= data.length
          && data[i] == 0
          && (data[i + 1] & 0xff) == src.length
          && startsWith(data, i + 2, src)) {
        out.write(0);
        out.write(dst.length);
        out.write(dst, 0, dst.length);
        i += 2 + src.length;
      } else {
        out.write(data[i]);
        i++;
      }
    }
    return out.toByteArray();
  }

  private static boolean startsWith(byte[] data, int offset, byte[] token) {
    for (int i = 0; i < token.length; i++) {
      if (data[offset + i] != token[i]) {
        return false;
      }
    }
    return true;
  }

  record Entry(Kind kind, String name, Document document) {}

  static List<Entry> list(Database db, Kind kind) {
    List<Entry> out = new ArrayList<>();
    for (Document doc : designDocuments(db)) {
      if (kind == Kind.PROVIDER && isProvider(doc)) {
        String title = titleOf(doc);
        if (title != null) {
          out.add(new Entry(Kind.PROVIDER, title, doc));
        }
      } else if (kind == Kind.CONSUMER && isConsumer(doc)) {
        String title = titleOf(doc);
        if (title != null) {
          out.add(new Entry(Kind.CONSUMER, title, doc));
        }
      }
    }
    out.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static Optional<Entry> find(Database db, Kind kind, String name) {
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }
    String wanted = name.trim().toLowerCase(Locale.ROOT);
    for (Entry e : list(db, kind)) {
      if (e.name().toLowerCase(Locale.ROOT).equals(wanted)) {
        return Optional.of(e);
      }
    }
    return Optional.empty();
  }

  static Entry require(Database db, Kind kind, String name) throws KeepExceptionNotFound {
    String label = kind == Kind.PROVIDER ? "WebServiceProvider" : "WebServiceConsumer";
    return find(db, kind, name)
        .orElseThrow(() -> new KeepExceptionNotFound(label + " not found: " + name));
  }

  static String exportDxl(Database db, Document doc) throws Exception {
    DxlExporter exporter = DxlExportOptions.create(db);
    return exporter.exportDocument(doc);
  }

  static Optional<DesignElement> asDesignElement(Database db, Document doc) {
    String unid = doc.getUNID();
    if (unid == null || unid.isBlank()) {
      return Optional.empty();
    }
    return db.getDesign().getDesignElementByUNID(unid);
  }

  static boolean isProvider(Document doc) {
    String flags = itemText(doc, "$Flags");
    return flags != null && flags.indexOf(FLAG_PROVIDER) >= 0;
  }

  static boolean isConsumer(Document doc) {
    // Prefer FlagsExt W; do not treat providers as consumers even if Ext has other letters
    if (isProvider(doc)) {
      return false;
    }
    String flagsExt = itemText(doc, "$FlagsExt");
    return flagsExt != null && flagsExt.indexOf(FLAG_CONSUMER_EXT) >= 0;
  }

  /** API type for a live web-service note, or {@code null} when the note is neither. */
  static String apiType(Document doc) {
    if (isProvider(doc)) {
      return "webservice";
    }
    if (isConsumer(doc)) {
      return "webserviceconsumer";
    }
    return null;
  }

  /**
   * LotusScript consumers keep source in {@code $ScriptLib}. Java consumers stay uncompiled, same
   * rule as Java script libraries.
   */
  static boolean isLotusScript(Document doc, Kind kind) {
    if (doc == null || kind == null) {
      return false;
    }
    if (isJavaWebService(doc)) {
      return false;
    }
    if (kind == Kind.CONSUMER) {
      return isLotusScriptSource(itemText(doc, "$ScriptLib"));
    }
    return itemLooksLikeLotusScript(doc, "$AssistAction")
        || itemLooksLikeLotusScript(doc, "$ScriptLib");
  }

  /**
   * Live-note check, then DXL export. Provider {@code $AssistAction} is often a composite the item
   * getter does not render as LotusScript text.
   */
  static boolean isLotusScript(Database db, Document doc, Kind kind) {
    if (isLotusScript(doc, kind)) {
      return true;
    }
    if (db == null || doc == null) {
      return false;
    }
    try {
      return isLotusScriptDxl(exportDxl(db, doc), kind);
    } catch (Exception ignored) {
      return false;
    }
  }

  /** DXL form of {@link #isLotusScript(Document, Kind)} for unit tests and import decisions. */
  static boolean isLotusScriptDxl(String dxl, Kind kind) {
    if (dxl == null || dxl.isBlank() || kind == null) {
      return false;
    }
    if (isJavaSource(dxl)) {
      return false;
    }
    if (kind == Kind.CONSUMER) {
      return isLotusScriptSource(dxl);
    }
    return containsLotusScriptMarker(dxl);
  }

  static boolean isLotusScriptSource(String source) {
    if (source == null || source.isBlank() || isJavaSource(source)) {
      return false;
    }
    String lower = source.toLowerCase(Locale.ROOT);
    return lower.contains("lotusscript")
        || lower.contains("option public")
        || lower.contains("option declare")
        || lower.contains("<lotusscript");
  }

  private static boolean isJavaSource(String source) {
    if (source == null || source.isBlank()) {
      return false;
    }
    String lower = source.toLowerCase(Locale.ROOT);
    return lower.contains("<javaproject")
        || lower.contains("%%source%%.jar")
        || lower.contains("%%object%%.jar")
        || lower.contains("public class ")
        || lower.contains("import lotus.domino");
  }

  /** Java web services store source and object jars; LotusScript notes do not. */
  private static boolean isJavaWebService(Document doc) {
    if (doc == null) {
      return false;
    }
    try {
      return doc.hasItem("%%source%%.jar") || doc.hasItem("%%object%%.jar");
    } catch (Exception ignored) {
      return false;
    }
  }

  private static boolean containsLotusScriptMarker(String dxl) {
    if (isLotusScriptSource(dxl)) {
      return true;
    }
    Matcher m = RAW_ITEM.matcher(dxl);
    while (m.find()) {
      String b64 = m.group(1).replaceAll("\\s+", "");
      if (b64.isEmpty()) {
        continue;
      }
      try {
        String decoded = new String(Base64.getDecoder().decode(b64), StandardCharsets.ISO_8859_1);
        if (decoded.toLowerCase(Locale.ROOT).contains("lotusscript")) {
          return true;
        }
      } catch (IllegalArgumentException ignored) {
        // not valid base64
      }
    }
    return false;
  }

  private static boolean itemLooksLikeLotusScript(Document doc, String itemName) {
    try {
      List<?> values = doc.getItemValue(itemName);
      if (values == null || values.isEmpty() || values.get(0) == null) {
        return false;
      }
      Object first = values.get(0);
      String text;
      if (first instanceof byte[] bytes) {
        text = new String(bytes, StandardCharsets.ISO_8859_1);
      } else {
        text = first.toString();
      }
      return containsLotusScriptMarker(text) || isLotusScriptSource(text);
    } catch (Exception ignored) {
      return false;
    }
  }

  private static List<Document> designDocuments(Database db) {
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
        } catch (Exception ignored) {
          // skip unsupported notes
        }
      }
    } catch (Exception ignored) {
      // unavailable
    }
    return docs;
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
