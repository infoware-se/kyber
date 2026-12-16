package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** GET /acl/entries?nsfPath= — list structured ACL entries. */
@MinimumAcl(AclLevel.DESIGNER)
public class ListAclEntries extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    request.emit(DesignAcl.listEntries(request.db()));
  }
}
