package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** GET /acl/entries/{name}?nsfPath= — one structured ACL entry. */
@MinimumAcl(AclLevel.DESIGNER)
public class GetAclEntry extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.getEntry(request.db(), RequestParams.requireName(request.incoming)));
  }
}
