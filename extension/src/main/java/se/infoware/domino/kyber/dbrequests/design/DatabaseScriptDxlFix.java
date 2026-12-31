package se.infoware.domino.kyber.dbrequests.design;

import java.util.Locale;

/**
 * Designer rejects {@code Option Public} in the database script module ({@code dbscript.lsdb}).
 * Script libraries may keep that option. Database script writes drop it so the stored module can
 * compile. {@code POST /validate} and {@code POST /compile} still report a live or incoming
 * database script that still has {@code Option Public}.
 */
final class DatabaseScriptDxlFix {

  static final String OPTION_PUBLIC_MESSAGE =
      "Database script cannot keep Option Public; PUBLIC is not allowed in this module";

  private DatabaseScriptDxlFix() {}

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank() || !hasOptionPublic(dxl)) {
      return dxl;
    }
    return rewriteLotusScript(dxl, true);
  }

  static boolean hasOptionPublic(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return false;
    }
    if (!dxl.toLowerCase(Locale.ROOT).contains("<lotusscript")) {
      return false;
    }
    String found = rewriteLotusScript(dxl, false);
    return found != null;
  }

  /**
   * When {@code strip} is true, return DXL without {@code Option Public} statements. When {@code
   * strip} is false, return {@code "found"} if any such statement exists, otherwise {@code null}.
   */
  private static String rewriteLotusScript(String dxl, boolean strip) {
    StringBuilder out = strip ? new StringBuilder(dxl.length()) : null;
    int cursor = 0;
    boolean found = false;
    while (cursor < dxl.length()) {
      int open = indexOfIgnoreCase(dxl, "<lotusscript", cursor);
      if (open < 0) {
        break;
      }
      int openEnd = dxl.indexOf('>', open);
      if (openEnd < 0) {
        break;
      }
      int close = indexOfIgnoreCase(dxl, "</lotusscript", openEnd + 1);
      if (close < 0) {
        break;
      }
      String body = dxl.substring(openEnd + 1, close);
      String rewritten = rewriteBody(unescapeXml(body), strip);
      if (!strip) {
        if (rewritten != null) {
          return "found";
        }
      } else if (rewritten != null) {
        found = true;
        out.append(dxl, cursor, openEnd + 1);
        out.append(escapeXml(rewritten));
        cursor = close;
        continue;
      }
      if (strip) {
        out.append(dxl, cursor, close);
      }
      cursor = close;
    }
    if (!strip) {
      return null;
    }
    if (!found) {
      return dxl;
    }
    out.append(dxl, cursor, dxl.length());
    return out.toString();
  }

  /** {@code null} when the body stays unchanged; otherwise the rewritten source. */
  private static String rewriteBody(String source, boolean strip) {
    if (source == null || source.isEmpty()) {
      return null;
    }
    StringBuilder kept = strip ? new StringBuilder(source.length()) : null;
    boolean changed = false;
    boolean inRem = false;
    int start = 0;
    while (start <= source.length()) {
      int end = lineEnd(source, start);
      String line = source.substring(start, end);
      String trimmed = stripNewline(line).trim();
      if (!inRem && startsWithIgnoreCase(trimmed, "%REM")) {
        inRem = true;
      } else if (inRem) {
        if (startsWithIgnoreCase(trimmed, "%END REM") || startsWithIgnoreCase(trimmed, "%ENDREM")) {
          inRem = false;
        }
      } else if (isOptionPublic(trimmed)) {
        changed = true;
        if (!strip) {
          return "found";
        }
        start = end;
        if (start >= source.length()) {
          break;
        }
        continue;
      }
      if (strip) {
        kept.append(line);
      }
      if (end >= source.length()) {
        break;
      }
      start = end;
    }
    if (!changed) {
      return null;
    }
    return kept.toString();
  }

  private static boolean isOptionPublic(String trimmed) {
    if (trimmed.isEmpty() || trimmed.startsWith("'")) {
      return false;
    }
    if (startsWithIgnoreCase(trimmed, "REM ") || trimmed.equalsIgnoreCase("REM")) {
      return false;
    }
    if (!startsWithIgnoreCase(trimmed, "Option")) {
      return false;
    }
    int i = 6;
    while (i < trimmed.length() && isSpace(trimmed.charAt(i))) {
      i++;
    }
    if (i == 6 || i + 6 > trimmed.length()) {
      return false;
    }
    if (!trimmed.regionMatches(true, i, "Public", 0, 6)) {
      return false;
    }
    int after = i + 6;
    return after == trimmed.length()
        || isSpace(trimmed.charAt(after))
        || trimmed.charAt(after) == '\'';
  }

  private static int lineEnd(String source, int start) {
    int i = start;
    while (i < source.length()) {
      char c = source.charAt(i);
      if (c == '\n') {
        return i + 1;
      }
      if (c == '\r') {
        if (i + 1 < source.length() && source.charAt(i + 1) == '\n') {
          return i + 2;
        }
        return i + 1;
      }
      i++;
    }
    return source.length();
  }

  private static String stripNewline(String line) {
    int end = line.length();
    while (end > 0) {
      char c = line.charAt(end - 1);
      if (c != '\n' && c != '\r') {
        break;
      }
      end--;
    }
    return line.substring(0, end);
  }

  private static boolean isSpace(char c) {
    return c == ' ' || c == '\t';
  }

  private static boolean startsWithIgnoreCase(String text, String prefix) {
    return text.regionMatches(true, 0, prefix, 0, prefix.length());
  }

  private static int indexOfIgnoreCase(String text, String needle, int from) {
    int max = text.length() - needle.length();
    for (int i = from; i <= max; i++) {
      if (text.regionMatches(true, i, needle, 0, needle.length())) {
        return i;
      }
    }
    return -1;
  }

  private static String unescapeXml(String text) {
    return text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  private static String escapeXml(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
