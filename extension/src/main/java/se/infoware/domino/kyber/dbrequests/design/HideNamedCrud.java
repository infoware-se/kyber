package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import io.vertx.core.json.JsonObject;

/** Path GET/DELETE for types that can keep same-title Notes/Web/Mobile hide siblings. */
final class HideNamedCrud {

  private HideNamedCrud() {}

  static void get(DbRequestParameters<JsonObject> request, String type) throws Exception {
    String name = RequestParams.requireName(request.incoming);
    refuseDbIcon(type, name);
    Database db = request.db();
    DesignElement el =
        HideSiblings.require(db, type, name, RequestParams.optionalHide(request.incoming), null);
    String dxl =
        DesignElementLookup.repairExportedDxl(
            db, type, name, DxlExportOptions.create(db).exportDocument(el.getDocument()));
    dxl = SignatureDxlFix.restoreExportedDxl(el.getDocument(), dxl);
    request.emit(DesignPayload.note(name, dxl));
  }

  static void delete(DbRequestParameters<JsonObject> request, String type) throws Exception {
    String name = RequestParams.requireName(request.incoming);
    refuseDbIcon(type, name);
    Database db = request.db();
    DesignAccess.requireDeleteDocuments(request.session(), db);
    DesignElement el =
        HideSiblings.require(db, type, name, RequestParams.optionalHide(request.incoming), null);
    el.delete();
    request.emit(new JsonObject().put("success", true).put("name", name));
  }

  private static void refuseDbIcon(String type, String name) throws Exception {
    if ("image".equals(type)) {
      DesignElementLookup.normalizeImageNameCheck(name);
    }
  }
}
