package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * CRUD helpers for design notes discovered via {@link BulkOnlyNotes} (dataconnection, jar, applet,
 * javasource, webcontent).
 */
final class ResidualDesign {

  private ResidualDesign() {}

  static List<String> listNames(Database db, String type) {
    List<String> names = new ArrayList<>();
    for (BulkOnlyNotes.Entry e : BulkOnlyNotes.list(db, java.util.Set.of())) {
      if (type.equalsIgnoreCase(e.type())) {
        names.add(e.name());
      }
    }
    names.sort(String.CASE_INSENSITIVE_ORDER);
    return names;
  }

  static BulkOnlyNotes.Entry require(Database db, String type, String name) throws Exception {
    if ("webcontent".equals(type)) {
      WebContent.requireOutsideWebInf(name);
    }
    return BulkOnlyNotes.find(db, type, name)
        .orElseThrow(
            () -> new KeepExceptionNotFound(type + " not found: " + (name == null ? "" : name)));
  }

  static String exportDxl(Database db, Document doc) throws Exception {
    DxlExporter exporter = DxlExportOptions.create(db);
    String dxl = exporter.exportDocument(doc);
    if (DesignDxl.rootLocalName(dxl) != null) {
      return dxl;
    }
    return fallbackNoteDxl(doc);
  }

  /**
   * Domino DXLExporter can return whitespace for residual design notes that COM can still read.
   * Rebuild a {@code <note>} from the live items so GET and bulk export have a payload.
   */
  static String fallbackNoteDxl(Document doc) {
    if (doc == null) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    out.append("<note class='form' xmlns='http://www.lotus.com/dxl'>");
    String unid = null;
    try {
      unid = doc.getUNID();
    } catch (RuntimeException ignored) {
      unid = null;
    }
    if (unid != null && !unid.isBlank()) {
      out.append("<noteinfo unid='").append(xml(unid)).append("'/>");
    }
    try {
      doc.forEachItem((item, loop) -> {
        if (item == null || item.getName() == null || item.getName().isBlank()) {
          return;
        }
        if (skipFallbackItem(item)) {
          return;
        }
        out.append("<item name='").append(xml(item.getName())).append("'");
        if (item.isSigned()) {
          out.append(" sign='true'");
        }
        out.append('>');
        appendItemValue(out, item);
        out.append("</item>");
      });
    } catch (RuntimeException ignored) {
      return out.append("</note>").toString();
    }
    out.append("</note>");
    return out.toString();
  }

  /**
   * Domino DXL import rejects residual fallback notes that omit {@code class}, keep an empty {@code
   * $Formula}, or dump JNX {@code $Collation}/{@code $Collection} bytes as {@code rawitemdata}.
   */
  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String root = DesignDxl.rootLocalName(dxl);
    if (root == null || !"note".equalsIgnoreCase(root)) {
      return dxl;
    }
    String out = withNoteClass(dxl);
    out = EMPTY_FORMULA.matcher(out).replaceAll("");
    out = FALLBACK_VIEW_BITS.matcher(out).replaceAll("");
    return out;
  }

  private static final Pattern EMPTY_FORMULA =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$Formula\\1[^>]*>\\s*<formula>\\s*</formula>\\s*</item>");
  private static final Pattern FALLBACK_VIEW_BITS =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$(Collation|Collection)\\1[^>]*>\\s*<rawitemdata\\s+"
              + "type=(['\"])[23]\\3>.*?</rawitemdata>\\s*</item>");

  private static String withNoteClass(String dxl) {
    int lt = DxlScan.indexOfIgnoreCase(dxl, "<note", 0);
    while (lt >= 0) {
      int after = lt + 5;
      if (after < dxl.length() && Character.isLetter(dxl.charAt(after))) {
        lt = DxlScan.indexOfIgnoreCase(dxl, "<note", after);
        continue;
      }
      int gt = DxlScan.tagEnd(dxl, lt);
      if (gt < 0) {
        return dxl;
      }
      String tag = dxl.substring(lt, gt);
      if (tag.toLowerCase(Locale.ROOT).contains("class=")) {
        return dxl;
      }
      return dxl.substring(0, lt + 5) + " class='form'" + dxl.substring(lt + 5);
    }
    return dxl;
  }

  private static boolean skipFallbackItem(com.hcl.domino.data.Item item) {
    String name = item.getName();
    if ("$Collation".equalsIgnoreCase(name) || "$Collection".equalsIgnoreCase(name)) {
      return true;
    }
    try {
      if (item.getType() == com.hcl.domino.data.ItemDataType.TYPE_FORMULA) {
        String formula = item.getAsText(',');
        return formula == null || formula.isBlank();
      }
    } catch (RuntimeException ignored) {
      return false;
    }
    return false;
  }

  private static void appendItemValue(StringBuilder out, com.hcl.domino.data.Item item) {
    try {
      var type = item.getType();
      if (type == com.hcl.domino.data.ItemDataType.TYPE_TEXT
          || type == com.hcl.domino.data.ItemDataType.TYPE_TEXT_LIST
          || type == com.hcl.domino.data.ItemDataType.TYPE_RFC822_TEXT) {
        out.append("<text>").append(xml(item.getAsText(','))).append("</text>");
        return;
      }
      if (type == com.hcl.domino.data.ItemDataType.TYPE_NUMBER
          || type == com.hcl.domino.data.ItemDataType.TYPE_NUMBER_RANGE) {
        out.append("<number>").append(xml(item.getAsText(','))).append("</number>");
        return;
      }
      if (type == com.hcl.domino.data.ItemDataType.TYPE_FORMULA) {
        out.append("<formula>").append(xml(item.getAsText(','))).append("</formula>");
        return;
      }
      byte[] raw = item.get(byte[].class, null);
      if (raw != null && raw.length > 0) {
        out.append("<rawitemdata type='")
            .append(item.getTypeValue())
            .append("'>")
            .append(java.util.Base64.getEncoder().encodeToString(raw))
            .append("</rawitemdata>");
        return;
      }
      String text = item.getAsText(',');
      if (text != null && !text.isBlank()) {
        out.append("<text>").append(xml(text)).append("</text>");
      }
    } catch (RuntimeException ignored) {
      // Keep the item element even when one value cannot be serialized.
    }
  }

  private static String xml(String value) {
    if (value == null) {
      return "";
    }
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("'", "&apos;")
        .replace("\"", "&quot;");
  }

  /**
   * Import DXL then sign the residual note. Returns importer log (may be empty).
   *
   * @return [resolvedName, log]
   */
  static String[] importAndSign(
      Database db, DxlImporter importer, String type, String dxl, String... rootHints)
      throws Exception {
    String requested = DesignDxl.requireDesignName(dxl, rootHints);
    String log = DxlDesignPatch.importDesign(importer, dxl, db);
    BulkOnlyNotes.Entry entry =
        BulkOnlyNotes.find(db, type, requested)
            .orElseThrow(() ->
                new KeepExceptionServer(
                    "%s %s missing after DXL import; cannot sign", type, requested));
    signEntry(db, type, entry);
    return new String[] {entry.name(), log == null ? "" : log};
  }

  static void signEntry(Database db, String type, BulkOnlyNotes.Entry entry)
      throws KeepExceptionServer {
    Optional<DesignElement> elOpt = BulkOnlyNotes.asDesignElement(db, entry.document());
    if (elOpt.isPresent()) {
      try {
        elOpt.get().sign();
        elOpt.get().save();
      } catch (Exception e) {
        softOrThrow(type, entry.name(), e);
      }
      return;
    }
    try {
      entry.document().sign();
    } catch (Exception e) {
      softOrThrow(type, entry.name(), e);
    }
  }

  static void delete(Database db, String type, String name) throws Exception {
    if ("webcontent".equals(type)) {
      WebContent.requireOutsideWebInf(name);
    }
    BulkOnlyNotes.Entry entry = require(db, type, name);
    Optional<DesignElement> elOpt = BulkOnlyNotes.asDesignElement(db, entry.document());
    if (elOpt.isPresent()) {
      elOpt.get().delete();
    } else {
      entry.document().delete();
    }
  }

  private static void softOrThrow(String type, String name, Exception e)
      throws KeepExceptionServer {
    String message = e.getMessage() == null ? e.toString() : e.getMessage();
    String lower = message.toLowerCase(Locale.ROOT);
    if (lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc")) {
      return;
    }
    throw new KeepExceptionServer("%s %s sign failed: %s", type, name, message);
  }
}
