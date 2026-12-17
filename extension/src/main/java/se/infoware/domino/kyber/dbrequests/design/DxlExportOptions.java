package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlExporter;
import java.util.List;

/**
 * Consistent {@link DxlExporter} flags for Kyber design export.
 *
 * <p>Reduces header noise at the source (CompareDBs / Swiper-style). Post-import rewrite noise is
 * still handled by {@link DesignDiff#normalizeForDiff} / {@code tools/Normalize-Dxl.ps1} — HCL has
 * no normalize-for-diff API.
 */
final class DxlExportOptions {

  /**
   * Items safe to omit from export (Swiper / CompareDBs signer+compile noise). Patterned {@code
   * $…_O} script-object items cannot be listed here — strip in normalize instead.
   */
  private static final List<String> OMIT_ITEMS =
      List.of(
          "$DesignerBuild",
          "$$ScriptName",
          "$UpdatedBy",
          "$Revisions",
          "$DesignerVersion",
          "$TemplateServerName",
          "$ScriptLib_error",
          "$FileModDT",
          "$EditFilePath");

  private DxlExportOptions() {}

  static DxlExporter create(Database db) {
    DxlExporter exporter = db.getParentDominoClient().createDxlExporter();
    configure(exporter);
    return exporter;
  }

  static void configure(DxlExporter exporter) {
    if (exporter == null) {
      return;
    }
    exporter.setOutputDoctype(false);
    exporter.setOutputXmlDecl(false);
    exporter.setOmitItemNames(OMIT_ITEMS);
  }
}
