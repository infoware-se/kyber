package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlImporter;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domino DXL {@code REPLACE} of a file note can bump the sequence and leave {@code $FileData}
 * unchanged. After import, write the incoming payload back, or fail.
 */
final class FilePayloadFix {

  private static final Pattern FILEDATA =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$FileData\\2[^>]*>\\s*<rawitemdata[^>]*>)(.*?)(</rawitemdata>)");
  private static final Pattern FILEOBJECT =
      Pattern.compile("(?is)(<filedata\\b[^>]*>)(.*?)(</filedata>)");
  private static final Pattern FILE_SIZE =
      Pattern.compile(
          "(?is)(<item\\s+name=(['\"])\\$FileSize\\2[^>]*>\\s*<number>)[^<]*(</number>)");

  private FilePayloadFix() {}

  static String applyAfterImport(
      DxlImporter importer, Database db, String type, String name, String dxl) {
    if (db == null || dxl == null || dxl.isBlank()) {
      return null;
    }
    String want = extractPayload(dxl);
    if (want == null || want.isBlank()) {
      return null;
    }
    try {
      String live = liveDxl(db, type, name);
      if (live == null) {
        return type + " " + name + " missing after import; cannot restore file payload";
      }
      if (samePayload(want, extractPayload(live))) {
        return null;
      }
      if (importer == null) {
        return type + " " + label(name) + " file payload was not applied";
      }
      restore(importer, db, type, name, dxl, live, want);
      live = liveDxl(db, type, name);
      if (live != null && samePayload(want, extractPayload(live))) {
        return null;
      }
      recreate(importer, db, type, name, dxl);
      live = liveDxl(db, type, name);
      if (live != null && samePayload(want, extractPayload(live))) {
        return null;
      }
      return type + " " + label(name) + " file payload was not applied";
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      return type + " file payload restore failed for " + label(name) + ": " + message;
    }
  }

  /**
   * Note-form file DXL stores {@code $FileData}. A {@code <filedata>} body is rewritten to that
   * item so Domino keeps the bytes.
   */
  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String payload = extractPayload(dxl);
    if (payload == null || payload.isBlank()) {
      return dxl;
    }
    String wrapped = CdFileData.wrapPayload(payload);
    Matcher fileData = FILEDATA.matcher(dxl);
    if (fileData.find()) {
      String out = dxl.substring(0, fileData.start(3)) + wrapped + dxl.substring(fileData.end(3));
      return withFileSize(out, wrapped);
    }
    Matcher fileObject = FILEOBJECT.matcher(dxl);
    if (!fileObject.find()) {
      return dxl;
    }
    String item =
        "<item name='$FileData' sign='true'>\n<rawitemdata type='1'>\n"
            + wrapped
            + "\n</rawitemdata></item>";
    String out = dxl.substring(0, fileObject.start()) + item + dxl.substring(fileObject.end());
    return withFileSize(out, wrapped);
  }

  static String extractPayload(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return null;
    }
    Matcher fileData = FILEDATA.matcher(dxl);
    if (fileData.find()) {
      return compact(fileData.group(3));
    }
    Matcher fileObject = FILEOBJECT.matcher(dxl);
    return fileObject.find() ? compact(fileObject.group(2)) : null;
  }

  static String replacePayload(String dxl, String payload) {
    if (dxl == null || payload == null) {
      return dxl;
    }
    Matcher fileData = FILEDATA.matcher(dxl);
    if (fileData.find()) {
      String out = dxl.substring(0, fileData.start(3)) + payload + dxl.substring(fileData.end(3));
      return withFileSize(out, payload);
    }
    Matcher fileObject = FILEOBJECT.matcher(dxl);
    if (fileObject.find()) {
      String out =
          dxl.substring(0, fileObject.start(2)) + payload + dxl.substring(fileObject.end(2));
      return withFileSize(out, payload);
    }
    return dxl;
  }

  static int fileSizeOf(String payload) {
    if (payload == null || payload.isBlank()) {
      return 0;
    }
    try {
      byte[] raw = Base64.getMimeDecoder().decode(payload.replaceAll("\\s+", ""));
      return CdFileData.bodyBytes(raw).length;
    } catch (IllegalArgumentException ignored) {
      return 0;
    }
  }

  private static void restore(
      DxlImporter importer,
      Database db,
      String type,
      String name,
      String incoming,
      String live,
      String want)
      throws Exception {
    String patched = replacePayload(live, CdFileData.wrapPayload(want));
    if (patched.equals(live)) {
      patched = prepareIncomingDxl(incoming);
    }
    String toImport = DesignUpsert.preserveIdentity(patched, live);
    DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
  }

  private static void recreate(
      DxlImporter importer, Database db, String type, String name, String incoming)
      throws Exception {
    BulkOnlyNotes.find(db, type, lookupName(type, name))
        .ifPresent(entry -> entry.document().delete());
    String created = DesignDxl.forNewNote(incoming);
    DxlDesignPatch.importDesign(importer, created, db, DxlDesignPatch.Mode.UPSERT);
    BulkOnlyNotes.find(db, type, lookupName(type, name))
        .ifPresent(entry -> {
          try {
            entry.document().sign();
            entry.document().save();
          } catch (Exception ignored) {
            // Import already stored the payload; sign is best-effort after recreate.
          }
        });
  }

  private static String liveDxl(Database db, String type, String name) throws Exception {
    return DesignElementLookup.exportDxl(db, type, lookupName(type, name)).orElse(null);
  }

  private static String lookupName(String type, String name) {
    if ("xspproperties".equals(type)) {
      return "WEB-INF/xsp.properties";
    }
    return name;
  }

  private static String withFileSize(String dxl, String payload) {
    Matcher size = FILE_SIZE.matcher(dxl);
    if (!size.find()) {
      return dxl;
    }
    return size.replaceFirst(
        Matcher.quoteReplacement(size.group(1) + fileSizeOf(payload) + size.group(3)));
  }

  private static boolean samePayload(String left, String right) {
    try {
      byte[] a = CdFileData.bodyBytes(CdFileData.decode(compact(left)));
      byte[] b = CdFileData.bodyBytes(CdFileData.decode(compact(right)));
      return java.util.Arrays.equals(a, b);
    } catch (IllegalArgumentException ignored) {
      return compact(left).equals(compact(right));
    }
  }

  private static String compact(String value) {
    return value == null ? "" : value.replaceAll("\\s+", "");
  }

  private static String label(String name) {
    return name == null || name.isBlank() ? "" : name.trim();
  }
}
