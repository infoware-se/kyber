package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * XPage and custom-control file names plus compiled class items.
 *
 * <p>HTTP maps {@code Page.xsp} to {@code xsp.Page}. A named create that only rewrites {@code
 * $TITLE} leaves the starter {@code $FileNames} and {@code Newxpage} classes in place. A
 * source-only PUT drops {@code $ClassData} unless the live classes are copied back when the page
 * source did not change. A source change drops those stale classes so {@link XPagesCompile} can
 * rebuild them from {@code $FileData}.
 */
final class XPagesCompiled {

  private static final Pattern ITEM =
      Pattern.compile("(?is)<item\\s+name=(['\"])(\\$[^'\"]+)\\1[^>]*>.*?</item>");
  private static final Pattern FILE_NAMES =
      Pattern.compile("(?is)(<item\\s+name=(['\"])\\$FileNames\\2[^>]*>\\s*<text>)[^<]*(</text>)");
  private static final Pattern CLASS_SIZE =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$ClassSize(\\d+)\\2[^>]*>\\s*<number>)[^<]*(</number>)");
  private static final int CD_HEADER = 42;

  private XPagesCompiled() {}

  static boolean isXspType(String type) {
    return "xpage".equals(type) || "customcontrol".equals(type);
  }

  static String fileName(String dxl) {
    return itemText(dxl, "$FileNames");
  }

  static boolean hasClassData(String dxl) {
    return dxl != null && dxl.contains("$ClassData0");
  }

  /**
   * Set {@code $FileNames} and, when the compiled classes still match the previous file name,
   * rename those class bytes so HTTP can load {@code xsp.NewName}.
   */
  static String withFileName(String dxl, String wanted) throws KeepExceptionWrongDataRequest {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank()) {
      return dxl;
    }
    String next = xspFileName(wanted);
    String previous = fileName(dxl);
    String out = replaceFileNames(dxl, next);
    out = rewriteConfigData(out, previous, next);
    String oldSimple = javaSimpleName(previous);
    String newSimple = javaSimpleName(next);
    if (newSimple.isEmpty()) {
      return out;
    }
    if (classesMatch(out, newSimple)) {
      return out;
    }
    String from = classesMatch(out, oldSimple) ? oldSimple : compiledSimpleName(out);
    if (from.isEmpty() || from.equals(newSimple)) {
      return out;
    }
    return renameClasses(out, from, newSimple);
  }

  /**
   * Before REPLACE, keep live source and classes when the incoming DXL omitted them and the page
   * source did not change. Drop stale classes when the incoming source changed and the class bytes
   * are still the live ones.
   */
  static String prepareWrite(String incoming, String live) throws KeepExceptionWrongDataRequest {
    if (incoming == null || incoming.isBlank() || live == null || live.isBlank()) {
      return incoming;
    }
    String out = incoming;
    if (!hasItem(out, "$FileData") && hasItem(live, "$FileData")) {
      out = copyItems(out, live, "$FileData", "$FileSize");
    }
    if (!hasItem(out, "$FileNames") && hasItem(live, "$FileNames")) {
      out = copyItems(out, live, "$FileNames");
    }
    boolean sourceChanged = sourceChanged(out, live);
    if (hasClassData(out)) {
      if (sourceChanged && classBytesEqual(out, live)) {
        return dropClasses(out);
      }
      return alignClassIdentity(out);
    }
    if (sourceChanged || !hasClassData(live)) {
      return alignClassIdentity(out);
    }
    out = copyClassItems(out, live);
    return alignClassIdentity(out);
  }

  /**
   * When {@code $FileNames} and the compiled class identity disagree, rename the class bytes. Drop
   * them when the rename cannot land so {@link XPagesCompile} rebuilds from source.
   */
  static String alignClassIdentity(String dxl) throws KeepExceptionWrongDataRequest {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String wanted = fileName(dxl);
    if (wanted == null || wanted.isBlank()) {
      return dxl;
    }
    String out = withFileName(dxl, wanted);
    String simple = javaSimpleName(wanted);
    if (!simple.isEmpty() && hasClassData(out) && !classesMatch(out, simple)) {
      return dropClasses(out);
    }
    return out;
  }

  static String dropClasses(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    Matcher matcher = ITEM.matcher(dxl);
    StringBuffer buf = new StringBuffer();
    while (matcher.find()) {
      String name = matcher.group(2);
      if (isClassItem(name)) {
        matcher.appendReplacement(buf, "");
      } else {
        matcher.appendReplacement(buf, Matcher.quoteReplacement(matcher.group()));
      }
    }
    matcher.appendTail(buf);
    return buf.toString();
  }

  static String xspFileName(String wanted) {
    if (wanted == null || wanted.isBlank()) {
      return "";
    }
    String next = wanted.trim().replace('\\', '/');
    return next.toLowerCase(Locale.ROOT).endsWith(".xsp") ? next : next + ".xsp";
  }

  /** {@code newxpage.xsp} compiles to {@code Newxpage}; {@code Home.xsp} stays {@code Home}. */
  static String javaSimpleName(String fileName) {
    if (fileName == null || fileName.isBlank()) {
      return "";
    }
    String base = fileName.trim().replace('\\', '/');
    int slash = base.lastIndexOf('/');
    if (slash >= 0) {
      base = base.substring(slash + 1);
    }
    if (base.toLowerCase(Locale.ROOT).endsWith(".xsp")) {
      base = base.substring(0, base.length() - 4);
    }
    if (base.isEmpty()) {
      return "";
    }
    return Character.toUpperCase(base.charAt(0)) + base.substring(1);
  }

  private static boolean sourceChanged(String incoming, String live) {
    String next = rawItem(incoming, "$FileData");
    if (next == null || next.isBlank()) {
      return false;
    }
    String previous = rawItem(live, "$FileData");
    return previous == null || !compact(next).equals(compact(previous));
  }

  private static boolean classBytesEqual(String left, String right) {
    String a = rawItem(left, "$ClassData0");
    String b = rawItem(right, "$ClassData0");
    return a != null && b != null && compact(a).equals(compact(b));
  }

  private static String compiledSimpleName(String dxl) {
    Matcher index =
        Pattern.compile("WEB-INF/classes/xsp/([A-Za-z_][A-Za-z0-9_]*)(?:\\$|\\.class)")
            .matcher(dxl == null ? "" : dxl);
    return index.find() ? index.group(1) : "";
  }

  private static boolean classesMatch(String dxl, String simple) {
    if (dxl.contains("xsp/" + simple) || dxl.contains("xsp/" + simple + "$")) {
      return true;
    }
    String index = itemBody(dxl, "$ClassIndexItem");
    return index != null && index.contains("/" + simple);
  }

  private static String renameClasses(String dxl, String oldSimple, String newSimple)
      throws KeepExceptionWrongDataRequest {
    String out = dxl;
    Matcher items = ITEM.matcher(dxl);
    List<int[]> ranges = new ArrayList<>();
    List<String> replacements = new ArrayList<>();
    while (items.find()) {
      String name = items.group(2);
      if (name == null || !name.startsWith("$ClassData")) {
        continue;
      }
      String rewritten = rewriteClassItem(items.group(), oldSimple, newSimple);
      ranges.add(new int[] {items.start(), items.end()});
      replacements.add(rewritten);
    }
    for (int i = ranges.size() - 1; i >= 0; i--) {
      int[] range = ranges.get(i);
      out = out.substring(0, range[0]) + replacements.get(i) + out.substring(range[1]);
    }
    out =
        replaceAllLiteral(
            out,
            "xsp/" + oldSimple + "$" + oldSimple + "Page",
            "xsp/" + newSimple + "$" + newSimple + "Page");
    out = replaceAllLiteral(out, "xsp/" + oldSimple, "xsp/" + newSimple);
    Matcher sizes = CLASS_SIZE.matcher(out);
    StringBuffer buf = new StringBuffer();
    while (sizes.find()) {
      String dataName = "$ClassData" + sizes.group(3);
      int classLen = classFileLength(out, dataName);
      String replacement =
          classLen < 0 ? sizes.group() : sizes.group(1) + classLen + sizes.group(4);
      sizes.appendReplacement(buf, Matcher.quoteReplacement(replacement));
    }
    sizes.appendTail(buf);
    return buf.toString();
  }

  private static String rewriteClassItem(String item, String oldSimple, String newSimple)
      throws KeepExceptionWrongDataRequest {
    Matcher raw =
        Pattern.compile("(?is)(<rawitemdata\\b[^>]*>)(.*?)(</rawitemdata>)").matcher(item);
    if (!raw.find()) {
      return item;
    }
    byte[] decoded;
    try {
      decoded = Base64.getMimeDecoder().decode(raw.group(2).replaceAll("\\s", ""));
    } catch (IllegalArgumentException ex) {
      throw new KeepExceptionWrongDataRequest("XPage class data is not valid Base64");
    }
    int cafe = indexOfCafe(decoded);
    if (cafe < 0) {
      throw new KeepExceptionWrongDataRequest("XPage class data has no Java class header");
    }
    byte[] classFile = new byte[decoded.length - cafe];
    System.arraycopy(decoded, cafe, classFile, 0, classFile.length);
    byte[] renamed = rewriteClassFile(classFile, oldSimple, newSimple);
    byte[] next = new byte[cafe + renamed.length];
    System.arraycopy(decoded, 0, next, 0, cafe);
    System.arraycopy(renamed, 0, next, cafe, renamed.length);
    patchCdHeader(next, cafe, renamed.length);
    String encoded =
        Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(next);
    return item.substring(0, raw.start(2)) + "\n" + encoded + "\n" + item.substring(raw.end(2));
  }

  private static byte[] rewriteClassFile(byte[] classFile, String oldSimple, String newSimple)
      throws KeepExceptionWrongDataRequest {
    if (classFile.length < 10) {
      throw new KeepExceptionWrongDataRequest("XPage class file is truncated");
    }
    int count = u2(classFile, 8);
    int p = 10;
    List<byte[]> pool = new ArrayList<>();
    pool.add(null);
    for (int i = 1; i < count; i++) {
      if (p >= classFile.length) {
        throw new KeepExceptionWrongDataRequest("XPage class constant pool is truncated");
      }
      int tag = classFile[p] & 0xFF;
      int start = p;
      p++;
      switch (tag) {
        case 1 -> {
          int len = u2(classFile, p);
          p += 2;
          String utf = new String(classFile, p, len, StandardCharsets.ISO_8859_1);
          p += len;
          byte[] renamed =
              rewriteUtf8(utf, oldSimple, newSimple).getBytes(StandardCharsets.ISO_8859_1);
          byte[] entry = new byte[3 + renamed.length];
          entry[0] = 1;
          entry[1] = (byte) ((renamed.length >> 8) & 0xFF);
          entry[2] = (byte) (renamed.length & 0xFF);
          System.arraycopy(renamed, 0, entry, 3, renamed.length);
          pool.add(entry);
        }
        case 7, 8, 16, 19, 20 -> {
          pool.add(slice(classFile, start, 3));
          p += 2;
        }
        case 3, 4, 9, 10, 11, 12, 17, 18 -> {
          pool.add(slice(classFile, start, 5));
          p += 4;
        }
        case 5, 6 -> {
          pool.add(slice(classFile, start, 9));
          p += 8;
          i++;
          pool.add(null);
        }
        case 15 -> {
          pool.add(slice(classFile, start, 4));
          p += 3;
        }
        default -> throw new KeepExceptionWrongDataRequest("XPage class constant pool tag " + tag);
      }
    }
    int poolBytes = 0;
    for (int i = 1; i < pool.size(); i++) {
      if (pool.get(i) != null) {
        poolBytes += pool.get(i).length;
      }
    }
    byte[] out = new byte[10 + poolBytes + (classFile.length - p)];
    System.arraycopy(classFile, 0, out, 0, 10);
    int w = 10;
    for (int i = 1; i < pool.size(); i++) {
      byte[] entry = pool.get(i);
      if (entry == null) {
        continue;
      }
      System.arraycopy(entry, 0, out, w, entry.length);
      w += entry.length;
    }
    System.arraycopy(classFile, p, out, w, classFile.length - p);
    return out;
  }

  private static String rewriteUtf8(String utf, String oldSimple, String newSimple) {
    String out = utf;
    out =
        out.replace(
            "xsp/" + oldSimple + "$" + oldSimple + "Page",
            "xsp/" + newSimple + "$" + newSimple + "Page");
    out = out.replace(oldSimple + "$" + oldSimple + "Page", newSimple + "$" + newSimple + "Page");
    out = out.replace("xsp/" + oldSimple, "xsp/" + newSimple);
    out = out.replace(oldSimple + ".java", newSimple + ".java");
    if (out.equals(oldSimple + "Page")) {
      return newSimple + "Page";
    }
    if (out.equals(oldSimple)) {
      return newSimple;
    }
    return out;
  }

  private static void patchCdHeader(byte[] data, int cafe, int classLen)
      throws KeepExceptionWrongDataRequest {
    if (cafe < CD_HEADER || classLen > 0xFFFF) {
      throw new KeepExceptionWrongDataRequest("XPage class header cannot store the renamed class");
    }
    writeU32(data, 8, classLen);
    writeU32(data, 26, classLen + 18);
    writeU16(data, 30, classLen);
    writeU16(data, 32, classLen);
  }

  private static int classFileLength(String dxl, String dataItem) {
    String raw = rawItem(dxl, dataItem);
    if (raw == null) {
      return -1;
    }
    try {
      byte[] decoded = Base64.getMimeDecoder().decode(raw.replaceAll("\\s", ""));
      int cafe = indexOfCafe(decoded);
      return cafe < 0 ? -1 : decoded.length - cafe;
    } catch (IllegalArgumentException ex) {
      return -1;
    }
  }

  private static String copyClassItems(String incoming, String live) {
    String out = dropClasses(incoming);
    Matcher matcher = ITEM.matcher(live);
    StringBuilder copied = new StringBuilder();
    while (matcher.find()) {
      if (isClassItem(matcher.group(2))) {
        copied.append(matcher.group()).append('\n');
      }
    }
    return insertBeforeRootClose(out, copied.toString());
  }

  private static String copyItems(String incoming, String live, String... names) {
    String out = incoming;
    for (String name : names) {
      String item = itemXml(live, name);
      if (item == null) {
        continue;
      }
      if (hasItem(out, name)) {
        out = replaceItem(out, name, item);
      } else {
        out = insertBeforeRootClose(out, item);
      }
    }
    return out;
  }

  private static boolean isClassItem(String name) {
    return "$ClassIndexItem".equals(name)
        || (name != null && (name.startsWith("$ClassData") || name.startsWith("$ClassSize")));
  }

  /**
   * Custom-control {@code $ConfigData} still names the starter control after {@code $FileNames}
   * changes. Rewrite the faces-config payload and keep the 42-byte CD header sizes in step.
   */
  private static String rewriteConfigData(String dxl, String previous, String next)
      throws KeepExceptionWrongDataRequest {
    String raw = rawItem(dxl, "$ConfigData");
    if (raw == null || raw.isBlank() || next == null || next.isBlank()) {
      return dxl;
    }
    byte[] decoded;
    try {
      decoded = Base64.getMimeDecoder().decode(raw.replaceAll("\\s", ""));
    } catch (IllegalArgumentException ex) {
      throw new KeepExceptionWrongDataRequest("Custom control $ConfigData is not valid Base64");
    }
    if (decoded.length <= CD_HEADER) {
      return dxl;
    }
    String xml = new String(decoded, CD_HEADER, decoded.length - CD_HEADER, StandardCharsets.UTF_8);
    String oldFile = previous == null || previous.isBlank() ? "newcustomcontrol.xsp" : previous;
    String oldSimple = fileLeaf(oldFile);
    String newSimple = fileLeaf(next);
    if (oldSimple.isEmpty() || newSimple.isEmpty()) {
      return dxl;
    }
    String rewritten =
        xml.replace("/" + oldFile, "/" + next).replace(oldFile, next).replace(oldSimple, newSimple);
    if (rewritten.equals(xml)) {
      return dxl;
    }
    byte[] payload = rewritten.getBytes(StandardCharsets.UTF_8);
    if (payload.length > 0xFFFF) {
      throw new KeepExceptionWrongDataRequest("Custom control $ConfigData is too large");
    }
    byte[] outBytes = new byte[CD_HEADER + payload.length];
    System.arraycopy(decoded, 0, outBytes, 0, CD_HEADER);
    System.arraycopy(payload, 0, outBytes, CD_HEADER, payload.length);
    writeU32(outBytes, 8, payload.length);
    writeU32(outBytes, 26, payload.length + 18);
    writeU16(outBytes, 30, payload.length);
    writeU16(outBytes, 32, payload.length);
    String encoded =
        Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
            .encodeToString(outBytes);
    String item = itemXml(dxl, "$ConfigData");
    if (item == null) {
      return dxl;
    }
    Matcher rawMatch =
        Pattern.compile("(?is)(<rawitemdata\\b[^>]*>)(.*?)(</rawitemdata>)").matcher(item);
    if (!rawMatch.find()) {
      return dxl;
    }
    String nextItem =
        item.substring(0, rawMatch.start(2))
            + "\n"
            + encoded
            + "\n"
            + item.substring(rawMatch.end(2));
    String out = replaceItem(dxl, "$ConfigData", nextItem);
    Matcher size =
        Pattern.compile(
                "(?is)(<item\\s+name=(['\"])\\$ConfigSize\\2[^>]*>\\s*<number>)[^<]*(</number>)")
            .matcher(out);
    if (size.find()) {
      out =
          size.replaceFirst(
              Matcher.quoteReplacement(size.group(1) + payload.length + size.group(3)));
    }
    return out;
  }

  private static String fileLeaf(String fileName) {
    if (fileName == null || fileName.isBlank()) {
      return "";
    }
    String base = fileName.trim().replace('\\', '/');
    int slash = base.lastIndexOf('/');
    if (slash >= 0) {
      base = base.substring(slash + 1);
    }
    if (base.toLowerCase(Locale.ROOT).endsWith(".xsp")) {
      base = base.substring(0, base.length() - 4);
    }
    return base;
  }

  private static String replaceFileNames(String dxl, String wanted) {
    Matcher matcher = FILE_NAMES.matcher(dxl);
    if (!matcher.find()) {
      return dxl;
    }
    String safe = wanted.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    return matcher.replaceFirst(
        Matcher.quoteReplacement(matcher.group(1) + safe + matcher.group(3)));
  }

  private static String insertBeforeRootClose(String dxl, String extra) {
    if (extra == null || extra.isBlank()) {
      return dxl;
    }
    Matcher close = Pattern.compile("(?s)</([A-Za-z][\\w:.-]*)>\\s*$").matcher(dxl);
    if (!close.find()) {
      return dxl;
    }
    return dxl.substring(0, close.start()) + extra + dxl.substring(close.start());
  }

  private static boolean hasItem(String dxl, String name) {
    return itemXml(dxl, name) != null;
  }

  private static String itemXml(String dxl, String name) {
    if (dxl == null) {
      return null;
    }
    Matcher matcher = ITEM.matcher(dxl);
    while (matcher.find()) {
      if (name.equals(matcher.group(2))) {
        return matcher.group();
      }
    }
    return null;
  }

  private static String replaceItem(String dxl, String name, String item) {
    Matcher matcher = ITEM.matcher(dxl);
    StringBuffer buf = new StringBuffer();
    boolean replaced = false;
    while (matcher.find()) {
      if (!replaced && name.equals(matcher.group(2))) {
        matcher.appendReplacement(buf, Matcher.quoteReplacement(item));
        replaced = true;
      } else {
        matcher.appendReplacement(buf, Matcher.quoteReplacement(matcher.group()));
      }
    }
    matcher.appendTail(buf);
    return buf.toString();
  }

  private static String itemText(String dxl, String name) {
    String item = itemXml(dxl, name);
    if (item == null) {
      return null;
    }
    Matcher text = Pattern.compile("(?is)<text>(.*?)</text>").matcher(item);
    return text.find() ? text.group(1).trim() : null;
  }

  private static String itemBody(String dxl, String name) {
    return itemXml(dxl, name);
  }

  private static String rawItem(String dxl, String name) {
    String item = itemXml(dxl, name);
    if (item == null) {
      return null;
    }
    Matcher raw = Pattern.compile("(?is)<rawitemdata\\b[^>]*>(.*?)</rawitemdata>").matcher(item);
    return raw.find() ? raw.group(1) : null;
  }

  private static String compact(String value) {
    return value == null ? "" : value.replaceAll("\\s", "");
  }

  private static String replaceAllLiteral(String text, String from, String to) {
    return text.replace(from, to);
  }

  private static int indexOfCafe(byte[] bytes) {
    for (int i = 0; i + 3 < bytes.length; i++) {
      if (bytes[i] == (byte) 0xCA
          && bytes[i + 1] == (byte) 0xFE
          && bytes[i + 2] == (byte) 0xBA
          && bytes[i + 3] == (byte) 0xBE) {
        return i;
      }
    }
    return -1;
  }

  private static int u2(byte[] bytes, int offset) {
    return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
  }

  private static void writeU16(byte[] bytes, int offset, int value) {
    bytes[offset] = (byte) (value & 0xFF);
    bytes[offset + 1] = (byte) ((value >> 8) & 0xFF);
  }

  private static void writeU32(byte[] bytes, int offset, int value) {
    bytes[offset] = (byte) (value & 0xFF);
    bytes[offset + 1] = (byte) ((value >> 8) & 0xFF);
    bytes[offset + 2] = (byte) ((value >> 16) & 0xFF);
    bytes[offset + 3] = (byte) ((value >> 24) & 0xFF);
  }

  private static byte[] slice(byte[] bytes, int start, int length) {
    byte[] out = new byte[length];
    System.arraycopy(bytes, start, out, 0, length);
    return out;
  }
}
