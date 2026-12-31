package se.infoware.domino.kyber.dbrequests.design;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Empty wiring-properties create keeps the IBM Property Broker WSDL and its compiled {@code $Body}.
 * Domino rejects a rewritten {@code $FileData} whose length changed (error 519). Replace the XML
 * prefix with empty wiring, keep the starter header and binary tail, and drop {@code $Body} so
 * Domino does not keep the mail actions.
 */
final class WiringStarter {

  private static final int HEADER = 42;
  private static final String STARTER = "Property Broker WSDL";

  private WiringStarter() {}

  static String withName(String dxl, String wanted) {
    return rewrite(dxl, wanted);
  }

  static String prepareIncoming(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    return rewrite(dxl, DesignDxl.designName(dxl));
  }

  static String rewrite(String dxl, String wanted) {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank()) {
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
      if (!xml.contains(STARTER)) {
        return dxl;
      }
      byte[] next = emptyPrefix(raw, xmlEnd, wanted.trim());
      if (next == null) {
        return dxl;
      }
      return dropBody(replaceBody(dxl, span, next));
    } catch (IllegalArgumentException e) {
      return dxl;
    }
  }

  static byte[] emptyPrefix(byte[] raw, int xmlEnd, String wanted) {
    String xml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<definitions name=\""
            + xmlAttr(wanted)
            + "\" targetNamespace=\"http://www.infoware.se/kyber/wiring\""
            + " xmlns=\"http://schemas.xmlsoap.org/wsdl/\">\n"
            + "</definitions>\n";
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

  static String dropBody(String dxl) {
    if (dxl == null) {
      return null;
    }
    int name = indexOfItem(dxl, "$Body");
    if (name < 0) {
      return dxl;
    }
    int item = dxl.lastIndexOf("<item", name);
    int end = dxl.indexOf("</item>", name);
    if (item < 0 || end < 0) {
      return dxl;
    }
    end += "</item>".length();
    if (end < dxl.length() && dxl.charAt(end) == '\n') {
      end++;
    }
    return dxl.substring(0, item) + dxl.substring(end);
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

  private static String xmlAttr(String value) {
    return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
  }

  private record FileDataSpan(int start, int end, String body) {}
}
