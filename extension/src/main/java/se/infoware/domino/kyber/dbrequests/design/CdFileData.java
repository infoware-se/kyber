package se.infoware.domino.kyber.dbrequests.design;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Read and rewrite a Domino {@code $FileData} CD payload whose first 42 bytes are the item header.
 *
 * <p>Composite applications and wiring properties keep a binary tail. A rewrite must keep that
 * payload length, or Domino import returns error 519.
 */
final class CdFileData {

  static final int HEADER = 42;

  private CdFileData() {}

  record Span(int start, int end, String body) {}

  static Span fileData(String dxl) {
    if (dxl == null) {
      return null;
    }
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
    return new Span(bodyStart + 1, bodyEnd, dxl.substring(bodyStart + 1, bodyEnd));
  }

  static int indexOfItem(String dxl, String name) {
    if (dxl == null || name == null) {
      return -1;
    }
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

  static int xmlEnd(byte[] raw) {
    if (raw == null) {
      return 0;
    }
    for (int i = HEADER; i < raw.length; i++) {
      if (raw[i] == 0) {
        return i;
      }
    }
    return raw.length;
  }

  static byte[] decode(String body) {
    if (body == null) {
      return new byte[0];
    }
    return Base64.getMimeDecoder().decode(body.replaceAll("\\s+", ""));
  }

  static String replaceBody(String dxl, Span span, byte[] raw) {
    String b64 = Base64.getEncoder().encodeToString(raw);
    return dxl.substring(0, span.start) + "\n" + b64 + "\n" + dxl.substring(span.end);
  }

  static byte[] padPrefix(byte[] raw, int xmlEnd, byte[] body) {
    if (raw == null || body == null) {
      return null;
    }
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

  static String latin(byte[] raw) {
    return new String(raw, StandardCharsets.ISO_8859_1);
  }
}
