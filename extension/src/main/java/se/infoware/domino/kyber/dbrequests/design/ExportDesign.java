package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.AsyncDominoJNXJson;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * Design export. GET /export?nsfPath=
 *
 * <p>Optional {@code keysOnly=true} returns type/name rows without DXL (fast presence inventory).
 *
 * <p>Requires Designer on the target NSF. Data documents and agent run data are not part of the
 * export.
 */
@MinimumAcl(AclLevel.DESIGNER)
public class ExportDesign extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    Database db = request.db();
    String nsfPath = request.incoming.getString("nsfPath", "");
    boolean keysOnly = truthy(request.incoming.getValue("keysOnly"));
    if (keysOnly) {
      request.emit(
          ReplicaIds.put(new JsonObject().put("nsfPath", nsfPath), db)
              .put("elements", DesignElementExport.exportKeys(db))
              .put("keysOnly", true)
              .put("skipped", new JsonArray()));
      return;
    }
    JsonArray skipped = new JsonArray();
    request.emit(
        ReplicaIds.put(new JsonObject().put("nsfPath", nsfPath), db)
            .put("elements", DesignElementExport.exportAll(db, skipped))
            .put("skipped", skipped));
  }

  private static boolean truthy(Object value) {
    if (value == null) {
      return false;
    }
    if (value instanceof Boolean b) {
      return b;
    }
    return Boolean.parseBoolean(String.valueOf(value).trim());
  }
}
