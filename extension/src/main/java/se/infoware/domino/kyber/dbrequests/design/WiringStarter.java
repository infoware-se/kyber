package se.infoware.domino.kyber.dbrequests.design;

import java.nio.charset.StandardCharsets;

/**
 * Empty wiring-properties create keeps the IBM Property Broker WSDL and its compiled {@code $Body}.
 * Domino rejects a rewritten {@code $FileData} whose length changed (error 519). Replace the XML
 * prefix with empty wiring, keep the starter header and binary tail, and drop {@code $Body} so
 * Domino does not keep the mail actions.
 */
final class WiringStarter {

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
      if (!xml.contains(STARTER)) {
        return dxl;
      }
      byte[] next = emptyPrefix(raw, xmlEnd, wanted.trim());
      if (next == null) {
        return dxl;
      }
      return dropBody(CdFileData.replaceBody(dxl, span, next));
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
    return CdFileData.padPrefix(raw, xmlEnd, xml.getBytes(StandardCharsets.UTF_8));
  }

  static String dropBody(String dxl) {
    if (dxl == null) {
      return null;
    }
    int name = CdFileData.indexOfItem(dxl, "$Body");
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

  private static String xmlAttr(String value) {
    return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
  }
}
