package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.dxl.DxlImporter.DXLImportOption;
import com.hcl.domino.dxl.DxlImporter.DXLLogOption;
import com.hcl.domino.dxl.DxlImporter.XMLValidationOption;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.io.IOException;

/**
 * Shared DxlImporter settings for design element import - aligned with HCL UpdateDxl.
 *
 * <p>Empty create uses starter DXL under {@code /defaults} and optional {@code kyber.nsf}. Incoming
 * view or folder DXL that omits color attributes gets readable defaults in {@link ViewDxlFix}.
 *
 * <p>Every import removes the DXL {@code replicaid} attribute before Domino reads the payload, so
 * the target NSF keeps its own replica id. Design import does not replace database properties. Data
 * documents in a payload are ignored. ACL import replaces only the ACL, and keeps {@code -Default-}
 * and {@code LocalDomainServers}.
 */
final class DxlDesignPatch {

  enum Mode {
    /** Create only ({@link DXLImportOption#CREATE}). */
    CREATE,
    /** Replace existing only ({@link DXLImportOption#REPLACE_ELSE_IGNORE}). */
    REPLACE,
    /** Create or replace ({@link DXLImportOption#REPLACE_ELSE_CREATE}) — legacy upsert. */
    UPSERT
  }

  private DxlDesignPatch() {}

  static String importDesign(DxlImporter importer, String dxl, Database db) throws IOException {
    return importDesign(importer, dxl, db, Mode.UPSERT);
  }

  static String importDesign(DxlImporter importer, String dxl, Database db, Mode mode)
      throws IOException {
    configureCommon(importer, designOption(mode));
    importer.setReplaceDbProperties(false);
    importer.importDxl(
        DesignDxl.withClassIndex(DesignDxl.collapseCommentItems(DesignDxl.withoutReplicaId(dxl))),
        db);
    // exitOnFirstFatalError is false so Domino can continue; still fail the note when the
    // importer logged an error (otherwise callers only see "missing after import" at sign).
    return requireCleanImportLog(importer, "DXL import logged an error");
  }

  /** Import DXL that may carry database-level properties (e.g. root {@code <database>}). */
  static String importWithDbProperties(DxlImporter importer, String dxl, Database db)
      throws IOException {
    return importWithDbProperties(importer, dxl, db, Mode.UPSERT);
  }

  static String importWithDbProperties(DxlImporter importer, String dxl, Database db, Mode mode)
      throws IOException {
    configureCommon(importer, designOption(mode));
    importer.setReplaceDbProperties(true);
    importer.importDxl(DesignDxl.collapseCommentItems(DesignDxl.withoutReplicaId(dxl)), db);
    return requireCleanImportLog(importer, "DXL import logged an error");
  }

  /** Updates database launch settings. Design notes, documents, and the ACL stay as they are. */
  static String importLaunchSettings(DxlImporter importer, String dxl, Database db)
      throws IOException {
    importer.setExitOnFirstFatalError(false);
    importer.setDesignImportOption(DXLImportOption.IGNORE);
    importer.setDocumentsImportOption(DXLImportOption.IGNORE);
    importer.setACLImportOption(DXLImportOption.IGNORE);
    importer.setReplaceDbProperties(true);
    importer.setReplicaRequiredForReplaceOrUpdate(false);
    importer.setInputValidationOption(XMLValidationOption.NEVER);
    importer.importDxl(DesignDxl.withoutReplicaId(dxl), db);
    return requireCleanImportLog(importer, "DXL import logged an error");
  }

  /**
   * Replace the workspace icon note. The payload is the note's own DXL, with its launch settings
   * still in place. Design and document options both replace, because Domino may class the note
   * either way. The ACL and database properties stay.
   */
  static String importIconNote(DxlImporter importer, String dxl, Database db) throws IOException {
    importer.setExitOnFirstFatalError(false);
    importer.setDesignImportOption(DXLImportOption.REPLACE_ELSE_CREATE);
    importer.setDocumentsImportOption(DXLImportOption.REPLACE_ELSE_CREATE);
    importer.setACLImportOption(DXLImportOption.IGNORE);
    importer.setReplaceDbProperties(false);
    importer.setUnknownTokenLogOption(DXLLogOption.WARNING);
    importer.setReplicaRequiredForReplaceOrUpdate(false);
    importer.setInputValidationOption(XMLValidationOption.NEVER);
    importer.importDxl(DesignDxl.withoutReplicaId(dxl), db);
    if (importer.importErrorWasLogged()) {
      throw new IOException("Workspace icon was not updated");
    }
    return importer.getResultLog();
  }

  /**
   * Import root {@code <acl>} DXL. Design notes stay ignored; only the ACL is replaced. {@code
   * -Default-} and {@code LocalDomainServers} must still be in the payload, or nothing is written.
   */
  static String importAcl(DxlImporter importer, String dxl, Database db)
      throws IOException, KeepExceptionWrongDataRequest {
    // Template ACL exports may omit protected entries; inject before the strict check.
    dxl = DesignDxl.ensureProtectedAclEntries(dxl);
    DesignDxl.requireProtectedAclEntries(dxl);
    importer.setExitOnFirstFatalError(false);
    importer.setDesignImportOption(DXLImportOption.IGNORE);
    importer.setDocumentsImportOption(DXLImportOption.IGNORE);
    importer.setACLImportOption(DXLImportOption.REPLACE_ELSE_CREATE);
    importer.setReplaceDbProperties(false);
    importer.setUnknownTokenLogOption(DXLLogOption.WARNING);
    importer.setReplicaRequiredForReplaceOrUpdate(false);
    importer.setInputValidationOption(XMLValidationOption.NEVER);
    importer.importDxl(DesignDxl.wrapAclForImport(DesignDxl.withoutReplicaId(dxl)), db);
    requireCleanImportLog(importer, "ACL DXL import logged an error");
    try {
      DesignAcl.replaceFromDxl(db, dxl);
    } catch (KeepExceptionWrongDataRequest e) {
      throw e;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new IOException("ACL replace failed: " + message, e);
    }
    return importer.getResultLog();
  }

  /**
   * Fail the write when the native importer logged an error. {@code exitOnFirstFatalError} stays
   * false so Domino can finish the log; callers still see that log instead of a success status.
   */
  static String requireCleanImportLog(DxlImporter importer, String fallback) throws IOException {
    return requireCleanImportLog(
        importer.importErrorWasLogged(), importer.getResultLog(), fallback);
  }

  static String requireCleanImportLog(boolean errorLogged, String log, String fallback)
      throws IOException {
    if (!errorLogged) {
      return log;
    }
    throw new IOException(log == null || log.isBlank() ? fallback : log.trim());
  }

  private static DXLImportOption designOption(Mode mode) {
    if (mode == null) {
      return DXLImportOption.REPLACE_ELSE_CREATE;
    }
    return switch (mode) {
      case CREATE -> DXLImportOption.CREATE;
      case REPLACE -> DXLImportOption.REPLACE_ELSE_IGNORE;
      case UPSERT -> DXLImportOption.REPLACE_ELSE_CREATE;
    };
  }

  private static void configureCommon(DxlImporter importer, DXLImportOption designOption) {
    importer.setExitOnFirstFatalError(false);
    importer.setDesignImportOption(designOption);
    importer.setDocumentsImportOption(DXLImportOption.IGNORE);
    importer.setACLImportOption(DXLImportOption.IGNORE);
    importer.setUnknownTokenLogOption(DXLLogOption.WARNING);
    importer.setReplicaRequiredForReplaceOrUpdate(false);
    importer.setInputValidationOption(XMLValidationOption.NEVER);
  }
}
