package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Empty composite-application create keeps a Notes Discussion clone inside {@code $FileData},
 * including {@code [rep_id]} placeholders. Domino rejects a rewritten payload whose length changed
 * (error 519). Replace the XML prefix with an empty composite, keep the starter header and binary
 * tail, blank leftover Discussion titles in that tail, and bind leftover {@code [rep_id]} tokens to
 * the target replica when that stays the same length.
 */
final class CompositeApplicationStarter {

  private static final int HEADER = 42;
  private static final String PLACEHOLDER = "[rep_id]";

  private CompositeApplicationStarter() {}

  static String withName(String dxl, String wanted) {
    return rewrite(dxl, wanted, null);
  }

  static String prepareIncoming(Database db, String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String name = DesignDxl.designName(dxl);
    return rewrite(dxl, name, ReplicaIds.of(db));
  }

  static String rewrite(String dxl, String wanted, String replica) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    FileDataSpan span = fileData(dxl);
    if (span == null) {
      return dxl;
    }
    try {
      byte[] raw = Base64.getMimeDecoder().decode(span.body.replaceAll("\\s+", ""));
      if (raw.length <= HEADER) {
        return dxl;
      }
      int xmlEnd = xmlEnd(raw);
      String xml = new String(raw, HEADER, xmlEnd - HEADER, StandardCharsets.ISO_8859_1);
      boolean starter = xml.contains(PLACEHOLDER) || xml.contains("com.ibm.portal.blank.paa");
      byte[] next = raw;
      if (starter && wanted != null && !wanted.isBlank()) {
        byte[] emptied = emptyPrefix(raw, xmlEnd, wanted.trim());
        if (emptied != null) {
          next = blankDiscussion(emptied);
        }
      }
      if (replica != null) {
        byte[] bound = bindReplica(next, replica);
        if (bound != null) {
          next = bound;
        }
      }
      if (next == raw) {
        return dxl;
      }
      return replaceBody(dxl, span, next);
    } catch (IllegalArgumentException e) {
      return dxl;
    }
  }

  static byte[] emptyPrefix(byte[] raw, int xmlEnd, String wanted) {
    String xml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<ibm-portal-composite xmlns=\"http://www.ibm.com/xmlns/prod/websphere/portal/v6.1/"
            + "ibm-portal-composite\" xmlns:base=\"http://www.ibm.com/xmlns/prod/datatype\">\n"
            + "  <base:title>\n"
            + "    <base:nls-string xml:lang=\"en\">"
            + xmlText(wanted)
            + "</base:nls-string>\n"
            + "  </base:title>\n"
            + "</ibm-portal-composite>\n";
    byte[] body = xml.getBytes(StandardCharsets.UTF_8);
    int xmlLen = xmlEnd - HEADER;
    if (body.length > xmlLen) {
      return null;
    }
    byte[] next = new byte[raw.length];
    System.arraycopy(raw, 0, next, 0, HEADER);
    System.arraycopy(body, 0, next, HEADER, body.length);
    for (int i = HEADER + body.length; i < xmlEnd; i++) {
      next[i] = ' ';
    }
    System.arraycopy(raw, xmlEnd, next, xmlEnd, raw.length - xmlEnd);
    return next;
  }

  static byte[] blankDiscussion(byte[] raw) {
    if (raw == null || raw.length <= HEADER) {
      return raw;
    }
    int xmlEnd = xmlEnd(raw);
    String latin = new String(raw, StandardCharsets.ISO_8859_1);
    String tail = latin.substring(xmlEnd);
    String[] tokens = {
      "discussiontabicon",
      "disussiondb.png",
      "Discussione",
      "Discussie",
      "Diskussion",
      "Dyskusja",
      "Discussion"
    };
    for (String token : tokens) {
      tail = tail.replace(token, " ".repeat(token.length()));
    }
    if (tail.equals(latin.substring(xmlEnd))) {
      return raw;
    }
    return (latin.substring(0, xmlEnd) + tail).getBytes(StandardCharsets.ISO_8859_1);
  }

  static byte[] bindReplica(byte[] raw, String replica) {
    if (raw == null || replica == null || replica.length() != 16) {
      return raw;
    }
    String latin = new String(raw, StandardCharsets.ISO_8859_1);
    if (!latin.contains(PLACEHOLDER)) {
      return raw;
    }
    int xmlEnd = xmlEnd(raw);
    String prefix = latin.substring(0, xmlEnd);
    String tail = latin.substring(xmlEnd);
    String nextPrefix = bindSameLength(prefix, replica);
    if (nextPrefix == null) {
      nextPrefix = prefix;
    }
    String nextTail = bindSameLength(tail, replica);
    if (nextTail == null) {
      nextTail = tail;
    }
    if (nextPrefix.equals(prefix) && nextTail.equals(tail)) {
      return raw;
    }
    return (nextPrefix + nextTail).getBytes(StandardCharsets.ISO_8859_1);
  }

  private static String bindSameLength(String text, String replica) {
    if (text == null || !text.contains(PLACEHOLDER)) {
      return text;
    }
    String grown = text.replace(PLACEHOLDER, replica);
    int need = grown.length() - text.length();
    String shrunk = need == 0 ? grown : shrinkWhitespace(grown, need);
    if (shrunk == null || shrunk.length() != text.length()) {
      return null;
    }
    return shrunk;
  }

  private static String shrinkWhitespace(String xml, int need) {
    StringBuilder out = new StringBuilder(xml);
    int removed = 0;
    for (int i = out.length() - 1; i >= 0 && removed < need; i--) {
      char c = out.charAt(i);
      if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
        out.deleteCharAt(i);
        removed++;
      }
    }
    return removed == need ? out.toString() : null;
  }

  private static int xmlEnd(byte[] raw) {
    for (int i = HEADER; i < raw.length; i++) {
      if (raw[i] == 0) {
        return i;
      }
    }
    return raw.length;
  }

  private static FileDataSpan fileData(String dxl) {
    int item = indexOfItem(dxl, "$FileData");
    if (item < 0) {
      return null;
    }
    int rawStart = dxl.indexOf("<rawitemdata", item);
    if (rawStart < 0) {
      return null;
    }
    int bodyStart = dxl.indexOf('>', rawStart);
    int bodyEnd = dxl.indexOf("</rawitemdata>", bodyStart);
    if (bodyStart < 0 || bodyEnd < 0) {
      return null;
    }
    return new FileDataSpan(bodyStart + 1, bodyEnd, dxl.substring(bodyStart + 1, bodyEnd));
  }

  private static int indexOfItem(String dxl, String name) {
    String single = "name='" + name + "'";
    String dbl = "name=\"" + name + "\"";
    int a = dxl.indexOf(single);
    int b = dxl.indexOf(dbl);
    if (a < 0) {
      return b;
    }
    if (b < 0) {
      return a;
    }
    return Math.min(a, b);
  }

  private static String replaceBody(String dxl, FileDataSpan span, byte[] raw) {
    String b64 = Base64.getEncoder().encodeToString(raw);
    return dxl.substring(0, span.start) + "\n" + b64 + "\n" + dxl.substring(span.end);
  }

  private static String xmlText(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private record FileDataSpan(int start, int end, String body) {}
}
