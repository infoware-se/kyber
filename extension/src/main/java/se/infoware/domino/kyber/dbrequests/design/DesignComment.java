package se.infoware.domino.kyber.dbrequests.design;

import java.io.InputStream;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Designer comment on a design note.
 *
 * <p>The design comment lives in the DXL. A {@code comment} attribute is kept as imported. A {@code
 * $Comment} item is stored when the DXL has no comment attribute. Views, folders, and framesets
 * ignore that item on DXL import, so the write stamps it after the import. When the DXL has
 * neither, the comment that was on the note before the import is put back.
 *
 * <p>{@link #apply(String, String)} is the historical {@code Kyber x.y.z Infoware} prefix. Writes
 * do not call it.
 */
final class DesignComment {

  private static final Pattern KYBER_PREFIX =
      Pattern.compile("^Kyber \\d+\\.\\d+\\.\\d+ Infoware(?: - (.*))?$");
  private static final Pattern COMMENT_ATTRIBUTE =
      Pattern.compile("(?i)\\bcomment=(['\"])(.*?)\\1");
  private static final Pattern COMMENT_ITEM =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$Comment\\1[^>]*>\\s*(?:<text\\s*/>|<text>(.*?)</text>)");

  private DesignComment() {}

  static String apply(String existing, String version) {
    String original = withoutKyberPrefix(existing);
    String prefix = "Kyber " + version + " Infoware";
    if (original.isEmpty()) {
      return prefix;
    }
    return prefix + " - " + original;
  }

  static String withoutKyberPrefix(String comment) {
    if (comment == null) {
      return "";
    }
    String trimmed = comment.trim();
    while (true) {
      Matcher matcher = KYBER_PREFIX.matcher(trimmed);
      if (!matcher.matches()) {
        return trimmed;
      }
      String rest = matcher.group(1);
      if (rest == null || rest.isBlank()) {
        return "";
      }
      trimmed = rest.trim();
    }
  }

  static String version() {
    try (InputStream in = DesignComment.class.getResourceAsStream("/kyber.properties")) {
      if (in == null) {
        return "0.0.0";
      }
      Properties properties = new Properties();
      properties.load(in);
      String version = properties.getProperty("kyber.version", "").trim();
      if (version.isEmpty() || version.contains("${")) {
        return "0.0.0";
      }
      return version;
    } catch (Exception e) {
      return "0.0.0";
    }
  }

  /** Comment attribute on the imported DXL, or null when the payload does not set one. */
  static String commentAttribute(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return null;
    }
    Matcher matcher = COMMENT_ATTRIBUTE.matcher(dxl);
    if (!matcher.find()) {
      return null;
    }
    return matcher.group(2);
  }

  /**
   * {@code $Comment} item text, or null when the DXL has no such item. An empty item returns an
   * empty string.
   */
  static String commentItem(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return null;
    }
    Matcher matcher = COMMENT_ITEM.matcher(dxl);
    String chosen = null;
    boolean found = false;
    while (matcher.find()) {
      found = true;
      String raw = matcher.group(2);
      String text = raw == null ? "" : unescape(raw);
      if (chosen == null || !text.isEmpty()) {
        chosen = text;
      }
    }
    return found ? chosen : null;
  }

  /** Comment attribute, otherwise the {@code $Comment} item, otherwise null. */
  static String importedComment(String dxl) {
    String attribute = commentAttribute(dxl);
    return attribute != null ? attribute : commentItem(dxl);
  }

  private static String unescape(String text) {
    return text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  /**
   * The comment just imported wins. {@code getComment()} can still return the previous Kyber prefix
   * after a database-script import, and stamping that would drop the text in the DXL.
   */
  static String sourceComment(String dxl, String loadedComment) {
    String imported = commentAttribute(dxl);
    return imported != null ? imported : loadedComment;
  }
}
