package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.AsyncDominoJNXJson;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** Delete one WebContent file - DELETE /webcontent/{name}?nsfPath= */
@MinimumAcl(AclLevel.DESIGNER)
public class DeleteWebContent extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    String name = RequestParams.requireName(request.incoming);
    WebContent.requireOutsideWebInf(name);
    Database db = request.db();
    DesignAccess.requireDeleteDocuments(request.session(), db);
    ResidualDesign.delete(db, "webcontent", name);
    request.emit(new JsonObject().put("success", true).put("name", name));
  }
}
