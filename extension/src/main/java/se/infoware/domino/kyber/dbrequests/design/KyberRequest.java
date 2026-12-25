package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.AsyncDominoJNXJson;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import com.hcl.domino.keep.exceptions.ErrorClassification;
import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;

/**
 * Design request that runs only against a database whose catalog category is {@code KyberEnabled}.
 * {@code KeepConfig.nsf} is the connection database for documented bootstrap calls, and is not
 * itself a Kyber database.
 */
abstract class KyberRequest extends AsyncDominoJNXJson {

  @Override
  public void accessControlCheck(KeepJnxSession session, Database db) throws KeepException {
    super.accessControlCheck(session, db);
    if (db == null) {
      return;
    }
    requireOpenedDatabase(db.getRelativeFilePath(), DesignCatalog.has(db), keepConfigBootstrap());
  }

  /**
   * True when KEEP may open {@code KeepConfig.nsf} so a missing target can be created or a catalog
   * list can run.
   */
  boolean keepConfigBootstrap() {
    return false;
  }

  /**
   * Ordinary design routes refuse {@code KeepConfig.nsf}. Bootstrap routes may open that file, then
   * authorize the real target themselves.
   */
  static void requireOpenedDatabase(
      String relativePath, boolean kyberEnabled, boolean keepConfigBootstrap) throws KeepException {
    if (relativePath != null && ImportDesign.isKeepConfig(relativePath)) {
      if (keepConfigBootstrap) {
        return;
      }
      throw new KeepExceptionWrongDataRequest("Cannot use KeepConfig.nsf");
    }
    if (!kyberEnabled) {
      throw KeepException.status("Not Kyber enabled", ErrorClassification.FORBIDDEN);
    }
  }
}
