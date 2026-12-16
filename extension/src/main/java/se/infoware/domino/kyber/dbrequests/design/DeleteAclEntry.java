package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** DELETE /acl/entries/{name}?nsfPath= — refuses -Default- / LocalDomainServers. */
@MinimumAcl(AclLevel.MANAGER)
public class DeleteAclEntry extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.deleteEntry(request.db(), RequestParams.requireName(request.incoming)));
  }
}
