package se.infoware.domino.kyber.dbrequests.design;

import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Linear DXL tag walk. Quoted attribute values may contain {@code >}. These helpers replace nested
 * regexes that Find Security Bugs flags as ReDoS.
 */
final class DxlScan {

  private DxlScan() {}

  static boolean isQuote(char c) {
    return c == '\'' || c == '"';
  }

  /** Index of the {@code >} that closes the tag starting at {@code lt}, or {@code -1}. */
  static int tagEnd(String s, int lt) {
    if (s == null || lt < 0 || lt >= s.length() || s.charAt(lt) != '<') {
      return -1;
    }
    char quote = 0;
    for (int i = lt + 1; i < s.length(); i++) {
      char c = s.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        }
        continue;
      }
      if (isQuote(c)) {
        quote = c;
        continue;
      }
      if (c == '>') {
        return i;
      }
    }
    return -1;
  }

  static String tagName(String tag) {
    if (tag == null || tag.length() < 2 || tag.charAt(0) != '<') {
      return "";
    }
    int i = 1;
    if (tag.charAt(i) == '/') {
      i++;
    }
    int start = i;
    while (i < tag.length()) {
      char c = tag.charAt(i);
      if (c == '>' || c == '/' || Character.isWhitespace(c)) {
        break;
      }
      i++;
    }
    return tag.substring(start, i);
  }

  static boolean isCloseTag(String tag) {
    return tag != null && tag.startsWith("</");
  }

  static boolean isSpecialTag(String tag) {
    return tag != null && tag.length() > 1 && (tag.charAt(1) == '?' || tag.charAt(1) == '!');
  }

  static boolean selfClosing(String tag) {
    if (tag == null || tag.length() < 3) {
      return false;
    }
    int i = tag.length() - 2;
    while (i > 0 && Character.isWhitespace(tag.charAt(i))) {
      i--;
    }
    return tag.charAt(i) == '/';
  }

  static String peelQuotedAttrs(String dxl, Set<String> names) {
    return rewriteTags(
        dxl,
        tag -> {
          if (isCloseTag(tag) || isSpecialTag(tag)) {
            return tag;
          }
          String name = tagName(tag);
          if (!isSimpleName(name)) {
            return tag;
          }
          return stripNamedQuotedAttrs(tag, names);
        });
  }

  static String peelSectionTitlePardef(String dxl) {
    return rewriteTags(
        dxl,
        tag -> {
          if (isCloseTag(tag) || isSpecialTag(tag)) {
            return tag;
          }
          if (!"sectiontitle".equalsIgnoreCase(tagName(tag))) {
            return tag;
          }
          return stripNamedQuotedAttrs(tag, Set.of("pardef"));
        });
  }

  static String collapseEmptyElementPairs(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = dxl.indexOf('<', pos);
      if (lt < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      out.append(dxl, pos, lt);
      int gt = tagEnd(dxl, lt);
      if (gt < 0) {
        out.append(dxl, lt, dxl.length());
        break;
      }
      String open = dxl.substring(lt, gt + 1);
      String name = tagName(open);
      if (isCloseTag(open) || isSpecialTag(open) || selfClosing(open) || !isSimpleName(name)) {
        out.append(open);
        pos = gt + 1;
        continue;
      }
      int after = skipWs(dxl, gt + 1);
      int closeLt = after < dxl.length() && dxl.charAt(after) == '<' ? after : -1;
      int closeGt = closeLt >= 0 ? tagEnd(dxl, closeLt) : -1;
      if (closeGt > 0) {
        String close = dxl.substring(closeLt, closeGt + 1);
        if (isCloseTag(close) && name.equalsIgnoreCase(tagName(close))) {
          out.append('<').append(name).append(openInterior(open)).append("/>");
          pos = closeGt + 1;
          continue;
        }
      }
      out.append(open);
      pos = gt + 1;
    }
    return out.toString();
  }

  static String foldLotusScript(String dxl, UnaryOperator<String> foldBody) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = indexOfIgnoreCase(dxl, "<lotusscript", pos);
      if (lt < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      out.append(dxl, pos, lt);
      int gt = tagEnd(dxl, lt);
      if (gt < 0) {
        out.append(dxl, lt, dxl.length());
        break;
      }
      String open = dxl.substring(lt, gt + 1);
      if (selfClosing(open)) {
        out.append(open);
        pos = gt + 1;
        continue;
      }
      int closeLt = indexOfIgnoreCase(dxl, "</lotusscript>", gt + 1);
      if (closeLt < 0) {
        out.append(dxl, lt, dxl.length());
        break;
      }
      out.append(open);
      out.append(foldBody.apply(dxl.substring(gt + 1, closeLt)));
      out.append(dxl, closeLt, closeLt + "</lotusscript>".length());
      pos = closeLt + "</lotusscript>".length();
    }
    return out.toString();
  }

  static String normalizeTags(String dxl, UnaryOperator<String> rewrite) {
    return rewriteTags(dxl, rewrite);
  }

  static String firstOpenTag(String dxl) {
    int lt = firstOpenTagStart(dxl);
    if (lt < 0) {
      return null;
    }
    int gt = tagEnd(dxl, lt);
    return gt < 0 ? null : dxl.substring(lt, gt + 1);
  }

  static int firstOpenTagStart(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return -1;
    }
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = dxl.indexOf('<', pos);
      if (lt < 0) {
        return -1;
      }
      int gt = tagEnd(dxl, lt);
      if (gt < 0) {
        return -1;
      }
      String tag = dxl.substring(lt, gt + 1);
      if (!isCloseTag(tag) && !isSpecialTag(tag)) {
        String name = tagName(tag);
        if (!name.isEmpty() && Character.isLetter(name.charAt(0))) {
          return lt;
        }
      }
      pos = gt + 1;
    }
    return -1;
  }

  static String hideValue(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return "";
    }
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = dxl.indexOf('<', pos);
      if (lt < 0) {
        return "";
      }
      int gt = tagEnd(dxl, lt);
      if (gt < 0) {
        return "";
      }
      String tag = dxl.substring(lt, gt + 1);
      pos = gt + 1;
      if (isCloseTag(tag) || isSpecialTag(tag)) {
        continue;
      }
      String name = tagName(tag);
      if (!name.chars().allMatch(c -> Character.isLetterOrDigit(c))) {
        continue;
      }
      String hide = quotedAttr(tag, "hide");
      if (hide != null) {
        return hide;
      }
    }
    return "";
  }

  static String quotedAttr(String tag, String attr) {
    if (tag == null || attr == null) {
      return null;
    }
    int i = 1;
    if (i < tag.length() && tag.charAt(i) == '/') {
      return null;
    }
    while (i < tag.length()
        && !Character.isWhitespace(tag.charAt(i))
        && tag.charAt(i) != '>'
        && tag.charAt(i) != '/') {
      i++;
    }
    while (i < tag.length()) {
      i = skipWs(tag, i);
      if (i >= tag.length() || tag.charAt(i) == '>' || tag.charAt(i) == '/') {
        return null;
      }
      int nameStart = i;
      while (i < tag.length()
          && tag.charAt(i) != '='
          && !Character.isWhitespace(tag.charAt(i))
          && tag.charAt(i) != '>'
          && tag.charAt(i) != '/') {
        i++;
      }
      String name = tag.substring(nameStart, i);
      i = skipWs(tag, i);
      if (i >= tag.length() || tag.charAt(i) != '=') {
        continue;
      }
      i = skipWs(tag, i + 1);
      if (i >= tag.length() || !isQuote(tag.charAt(i))) {
        continue;
      }
      char quote = tag.charAt(i++);
      int valueStart = i;
      while (i < tag.length() && tag.charAt(i) != quote) {
        i++;
      }
      if (i >= tag.length()) {
        return null;
      }
      String value = tag.substring(valueStart, i);
      i++;
      if (name.equalsIgnoreCase(attr)) {
        return value;
      }
    }
    return null;
  }

  static int indexOfIgnoreCase(String s, String needle, int from) {
    if (s == null || needle == null || needle.isEmpty()) {
      return -1;
    }
    int max = s.length() - needle.length();
    for (int i = Math.max(from, 0); i <= max; i++) {
      if (s.regionMatches(true, i, needle, 0, needle.length())) {
        return i;
      }
    }
    return -1;
  }

  static int skipWs(String s, int i) {
    while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
      i++;
    }
    return i;
  }

  private static String rewriteTags(String dxl, UnaryOperator<String> rewrite) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = dxl.indexOf('<', pos);
      if (lt < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      out.append(dxl, pos, lt);
      int gt = tagEnd(dxl, lt);
      if (gt < 0) {
        out.append(dxl, lt, dxl.length());
        break;
      }
      out.append(rewrite.apply(dxl.substring(lt, gt + 1)));
      pos = gt + 1;
    }
    return out.toString();
  }

  private static boolean isSimpleName(String name) {
    if (name == null || name.isEmpty() || !Character.isLetter(name.charAt(0))) {
      return false;
    }
    for (int i = 1; i < name.length(); i++) {
      char c = name.charAt(i);
      if (!Character.isLetterOrDigit(c)) {
        return false;
      }
    }
    return true;
  }

  private static String openInterior(String open) {
    int end = open.length() - 1;
    return open.substring(1 + tagName(open).length(), end);
  }

  private static String stripNamedQuotedAttrs(String tag, Set<String> names) {
    StringBuilder out = new StringBuilder(tag.length());
    int i = 0;
    out.append('<');
    i = 1;
    while (i < tag.length()
        && !Character.isWhitespace(tag.charAt(i))
        && tag.charAt(i) != '>'
        && tag.charAt(i) != '/') {
      out.append(tag.charAt(i));
      i++;
    }
    while (i < tag.length()) {
      int wsStart = i;
      i = skipWs(tag, i);
      if (i >= tag.length()
          || tag.charAt(i) == '>'
          || (tag.charAt(i) == '/' && i + 1 < tag.length() && tag.charAt(i + 1) == '>')) {
        out.append(tag, wsStart, tag.length());
        return out.toString();
      }
      int nameStart = i;
      while (i < tag.length()
          && tag.charAt(i) != '='
          && !Character.isWhitespace(tag.charAt(i))
          && tag.charAt(i) != '>'
          && tag.charAt(i) != '/') {
        i++;
      }
      String attr = tag.substring(nameStart, i);
      int afterName = i;
      i = skipWs(tag, i);
      boolean quoted = false;
      int attrEnd = afterName;
      if (i < tag.length() && tag.charAt(i) == '=') {
        int afterEq = skipWs(tag, i + 1);
        if (afterEq < tag.length() && isQuote(tag.charAt(afterEq))) {
          char quote = tag.charAt(afterEq);
          int valueEnd = afterEq + 1;
          while (valueEnd < tag.length() && tag.charAt(valueEnd) != quote) {
            valueEnd++;
          }
          if (valueEnd < tag.length()) {
            quoted = true;
            attrEnd = valueEnd + 1;
          }
        } else {
          int valueEnd = afterEq;
          while (valueEnd < tag.length()
              && !Character.isWhitespace(tag.charAt(valueEnd))
              && !isQuote(tag.charAt(valueEnd))
              && tag.charAt(valueEnd) != '>'
              && tag.charAt(valueEnd) != '/') {
            valueEnd++;
          }
          attrEnd = valueEnd;
        }
      }
      boolean drop = quoted && names.contains(attr.toLowerCase(Locale.ROOT));
      int keepEnd = attrEnd > afterName ? attrEnd : afterName;
      if (keepEnd <= nameStart) {
        keepEnd = Math.min(tag.length(), nameStart + 1);
      }
      if (!drop) {
        out.append(tag, wsStart, keepEnd);
      }
      i = keepEnd;
    }
    return out.toString();
  }
}
