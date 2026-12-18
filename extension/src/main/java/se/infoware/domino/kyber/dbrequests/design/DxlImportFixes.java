package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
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
 * <p>Pre-import DXL rewrites ({@code prepareIncomingDxl}) and bulk batch staging (alias / soft-name)
 * live next to the import path but are listed in {@link #PREPARE_INCOMING_FIXES} / {@link
 * #BATCH_PREP_FIXES} so the catalog stays executable. In-sign cleanups (for example XPage orphan
 * {@code $ClassData*} removal) stay next to that sign path and remain in the same doc catalog.
 */
final class DxlImportFixes {

  private DxlImportFixes() {}

  /**
   * Known post-import fix ids → design types they apply to. Used by unit tests and docs to keep the
   * catalog honest.
   */
  static final Map<String, Set<String>> REGISTERED_FIXES;

  /**
   * Pre-import DXL rewrites applied in {@link DesignElementImport} before {@code DxlImporter}.
   * Ids match {@code docs/dxl-roundtrip-fixes.md}.
   */
  static final Map<String, Set<String>> PREPARE_INCOMING_FIXES;

  /**
   * Bulk-batch staging / claims applied in {@link ImportDesign} before chunked {@code PUT /import}.
   */
  static final Map<String, Set<String>> BATCH_PREP_FIXES;

  static {
    Map<String, Set<String>> fixes = new LinkedHashMap<>();
    fixes.put("frameset_columns_rows", Set.of("frameset"));
    REGISTERED_FIXES = Map.copyOf(fixes);

    Map<String, Set<String>> prepare = new LinkedHashMap<>();
    prepare.put("frameset_empty_cells", Set.of("frameset"));
    prepare.put("tablerow_orphans_empty", Set.of("form", "subform", "page"));
    prepare.put("formula_dnt_begin", Set.of("form", "subform", "page"));
    prepare.put("picture_button_hidewhen", Set.of("form", "subform", "page"));
    prepare.put("view_readers", Set.of("view", "folder"));
    PREPARE_INCOMING_FIXES = Map.copyOf(prepare);

    Map<String, Set<String>> batch = new LinkedHashMap<>();
    batch.put("exact_title_dedup", Set.of("*"));
    batch.put("shared_alias_collision", Set.of("*"));
    batch.put("image_fileresource_soft_name", Set.of("image", "fileresource"));
    batch.put("paren_soft_name", Set.of("view", "folder", "form", "subform"));
    // Keep in sync with HideVariantFix.TYPES
    batch.put(
        "hide_client_variant",
        Set.of(
            "form",
            "frameset",
            "page",
            "view",
            "folder",
            "subform",
            "agent",
            "outline",
            "navigator",
            "scriptlibrary",
            "sharedfield",
            "sharedcolumn",
            "image"));
    BATCH_PREP_FIXES = Map.copyOf(batch);
  }

  /** Run every registered post-import fix that matches {@code type}. */
  static void afterImport(Database db, String type, String name, String dxl) {
    if (db == null || dxl == null || dxl.isBlank()) {
      return;
    }
    String t = type == null ? "" : DesignBulkTypes.normalize(type);
    switch (t) {
      case "frameset" -> FramesetDxlFix.applyAfterImport(db, name, dxl);
      default -> {
        // No post-import fix for this type yet.
      }
    }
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
          "Re-apply columns/rows from DXL onto FramesetLayout after Domino mis-builds $FrameSet";
      default -> "";
    };
  }
}
