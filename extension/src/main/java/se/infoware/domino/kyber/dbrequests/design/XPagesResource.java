package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** XPages project files ({@code .classpath}, {@code WEB-INF/faces-config.xml}, and the rest). */
final class XPagesResource {

  private static final Pattern FILE_NAMES =
      Pattern.compile("(?i)(<item\\s+name=(['\"])\\$FileNames\\2[^>]*>\\s*<text>)[^<]*(</text>)");

  private XPagesResource() {}

  /** Set the note name, {@code $TITLE} and {@code $FileNames}. Paths under {@code WEB-INF} stay. */
  static String withName(String dxl, String name) throws KeepExceptionWrongDataRequest {
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest("name is required");
    }
    String wanted = name.trim().replace('\\', '/');
    String out = DesignDxl.withName(dxl, wanted, "note");
    out = FILE_NAMES.matcher(out).replaceAll("$1" + Matcher.quoteReplacement(wanted) + "$3");
    return withPayloadForName(out, wanted);
  }

  /**
   * A cloned {@code .classpath} payload under another file name is not that resource. Empty create
   * of a new name stores an empty file.
   */
  static String withPayloadForName(String dxl, String wanted) throws KeepExceptionWrongDataRequest {
    if (dxl == null || wanted == null || wanted.isBlank()) {
      return dxl;
    }
    String lower = wanted.toLowerCase(Locale.ROOT);
    if (".classpath".equals(lower) || lower.endsWith("/.classpath")) {
      return dxl;
    }
    String payload = FilePayloadFix.extractPayload(dxl);
    if (payload == null || payload.isBlank()) {
      return dxl;
    }
    String decoded = decodedFileText(payload);
    if (decoded == null || !decoded.contains("<classpath")) {
      return dxl;
    }
    String starter = DesignDefaults.classpathDxl("xpagesresource").orElse(null);
    if (starter == null) {
      return dxl;
    }
    String empty = FilePayloadFix.extractPayload(starter);
    return empty == null ? dxl : FilePayloadFix.replacePayload(dxl, empty);
  }

  private static String decodedFileText(String payload) {
    try {
      byte[] raw = Base64.getMimeDecoder().decode(payload.replaceAll("\\s+", ""));
      int start = Math.min(CdFileData.HEADER, raw.length);
      return new String(raw, start, raw.length - start, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }
}
