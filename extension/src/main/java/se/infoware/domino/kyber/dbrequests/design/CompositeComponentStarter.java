package se.infoware.domino.kyber.dbrequests.design;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Empty composite-component create keeps {@code Default-CompositeComponent} inside the {@code
 * $FileData} XML unless that payload is rewritten with the design name.
 *
 * <p>Domino rejects a rewritten {@code $FileData} whose payload length changed (error 519). Keep
 * the starter header and pad or shrink whitespace so the rewritten XML stays the same length.
 */
final class CompositeComponentStarter {

  private static final Pattern FILE_DATA =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$FileData\\2[^>]*>\\s*<rawitemdata[^>]*>)(.*?)(</rawitemdata>)");

  private CompositeComponentStarter() {}

  static String withName(String dxl, String wanted) {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank()) {
      return dxl;
    }
    Matcher fileData = FILE_DATA.matcher(dxl);
    if (!fileData.find()) {
      return dxl;
    }
    try {
      byte[] raw = Base64.getMimeDecoder().decode(fileData.group(3).replaceAll("\\s+", ""));
      if (raw.length <= 42) {
        return dxl;
      }
      int oldSize = raw.length - 42;
      String xml = new String(raw, 42, oldSize, StandardCharsets.UTF_8);
      if (!xml.contains("Default-CompositeComponent")) {
        return dxl;
      }
      String title = wanted.replace('-', ' ');
      String rewritten =
          xml.replace("Default-CompositeComponent", xmlAttr(wanted))
              .replace("Default Composite Component", xmlAttr(title));
      rewritten = keepPayloadLength(rewritten, oldSize);
      if (rewritten == null) {
        return dxl;
      }
      byte[] body = rewritten.getBytes(StandardCharsets.UTF_8);
      byte[] next = new byte[42 + body.length];
      System.arraycopy(raw, 0, next, 0, 42);
      System.arraycopy(body, 0, next, 42, body.length);
      String b64 = Base64.getEncoder().encodeToString(next);
      return dxl.substring(0, fileData.start(3))
          + "\n"
          + b64
          + "\n"
          + dxl.substring(fileData.end(3));
    } catch (IllegalArgumentException e) {
      return dxl;
    }
  }

  static String keepPayloadLength(String xml, int oldSize) {
    if (xml == null) {
      return null;
    }
    String out = xml;
    int size = out.getBytes(StandardCharsets.UTF_8).length;
    if (size < oldSize) {
      int pad = oldSize - size;
      int close = out.lastIndexOf("</component>");
      if (close < 0) {
        return null;
      }
      out = out.substring(0, close) + " ".repeat(pad) + out.substring(close);
    } else if (size > oldSize) {
      int need = size - oldSize;
      out = shrinkWhitespace(out, need);
      if (out == null || out.getBytes(StandardCharsets.UTF_8).length != oldSize) {
        return null;
      }
    }
    return out.getBytes(StandardCharsets.UTF_8).length == oldSize ? out : null;
  }

  private static String shrinkWhitespace(String xml, int need) {
    StringBuilder out = new StringBuilder(xml);
    int removed = 0;
    for (int i = out.length() - 1; i >= 0 && removed < need; i--) {
      char c = out.charAt(i);
      if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
        // Keep the XML declaration and attribute spacing intact.
        if (i > 0 && out.charAt(i - 1) == '<') {
          continue;
        }
        out.deleteCharAt(i);
        removed++;
      }
    }
    return removed == need ? out.toString() : null;
  }

  private static String xmlAttr(String value) {
    return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
  }
}
