package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.AsyncDominoJNXJson;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** Delete one shared column - DELETE /sharedcolumns/{name}?nsfPath= */
@MinimumAcl(AclLevel.DESIGNER)
public class DeleteSharedColumn extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    HideNamedCrud.delete(request, "sharedcolumn");
  }
}
