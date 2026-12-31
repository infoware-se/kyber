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

  /** True when {@code raw} starts with the 42-byte Domino {@code $FileData} header. */
  static boolean hasHeader(byte[] raw) {
    return raw != null && raw.length >= HEADER && (raw[0] & 0xff) == 0x61 && raw[1] == 0;
  }

  /**
   * File bytes inside a {@code $FileData} payload. A FILEOBJECT body has no CD header, so the whole
   * decoded value is the file.
   */
  static byte[] bodyBytes(byte[] raw) {
    if (raw == null || raw.length == 0) {
      return new byte[0];
    }
    if (!hasHeader(raw)) {
      return raw;
    }
    int size = fileDataSize(raw);
    if (size < 0 || HEADER + size > raw.length) {
      size = raw.length - HEADER;
    }
    byte[] body = new byte[size];
    System.arraycopy(raw, HEADER, body, 0, size);
    return body;
  }

  /**
   * Wrap file bytes as {@code CDFILEHEADER} plus one {@code CDFILESEGMENT}. HTTP reads {@code
   * DataSize} and {@code SegSize} on the segment; a mismatched size serves the wrong bytes.
   */
  static byte[] wrapBody(byte[] body) {
    byte[] payload = body == null ? new byte[0] : body;
    int segSize = (payload.length & 1) == 0 ? payload.length : payload.length + 1;
    byte[] raw = new byte[HEADER + segSize];
    raw[0] = 0x61;
    raw[2] = 0x18;
    raw[12] = 0x01;
    raw[24] = 0x60;
    putInt(raw, 8, payload.length);
    putShort(raw, 26, raw.length - 24);
    putShort(raw, 30, payload.length);
    putShort(raw, 32, segSize);
    System.arraycopy(payload, 0, raw, HEADER, payload.length);
    return raw;
  }

  private static int fileDataSize(byte[] raw) {
    if (raw.length < 12) {
      return raw.length - HEADER;
    }
    return (raw[8] & 0xff)
        | ((raw[9] & 0xff) << 8)
        | ((raw[10] & 0xff) << 16)
        | ((raw[11] & 0xff) << 24);
  }

  static String wrapPayload(String payload) {
    if (payload == null || payload.isBlank()) {
      return payload;
    }
    byte[] raw = decode(payload);
    if (hasHeader(raw)) {
      return payload.replaceAll("\\s+", "");
    }
    return Base64.getEncoder().encodeToString(wrapBody(raw));
  }

  private static void putInt(byte[] raw, int offset, int value) {
    raw[offset] = (byte) (value & 0xff);
    raw[offset + 1] = (byte) ((value >> 8) & 0xff);
    raw[offset + 2] = (byte) ((value >> 16) & 0xff);
    raw[offset + 3] = (byte) ((value >> 24) & 0xff);
  }

  private static void putShort(byte[] raw, int offset, int value) {
    raw[offset] = (byte) (value & 0xff);
    raw[offset + 1] = (byte) ((value >> 8) & 0xff);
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
