package se.infoware.domino.kyber.dbrequests.design;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domino drops {@code <subformref>} when it sits inside a {@code <par>}. Designer stores the
 * reference as a rich-text sibling of the paragraph. Lift those references out before import.
 */
final class SubformRefDxlFix {

  private static final Pattern PAR = Pattern.compile("(?is)<par\\b([^>]*)>(.*?)</par\\s*>");
  private static final Pattern SUBFORMREF =
      Pattern.compile("(?is)<subformref\\b[^>]*/>|<subformref\\b[^>]*>.*?</subformref\\s*>");

  private SubformRefDxlFix() {}

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank() || !dxl.toLowerCase(Locale.ROOT).contains("<subformref")) {
      return dxl;
    }
    Matcher matcher = PAR.matcher(dxl);
    StringBuilder rebuilt = new StringBuilder(dxl.length() + 32);
    int cursor = 0;
    boolean changed = false;
    while (matcher.find()) {
      rebuilt.append(dxl, cursor, matcher.start());
      String body = matcher.group(2);
      Matcher refs = SUBFORMREF.matcher(body);
      if (!refs.find()) {
        rebuilt.append(matcher.group());
        cursor = matcher.end();
        continue;
      }
      changed = true;
      refs.reset();
      StringBuilder kept = new StringBuilder();
      StringBuilder lifted = new StringBuilder();
      int inner = 0;
      while (refs.find()) {
        kept.append(body, inner, refs.start());
        lifted.append(refs.group());
        inner = refs.end();
      }
      kept.append(body, inner, body.length());
      if (!kept.toString().trim().isEmpty()) {
        rebuilt.append("<par").append(matcher.group(1)).append('>').append(kept).append("</par>");
      }
      rebuilt.append(lifted);
      cursor = matcher.end();
    }
    if (!changed) {
      return dxl;
    }
    rebuilt.append(dxl, cursor, dxl.length());
    return rebuilt.toString();
  }
}
