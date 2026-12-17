package se.infoware.domino.kyber.dbrequests.design;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domino DXL importer rejects {@code <code event='hidewhen'>} (and similar non-JS events) as a
 * child of {@code <picture>} / {@code <button>} with error 6942 ("not a valid picture/button/popup
 * element event"). Hide-when belongs on {@code <pardef>} (or {@code <action>}), not on the image
 * itself. Strip those illegal code children so form/subform/page round-trip can proceed; leave web
 * {@code onClick}/{@code for='web'} javascript intact.
 */
final class PictureDxlFix {

  private static final Pattern PICTURE_OR_BUTTON =
      Pattern.compile("(?is)(<(?:picture|button)\\b[^>]*>)(.*?)(</(?:picture|button)\\s*>)");
  private static final Pattern HIDEWHEN_CODE =
      Pattern.compile(
          "(?is)<code\\b[^>]*\\bevent=(['\"])hidewhen\\1[^>]*>.*?</code\\s*>");

  private PictureDxlFix() {}

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String lower = dxl.toLowerCase(Locale.ROOT);
    if (!lower.contains("<picture") && !lower.contains("<button")) {
      return dxl;
    }
    if (!lower.contains("event=") || !lower.contains("hidewhen")) {
      return dxl;
    }
    Matcher m = PICTURE_OR_BUTTON.matcher(dxl);
    StringBuilder out = new StringBuilder(dxl.length());
    boolean changed = false;
    while (m.find()) {
      String open = m.group(1);
      String body = m.group(2);
      String close = m.group(3);
      String stripped = HIDEWHEN_CODE.matcher(body).replaceAll("");
      if (!stripped.equals(body)) {
        changed = true;
      }
      m.appendReplacement(out, Matcher.quoteReplacement(open + stripped + close));
    }
    if (!changed) {
      return dxl;
    }
    m.appendTail(out);
    return out.toString();
  }
}
