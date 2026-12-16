package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** GET /acl/roles/{name}?nsfPath= — one ACL role. */
@MinimumAcl(AclLevel.DESIGNER)
public class GetAclRole extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.getRole(request.db(), RequestParams.requireName(request.incoming)));
  }
}
