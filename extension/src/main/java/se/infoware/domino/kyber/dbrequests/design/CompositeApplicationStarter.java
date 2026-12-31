package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import java.nio.charset.StandardCharsets;

/**
 * Empty composite-application create keeps a Notes Discussion clone inside {@code $FileData},
 * including {@code [rep_id]} placeholders. Domino rejects a rewritten payload whose length changed
 * (error 519). Replace the XML prefix with an empty composite, keep the starter header and binary
 * tail, blank leftover Discussion titles in that tail, and bind leftover {@code [rep_id]} tokens to
 * the target replica when that stays the same length.
 */
final class CompositeApplicationStarter {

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
    CdFileData.Span span = CdFileData.fileData(dxl);
    if (span == null) {
      return dxl;
    }
    try {
      byte[] raw = CdFileData.decode(span.body());
      if (raw.length <= CdFileData.HEADER) {
        return dxl;
      }
      int xmlEnd = CdFileData.xmlEnd(raw);
      String xml =
          new String(
              raw, CdFileData.HEADER, xmlEnd - CdFileData.HEADER, StandardCharsets.ISO_8859_1);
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
      return CdFileData.replaceBody(dxl, span, next);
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
    return CdFileData.padPrefix(raw, xmlEnd, xml.getBytes(StandardCharsets.UTF_8));
  }

  static byte[] blankDiscussion(byte[] raw) {
    if (raw == null || raw.length <= CdFileData.HEADER) {
      return raw;
    }
    int xmlEnd = CdFileData.xmlEnd(raw);
    String latin = CdFileData.latin(raw);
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
    String latin = CdFileData.latin(raw);
    if (!latin.contains(PLACEHOLDER)) {
      return raw;
    }
    int xmlEnd = CdFileData.xmlEnd(raw);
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

  private static String xmlText(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
