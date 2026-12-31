package se.infoware.domino.kyber.dbrequests.design;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Empty-create image starter. The JAR payload is a PNG. {@code imagename}, MIME type, and bytes
 * follow the requested file name so Designer and HTTP agree.
 */
final class ImageStarter {

  private static final Pattern IMAGE_NAME = Pattern.compile("(?i)\\bimagename=(['\"])(.*?)\\1");
  private static final Pattern PNG_BODY = Pattern.compile("(?is)<png\\b[^>]*>.*?</png>");
  private static final Pattern FILE_SIZE =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$FileSize\\2[^>]*>\\s*<number>)\\d+(</number>)");
  private static final Pattern MIME =
      Pattern.compile("(?is)(<item\\s+name=(['\"])\\$MimeType\\2[^>]*>\\s*<text>)[^<]*(</text>)");

  /** 1x1 GIF89a. */
  private static final String GIF_B64 = "R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==";

  /** 1x1 JPEG from System.Drawing. */
  private static final String JPEG_B64 =
      "/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAMCAgMCAgMDAwMEAwMEBQgFBQQEBQoHBwYIDAoMDAsKCwsNDhIQDQ4RDgsLEBYQERMUFRUVDA8XGBYUGBIUFRT/2wBDAQMEBAUEBQkFBQkUDQsNFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBT/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD9U6KKKAP/2Q==";

  private ImageStarter() {}

  static String withName(String dxl, String wanted) {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank()) {
      return dxl;
    }
    String name = wanted.trim();
    String out = replaceImageName(dxl, name);
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".gif")) {
      return replacePayload(out, "gif", GIF_B64, 34, "image/gif");
    }
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
      return replacePayload(out, "jpeg", JPEG_B64, 631, "image/jpeg");
    }
    return out;
  }

  private static String replaceImageName(String dxl, String wanted) {
    Matcher root = Pattern.compile("(?s)<imageresource\\b([^>]*)>").matcher(dxl);
    if (!root.find()) {
      return dxl;
    }
    String attrs = root.group(1);
    Matcher imageName = IMAGE_NAME.matcher(attrs);
    String updated;
    if (imageName.find()) {
      String quote = imageName.group(1);
      updated =
          attrs.substring(0, imageName.start())
              + "imagename="
              + quote
              + xmlAttr(wanted, quote)
              + quote
              + attrs.substring(imageName.end());
    } else {
      updated = attrs + " imagename='" + xmlAttr(wanted, "'") + "'";
    }
    return dxl.substring(0, root.start())
        + "<imageresource"
        + updated
        + ">"
        + dxl.substring(root.end());
  }

  private static String replacePayload(
      String dxl, String tag, String base64, int size, String mime) {
    Matcher png = PNG_BODY.matcher(dxl);
    if (!png.find()) {
      return dxl;
    }
    String body = "<" + tag + ">\n" + base64 + "\n</" + tag + ">";
    String out = dxl.substring(0, png.start()) + body + dxl.substring(png.end());
    Matcher sizeItem = FILE_SIZE.matcher(out);
    if (sizeItem.find()) {
      out =
          sizeItem.replaceFirst(
              Matcher.quoteReplacement(sizeItem.group(1) + size + sizeItem.group(3)));
    }
    Matcher mimeItem = MIME.matcher(out);
    if (mimeItem.find()) {
      out =
          mimeItem.replaceFirst(
              Matcher.quoteReplacement(mimeItem.group(1) + mime + mimeItem.group(3)));
    }
    return out;
  }

  private static String xmlAttr(String value, String quote) {
    String escaped = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    if ("'".equals(quote)) {
      return escaped.replace("'", "&apos;");
    }
    return escaped.replace("\"", "&quot;");
  }
}
