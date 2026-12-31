package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** Export one style sheet as DXL - GET /stylesheets/{name}?nsfPath= */
@MinimumAcl(AclLevel.DESIGNER)
public class GetStyleSheet extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    String name = RequestParams.requireName(request.incoming);
    Database db = request.db();
    String dxl =
        DesignElementLookup.exportDxl(db, "stylesheet", name)
            .orElseThrow(() -> new KeepExceptionNotFound("StyleSheet not found: " + name));
    request.emit(DesignPayload.note(name, dxl));
  }
}
