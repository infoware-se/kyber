package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** DELETE /acl/roles/{name}?nsfPath= — refuses when still assigned on an entry. */
@MinimumAcl(AclLevel.MANAGER)
public class DeleteAclRole extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.deleteRole(request.db(), RequestParams.requireName(request.incoming)));
  }
}
