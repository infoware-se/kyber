package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import java.util.Optional;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/**
 * Domino blank databases keep the Designer help URL as the About and Using comment. Empty create of
 * named starters already strips that URL. NSF create writes missing About and Using from the JAR
 * starter without that URL. GET rewrites a live note that still stores the help URL.
 */
final class HelpCommentFix {

  private static final Logger LOG = KyberLog.of(HelpCommentFix.class);

  private HelpCommentFix() {}

  static void repairAboutAndUsing(DxlImporter importer, Database db, KeepJnxSession session) {
    repairAboutAndUsing(importer, db, session, true);
  }

  static void repairAboutAndUsing(
      DxlImporter importer, Database db, KeepJnxSession session, boolean createMissing) {
    if (importer == null || db == null) {
      return;
    }
    repairOne(importer, db, session, "about", db.getDesign().getAboutDocument(), createMissing);
    repairOne(importer, db, session, "using", db.getDesign().getUsingDocument(), createMissing);
  }

  private static void repairOne(
      DxlImporter importer,
      Database db,
      KeepJnxSession session,
      String type,
      Optional<? extends DesignElement> found,
      boolean createMissing) {
    try {
      if (found.isEmpty()) {
        if (!createMissing) {
          return;
        }
        String starter = DesignDefaults.classpathDxl(type).orElse(null);
        if (starter == null || starter.isBlank()) {
          return;
        }
        DesignElementImport.importOne(
            importer, db, type, DesignDxl.forNewNote(starter), session, DxlDesignPatch.Mode.UPSERT);
        return;
      }
      DxlExporter exporter = DxlExportOptions.create(db);
      String dxl = exporter.exportDocument(found.get().getDocument());
      String stripped = DesignDxl.withoutDesignerHelpComment(dxl);
      if (stripped == null || stripped.equals(dxl)) {
        return;
      }
      DesignElementImport.importOne(
          importer, db, type, stripped, session, DxlDesignPatch.Mode.REPLACE);
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      KyberLog.warn(LOG, type + " help-comment repair skipped: " + message);
    }
  }
}
