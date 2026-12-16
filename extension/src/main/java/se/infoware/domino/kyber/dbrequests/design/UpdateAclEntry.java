package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/**
 * PUT /acl/entries/{name}?nsfPath= — create or replace one ACL entry (JSON body: level, flags,
 * roles).
 */
@MinimumAcl(AclLevel.MANAGER)
public class UpdateAclEntry extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    JsonObject in = DesignUpsert.unwrapBody(request.incoming);
    request.emit(
        DesignAcl.putEntry(request.db(), RequestParams.requireName(in), in));
  }
}
