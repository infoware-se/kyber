package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.DocumentClass;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.misc.NotesConstants;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domino Web Service Providers ({@code $Flags} contains {@code {} }) and Consumers ({@code
 * $FlagsExt} contains {@code W}).
 *
 * <p>JNX has no {@code getWebServices()}; discovery scans {@link DocumentClass#ALLNONDATA}.
 * Consumers are special script libraries and are excluded from typed {@code /scriptlibraries}
 * listing/bulk so they appear under {@code /webserviceconsumers} instead.
 */
final class WebServices {

  /** NotesConstants.DESIGN_FLAG_WEBSERVICE */
  private static final char FLAG_PROVIDER = NotesConstants.DESIGN_FLAG_WEBSERVICE.charAt(0);

  /** NotesConstants.DESIGN_FLAGEXT_WEBSERVICELIB */
  private static final char FLAG_CONSUMER_EXT =
      NotesConstants.DESIGN_FLAGEXT_WEBSERVICELIB.charAt(0);

  private static final Pattern RAW_ITEM =
      Pattern.compile("(?is)<rawitemdata\\b[^>]*>(.*?)</rawitemdata>");

  enum Kind {
    PROVIDER,
    CONSUMER
  }

  private WebServices() {}

  record Entry(Kind kind, String name, Document document) {}

  static List<Entry> list(Database db, Kind kind) {
    List<Entry> out = new ArrayList<>();
    for (Document doc : designDocuments(db)) {
      if (kind == Kind.PROVIDER && isProvider(doc)) {
        String title = titleOf(doc);
        if (title != null) {
          out.add(new Entry(Kind.PROVIDER, title, doc));
        }
      } else if (kind == Kind.CONSUMER && isConsumer(doc)) {
        String title = titleOf(doc);
        if (title != null) {
          out.add(new Entry(Kind.CONSUMER, title, doc));
        }
      }
    }
    out.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static Optional<Entry> find(Database db, Kind kind, String name) {
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }
    String wanted = name.trim().toLowerCase(Locale.ROOT);
    for (Entry e : list(db, kind)) {
      if (e.name().toLowerCase(Locale.ROOT).equals(wanted)) {
        return Optional.of(e);
      }
    }
    return Optional.empty();
  }

  static Entry require(Database db, Kind kind, String name) throws KeepExceptionNotFound {
    String label = kind == Kind.PROVIDER ? "WebServiceProvider" : "WebServiceConsumer";
    return find(db, kind, name)
        .orElseThrow(() -> new KeepExceptionNotFound(label + " not found: " + name));
  }

  static String exportDxl(Database db, Document doc) throws Exception {
    DxlExporter exporter = DxlExportOptions.create(db);
    return exporter.exportDocument(doc);
  }

  static Optional<DesignElement> asDesignElement(Database db, Document doc) {
    String unid = doc.getUNID();
    if (unid == null || unid.isBlank()) {
      return Optional.empty();
    }
    return db.getDesign().getDesignElementByUNID(unid);
  }

  static boolean isProvider(Document doc) {
    String flags = itemText(doc, "$Flags");
    return flags != null && flags.indexOf(FLAG_PROVIDER) >= 0;
  }

  static boolean isConsumer(Document doc) {
    // Prefer FlagsExt W; do not treat providers as consumers even if Ext has other letters
    if (isProvider(doc)) {
      return false;
    }
    String flagsExt = itemText(doc, "$FlagsExt");
    return flagsExt != null && flagsExt.indexOf(FLAG_CONSUMER_EXT) >= 0;
  }

  /** API type for a live web-service note, or {@code null} when the note is neither. */
  static String apiType(Document doc) {
    if (isProvider(doc)) {
      return "webservice";
    }
    if (isConsumer(doc)) {
      return "webserviceconsumer";
    }
    return null;
  }

  /**
   * LotusScript consumers keep source in {@code $ScriptLib}. Java consumers stay uncompiled, same
   * rule as Java script libraries.
   */
  static boolean isLotusScript(Document doc, Kind kind) {
    if (doc == null || kind == null) {
      return false;
    }
    if (isJavaWebService(doc)) {
      return false;
    }
    if (kind == Kind.CONSUMER) {
      return isLotusScriptSource(itemText(doc, "$ScriptLib"));
    }
    return itemLooksLikeLotusScript(doc, "$AssistAction")
        || itemLooksLikeLotusScript(doc, "$ScriptLib");
  }

  /**
   * Live-note check, then DXL export. Provider {@code $AssistAction} is often a composite the item
   * getter does not render as LotusScript text.
   */
  static boolean isLotusScript(Database db, Document doc, Kind kind) {
    if (isLotusScript(doc, kind)) {
      return true;
    }
    if (db == null || doc == null) {
      return false;
    }
    try {
      return isLotusScriptDxl(exportDxl(db, doc), kind);
    } catch (Exception ignored) {
      return false;
    }
  }

  /** DXL form of {@link #isLotusScript(Document, Kind)} for unit tests and import decisions. */
  static boolean isLotusScriptDxl(String dxl, Kind kind) {
    if (dxl == null || dxl.isBlank() || kind == null) {
      return false;
    }
    if (isJavaSource(dxl)) {
      return false;
    }
    if (kind == Kind.CONSUMER) {
      return isLotusScriptSource(dxl);
    }
    return containsLotusScriptMarker(dxl);
  }

  static boolean isLotusScriptSource(String source) {
    if (source == null || source.isBlank() || isJavaSource(source)) {
      return false;
    }
    String lower = source.toLowerCase(Locale.ROOT);
    return lower.contains("lotusscript")
        || lower.contains("option public")
        || lower.contains("option declare")
        || lower.contains("<lotusscript");
  }

  private static boolean isJavaSource(String source) {
    if (source == null || source.isBlank()) {
      return false;
    }
    String lower = source.toLowerCase(Locale.ROOT);
    return lower.contains("<javaproject")
        || lower.contains("%%source%%.jar")
        || lower.contains("%%object%%.jar")
        || lower.contains("public class ")
        || lower.contains("import lotus.domino");
  }

  /** Java web services store source and object jars; LotusScript notes do not. */
  private static boolean isJavaWebService(Document doc) {
    if (doc == null) {
      return false;
    }
    try {
      return doc.hasItem("%%source%%.jar") || doc.hasItem("%%object%%.jar");
    } catch (Exception ignored) {
      return false;
    }
  }

  private static boolean containsLotusScriptMarker(String dxl) {
    if (isLotusScriptSource(dxl)) {
      return true;
    }
    Matcher m = RAW_ITEM.matcher(dxl);
    while (m.find()) {
      String b64 = m.group(1).replaceAll("\\s+", "");
      if (b64.isEmpty()) {
        continue;
      }
      try {
        String decoded = new String(Base64.getDecoder().decode(b64), StandardCharsets.ISO_8859_1);
        if (decoded.toLowerCase(Locale.ROOT).contains("lotusscript")) {
          return true;
        }
      } catch (IllegalArgumentException ignored) {
        // not valid base64
      }
    }
    return false;
  }

  private static boolean itemLooksLikeLotusScript(Document doc, String itemName) {
    try {
      List<?> values = doc.getItemValue(itemName);
      if (values == null || values.isEmpty() || values.get(0) == null) {
        return false;
      }
      Object first = values.get(0);
      String text;
      if (first instanceof byte[] bytes) {
        text = new String(bytes, StandardCharsets.ISO_8859_1);
      } else {
        text = first.toString();
      }
      return containsLotusScriptMarker(text) || isLotusScriptSource(text);
    } catch (Exception ignored) {
      return false;
    }
  }

  private static List<Document> designDocuments(Database db) {
    List<Document> docs = new ArrayList<>();
    try {
      IDTable ids = db.getAllNoteIds(EnumSet.of(DocumentClass.ALLNONDATA), false);
      if (ids == null || ids.isEmpty()) {
        return docs;
      }
      for (Integer rawId : ids) {
        if (rawId == null) {
          continue;
        }
        try {
          db.getDocumentById(rawId).ifPresent(docs::add);
        } catch (Exception ignored) {
          // skip unsupported notes
        }
      }
    } catch (Exception ignored) {
      // unavailable
    }
    return docs;
  }

  private static String titleOf(Document doc) {
    String title = itemText(doc, "$TITLE");
    if (title == null || title.isBlank()) {
      title = itemText(doc, "$Title");
    }
    if (title == null || title.isBlank()) {
      return null;
    }
    int pipe = title.indexOf('|');
    return (pipe >= 0 ? title.substring(0, pipe) : title).trim();
  }

  private static String itemText(Document doc, String itemName) {
    try {
      List<?> values = doc.getItemValue(itemName);
      if (values != null && !values.isEmpty() && values.get(0) != null) {
        String text = values.get(0).toString().trim();
        return text.isEmpty() ? null : text;
      }
    } catch (Exception ignored) {
      // missing
    }
    return null;
  }
}
