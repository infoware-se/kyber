package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlImporter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Single place for Kyber corrections that run after Domino's DXL importer has written a note.
 *
 * <p>Domino export/import is not always lossless. When a gap is confirmed, add a fix here, call it
 * from {@link #afterImport}, document it in {@code docs/dxl-roundtrip-fixes.md}, and cover the
 * fragile attribute in round-trip smoke.
 *
 * <p>Pre-import DXL rewrites ({@code prepareIncomingDxl}) and bulk batch staging (alias /
 * soft-name) live next to the import path but are listed in {@link #PREPARE_INCOMING_FIXES} /
 * {@link #BATCH_PREP_FIXES} so the catalog stays executable. In-sign cleanups (for example XPage
 * orphan {@code $ClassData*} removal) stay next to that sign path and remain in the same doc
 * catalog.
 */
final class DxlImportFixes {

  private DxlImportFixes() {}

  /**
   * Known post-import fix ids → design types they apply to. Used by unit tests and docs to keep the
   * catalog honest.
   */
  static final Map<String, Set<String>> REGISTERED_FIXES;

  /**
   * Pre-import DXL rewrites applied in {@link DesignElementImport} before {@code DxlImporter}. Ids
   * match {@code docs/dxl-roundtrip-fixes.md}.
   */
  static final Map<String, Set<String>> PREPARE_INCOMING_FIXES;

  /**
   * Bulk-batch staging / claims applied in {@link ImportDesign} before chunked {@code PUT /import}.
   */
  static final Map<String, Set<String>> BATCH_PREP_FIXES;

  static {
    Map<String, Set<String>> fixes = new LinkedHashMap<>();
    fixes.put("frameset_columns_rows", Set.of("frameset"));
    fixes.put("frameset_client_hide", Set.of("frameset"));
    fixes.put("image_mime_imagename", Set.of("image"));
    fixes.put("sharedcolumn_value_formula", Set.of("sharedcolumn", "view", "folder"));
    fixes.put("java_object_jar", Set.of("agent", "scriptlibrary"));
    fixes.put("xpage_compiled_classes", Set.of("xpage", "customcontrol"));
    fixes.put(
        "file_payload_replace",
        Set.of("xspproperties", "xpagesresource", "fileresource", "webcontent"));
    REGISTERED_FIXES = Map.copyOf(fixes);

    Map<String, Set<String>> prepare = new LinkedHashMap<>();
    prepare.put("frameset_empty_cells", Set.of("frameset"));
    prepare.put("tablerow_orphans_empty", Set.of("form", "subform", "page"));
    prepare.put("formula_dnt_begin", Set.of("form", "subform", "page"));
    prepare.put("picture_button_hidewhen", Set.of("form", "subform", "page"));
    prepare.put("view_readers", Set.of("view", "folder"));
    prepare.put("view_readable_defaults", Set.of("view", "folder"));
    prepare.put("about_using_help_comment", Set.of("about", "using"));
    prepare.put("subformref_in_par", Set.of("form", "subform", "page"));
    prepare.put("image_mime_imagename", Set.of("image"));
    prepare.put("compositeapplication_empty_starter", Set.of("compositeapplication"));
    prepare.put("wiringproperties_empty_starter", Set.of("wiringproperties"));
    prepare.put(
        "file_payload_cd", Set.of("xspproperties", "xpagesresource", "fileresource", "webcontent"));
    prepare.put("residual_note_import", Set.of("designnote"));
    prepare.put(
        "scriptlibrary_class_declarations",
        Set.of(
            "scriptlibrary",
            "agent",
            "form",
            "page",
            "subform",
            "view",
            "folder",
            "databasescript",
            "sharedfield",
            "sharedactions",
            "about",
            "using",
            "navigator"));
    prepare.put(
        "scriptlibrary_options_layout",
        Set.of(
            "scriptlibrary",
            "agent",
            "form",
            "page",
            "subform",
            "view",
            "folder",
            "databasescript",
            "sharedfield",
            "sharedactions",
            "about",
            "using",
            "navigator"));
    prepare.put(
        "scriptlibrary_sub_function_order",
        Set.of(
            "scriptlibrary",
            "agent",
            "form",
            "page",
            "subform",
            "view",
            "folder",
            "databasescript",
            "sharedfield",
            "sharedactions",
            "about",
            "using",
            "navigator"));
    prepare.put("databasescript_option_public", Set.of("databasescript"));
    prepare.put("javasource_type_name", Set.of("javasource"));
    PREPARE_INCOMING_FIXES = Map.copyOf(prepare);

    Map<String, Set<String>> batch = new LinkedHashMap<>();
    batch.put("exact_title_dedup", Set.of("*"));
    batch.put("shared_alias_collision", Set.of("*"));
    batch.put("image_fileresource_soft_name", Set.of("image", "fileresource"));
    batch.put("paren_soft_name", Set.of("view", "folder", "form", "subform"));
    batch.put("hide_client_variant", Set.copyOf(HideVariantFix.TYPES));
    batch.put("same_title_dup", Set.of("*"));
    BATCH_PREP_FIXES = Map.copyOf(batch);
  }

  /**
   * Pre-import DXL rewrites for {@code type}. Single entry used by {@link DesignElementImport} and
   * hide-variant finalize so prepare paths cannot drift from {@link #PREPARE_INCOMING_FIXES}.
   */
  static String prepareIncoming(Database db, String type, String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String t = type == null ? "" : DesignBulkTypes.normalize(type);
    return switch (t) {
      case "frameset" -> FramesetDxlFix.prepareIncomingDxl(dxl);
      case "view", "folder" ->
          ScriptLibraryDxlFix.prepareIncomingDxl(ViewDxlFix.prepareIncomingDxl(db, dxl));
      case "about", "using" ->
          ScriptLibraryDxlFix.prepareIncomingDxl(DesignDxl.withoutDesignerHelpComment(dxl));
      case "form", "page", "subform" ->
          ScriptLibraryDxlFix.prepareIncomingDxl(
              SubformRefDxlFix.prepareIncomingDxl(
                  PictureDxlFix.prepareIncomingDxl(
                      FormulaDxlFix.prepareIncomingDxl(TableDxlFix.prepareIncomingDxl(dxl)))));
      case "image" -> ImageDxlFix.prepareIncomingDxl(dxl);
      case "compositeapplication" -> CompositeApplicationStarter.prepareIncoming(db, dxl);
      case "wiringproperties" -> WiringStarter.prepareIncoming(dxl);
      case "xspproperties", "xpagesresource", "fileresource", "webcontent" ->
          FilePayloadFix.prepareIncomingDxl(dxl);
      case "designnote" -> ResidualDesign.prepareIncomingDxl(dxl);
      case "javasource" -> {
        try {
          yield JavaSourceKinds.alignToFileName(dxl);
        } catch (Exception e) {
          yield dxl;
        }
      }
      case "databasescript" ->
          DatabaseScriptDxlFix.prepareIncomingDxl(ScriptLibraryDxlFix.prepareIncomingDxl(dxl));
      case "scriptlibrary", "agent", "sharedfield", "sharedactions", "navigator" ->
          ScriptLibraryDxlFix.prepareIncomingDxl(dxl);
      default -> dxl;
    };
  }

  /** Types that currently have a {@link #prepareIncoming} correction. */
  static boolean hasPrepareIncomingFix(String type) {
    if (type == null || type.isBlank()) {
      return false;
    }
    String t = DesignBulkTypes.normalize(type);
    for (Set<String> types : PREPARE_INCOMING_FIXES.values()) {
      if (types.contains(t)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Run every registered post-import fix that matches {@code type}.
   *
   * @return warning from the fix, or {@code null} when nothing failed
   */
  static String afterImport(Database db, String type, String name, String dxl) {
    return afterImport(null, db, type, name, dxl);
  }

  static String afterImport(
      DxlImporter importer, Database db, String type, String name, String dxl) {
    if (db == null || dxl == null || dxl.isBlank()) {
      return null;
    }
    String t = type == null ? "" : DesignBulkTypes.normalize(type);
    return switch (t) {
      case "frameset" -> FramesetDxlFix.applyAfterImport(db, name, dxl);
      case "image" -> ImageDxlFix.applyAfterImport(importer, db, name, dxl);
      case "sharedcolumn", "view", "folder" ->
          SharedColumnDxlFix.applyAfterImport(db, t, name, dxl);
      case "agent", "scriptlibrary" -> JavaDesignCompile.applyAfterImport(db, t, name, dxl);
      case "xpage", "customcontrol" -> XPagesCompile.applyAfterImport(importer, db, t, name);
      case "xspproperties", "xpagesresource", "fileresource", "webcontent" ->
          FilePayloadFix.applyAfterImport(importer, db, t, name, dxl);
      default -> null;
    };
  }

  /** Types that currently have a {@link #afterImport} correction. */
  static boolean hasAfterImportFix(String type) {
    if (type == null || type.isBlank()) {
      return false;
    }
    String t = DesignBulkTypes.normalize(type);
    for (Set<String> types : REGISTERED_FIXES.values()) {
      if (types.contains(t)) {
        return true;
      }
    }
    return false;
  }

  static String fixIdFor(String type) {
    if (type == null || type.isBlank()) {
      return "";
    }
    String t = DesignBulkTypes.normalize(type);
    for (Map.Entry<String, Set<String>> e : REGISTERED_FIXES.entrySet()) {
      if (e.getValue().contains(t)) {
        return e.getKey();
      }
    }
    return "";
  }

  static String describe(String type) {
    return switch (type == null ? "" : type.toLowerCase(Locale.ROOT)) {
      case "frameset" ->
          "Re-apply columns/rows from DXL onto FramesetLayout after Domino mis-builds $FrameSet;"
              + " restore $Flags client hide after the last REPLACE";
      case "image" ->
          "Stamp $MimeType from the image bytes and restore imagename after Domino drops both";
      case "sharedcolumn" ->
          "Restore a dropped shared-column value formula on the live column after import";
      case "view" -> "Restore dropped view column value formulas on the live columns after import";
      case "folder" ->
          "Restore dropped folder column value formulas on the live columns after import";
      case "agent" -> "Compile Java agent source into %%object%%.jar after DXL import";
      case "scriptlibrary" -> "Compile a Java script library into %%object%%.jar after DXL import";
      case "xpage" -> "Compile XPage source into $ClassData when those class items are missing";
      case "customcontrol" ->
          "Compile custom-control source into $ClassData when those class items are missing";
      case "xspproperties" -> "Restore $FileData when DXL REPLACE leaves xsp.properties unchanged";
      case "xpagesresource" ->
          "Restore $FileData when DXL REPLACE leaves the project file unchanged";
      case "fileresource" ->
          "Restore $FileData when DXL REPLACE leaves the file resource unchanged";
      case "webcontent" ->
          "Rewrite FILEOBJECT bytes into $FileData and restore them when REPLACE drops the payload";
      default -> "";
    };
  }
}
