package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/** Export one file resource as DXL - GET /fileresources/{name}?nsfPath= */
@MinimumAcl(AclLevel.DESIGNER)
public class GetFileResource extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    String name = RequestParams.requireName(request.incoming);
    Database db = request.db();
    String dxl =
        DesignElementLookup.exportDxl(db, "fileresource", name)
            .orElseThrow(() -> new KeepExceptionNotFound("FileResource not found: " + name));
    request.emit(DesignPayload.note(name, dxl));
  }
}
