package se.infoware.domino.kyber.dbrequests.design;

/**
 * Empty applet create keeps the starter class {@code DefaultApplet} unless the source name is
 * rewritten with the design name.
 */
final class AppletStarter {

  private AppletStarter() {}

  static String withName(String dxl, String wanted) {
    if (dxl == null || dxl.isBlank() || wanted == null || wanted.isBlank()) {
      return dxl;
    }
    if (!dxl.contains("DefaultApplet")) {
      return dxl;
    }
    String type = DesignNames.javaTypeName(wanted);
    return dxl.replace("DefaultApplet.java", type + ".java")
        .replace("DefaultApplet.class", type + ".class")
        .replace("class DefaultApplet", "class " + type);
  }
}
