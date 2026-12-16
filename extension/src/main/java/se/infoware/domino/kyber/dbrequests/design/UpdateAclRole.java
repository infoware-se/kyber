package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** PUT /acl/roles/{name}?nsfPath= — create ACL role (idempotent). */
@MinimumAcl(AclLevel.MANAGER)
public class UpdateAclRole extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.putRole(request.db(), RequestParams.requireName(request.incoming)));
  }
}
