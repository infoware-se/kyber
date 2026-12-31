package se.infoware.domino.kyber.dbrequests.design;

/**
 * Empty-create data connections copy the Designer starter {@code DefaultDSN} / {@code
 * DefaultTable}. Rewrite those tokens to the requested connection name.
 */
final class DataconnectionStarter {

  private DataconnectionStarter() {}

  static String withName(String dxl, String name) {
    if (dxl == null || dxl.isBlank() || name == null || name.isBlank()) {
      return dxl;
    }
    if (!dxl.toLowerCase(java.util.Locale.ROOT).contains("<dataconnection")) {
      return dxl;
    }
    String wanted = xmlAttr(name.trim());
    return dxl.replace("DefaultDSN", wanted).replace("DefaultTable", wanted);
  }

  private static String xmlAttr(String value) {
    return value.replace("&", "&amp;").replace("'", "&apos;").replace("\"", "&quot;");
  }
}
