package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import java.util.Locale;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/**
 * Restore {@code wassignedby} when Domino DXL export omits the live note signature.
 *
 * <p>Empty create signs outlines, file resources, style sheets, and formula agents. COM {@code
 * IsSigned} is then true, and GET still omits {@code wassignedby}. A leftover {@code $Signature}
 * item is not treated as signed: HTTP still reports {@code Document is not signed}.
 */
final class SignatureDxlFix {

  private static final Logger LOG = KyberLog.of(SignatureDxlFix.class);

  private SignatureDxlFix() {}

  static String restoreExportedDxl(Document note, String dxl) {
    if (note == null || dxl == null || dxl.isBlank()) {
      return dxl;
    }
    if (dxl.toLowerCase(Locale.ROOT).contains("<wassignedby")) {
      return dxl;
    }
    try {
      if (!signed(note)) {
        return dxl;
      }
      String signer = signerName(note);
      if (signer == null || signer.isBlank()) {
        signer = sessionSigner(note);
      }
      return restoreExportedDxl(dxl, signer);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      KyberLog.warn(LOG, "Signature export repair skipped " + message);
      return dxl;
    }
  }

  private static boolean signed(Document note) {
    try {
      if (note.isSigned()) {
        return true;
      }
    } catch (Exception ignored) {
      // Fall through to verifySignature. A leftover $Signature item is not a live signature.
    }
    try {
      Document.SignatureData data = note.verifySignature();
      return data != null && data.getSigner() != null && !data.getSigner().isBlank();
    } catch (Exception ignored) {
      return false;
    }
  }

  static String restoreExportedDxl(String dxl, String signer) {
    if (dxl == null || dxl.isBlank() || signer == null || signer.isBlank()) {
      return dxl;
    }
    if (dxl.toLowerCase(Locale.ROOT).contains("<wassignedby")) {
      return dxl;
    }
    String block = "<wassignedby><name>" + xmlText(signer.trim()) + "</name></wassignedby>";
    String updated = "</updatedby>";
    int at = indexOfIgnoreCase(dxl, updated);
    if (at >= 0) {
      int insert = at + updated.length();
      return dxl.substring(0, insert) + block + dxl.substring(insert);
    }
    String noteinfo = "</noteinfo>";
    at = indexOfIgnoreCase(dxl, noteinfo);
    if (at >= 0) {
      int insert = at + noteinfo.length();
      return dxl.substring(0, insert) + block + dxl.substring(insert);
    }
    int selfClose = selfClosingNoteinfoEnd(dxl);
    if (selfClose >= 0) {
      return dxl.substring(0, selfClose) + block + dxl.substring(selfClose);
    }
    int close = dxl.lastIndexOf("</");
    if (close >= 0) {
      return dxl.substring(0, close) + block + dxl.substring(close);
    }
    return dxl;
  }

  private static int selfClosingNoteinfoEnd(String dxl) {
    String lower = dxl.toLowerCase(Locale.ROOT);
    int start = lower.indexOf("<noteinfo");
    if (start < 0) {
      return -1;
    }
    int end = lower.indexOf('>', start);
    if (end < 0 || dxl.charAt(end - 1) != '/') {
      return -1;
    }
    return end + 1;
  }

  private static String signerName(Document note) {
    try {
      String signer = note.getSigner();
      if (signer != null && !signer.isBlank()) {
        return signer;
      }
    } catch (Exception ignored) {
      // verifySignature can still name the signer.
    }
    try {
      Document.SignatureData data = note.verifySignature();
      if (data == null) {
        return "";
      }
      String verified = data.getSigner();
      return verified == null ? "" : verified;
    } catch (Exception ignored) {
      return "";
    }
  }

  private static String sessionSigner(Document note) {
    try {
      Database db = note.getParentDatabase();
      if (db == null) {
        return "";
      }
      String id = db.getParentDominoClient().getIDUserName();
      return id == null ? "" : id;
    } catch (Exception ignored) {
      return "";
    }
  }

  private static int indexOfIgnoreCase(String text, String needle) {
    return text.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
  }

  private static String xmlText(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
