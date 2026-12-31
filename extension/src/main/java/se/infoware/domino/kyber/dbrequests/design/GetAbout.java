package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;
import java.util.Optional;

/** Export the About Document as DXL - GET /about?nsfPath= */
@MinimumAcl(AclLevel.DESIGNER)
public class GetAbout extends KyberRequest {

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    Database db = request.db();
    HelpCommentFix.repairAboutAndUsing(
        request.session().getDxlImporter(), db, request.session(), false);
    Optional<AboutDocument> opt = db.getDesign().getAboutDocument();
    if (opt.isEmpty()) {
      throw new KeepExceptionNotFound("AboutDocument not found");
    }
    AboutDocument el = opt.get();
    DxlExporter exporter = DxlExportOptions.create(db);
    String dxl = exporter.exportDocument(el.getDocument());
    request.emit(DesignPayload.note(null, dxl).put("type", "helpaboutdocument"));
  }
}
