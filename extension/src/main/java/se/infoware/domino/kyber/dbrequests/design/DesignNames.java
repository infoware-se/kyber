package se.infoware.domino.kyber.dbrequests.design;

/** Java type names derived from a design-element name. */
final class DesignNames {

  private DesignNames() {}

  static String javaTypeName(String designName) {
    if (designName == null || designName.isBlank()) {
      return "JavaAgent";
    }
    String raw = designName.trim();
    int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
    if (slash >= 0) {
      raw = raw.substring(slash + 1);
    }
    if (raw.toLowerCase().endsWith(".java")) {
      raw = raw.substring(0, raw.length() - 5);
    }
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (Character.isLetterOrDigit(c) || c == '_') {
        out.append(c);
      } else {
        out.append('_');
      }
    }
    if (out.isEmpty()) {
      return "JavaAgent";
    }
    if (Character.isDigit(out.charAt(0))) {
      out.insert(0, 'A');
    }
    return out.toString();
  }
}
