package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.XPage;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.logging.Logger;
import se.infoware.domino.kyber.KyberLog;

/** POST /compile?nsfPath= — Recompile All LotusScript equivalent. */
@MinimumAcl(AclLevel.DESIGNER)
public class CompileDesign extends KyberRequest {

  private static final Logger LOG = KyberLog.of(CompileDesign.class);

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    JsonObject result = DesignLotusScriptCompile.compileAll(request.db());
    result.put("xpages", uncompiledXPages(request.db()));
    JsonArray errors = result.getJsonArray("errors");
    boolean ok = errors == null || errors.isEmpty();
    result.put("success", ok);
    if (ok) {
      KyberLog.info(LOG, "compile ok nsf=" + KyberLog.nsf(request.db()));
    } else {
      KyberLog.warn(
          LOG, "compile failed nsf=" + KyberLog.nsf(request.db()) + " errors=" + errors.size());
    }
    request.emit(result);
  }

  /**
   * XPages and custom controls whose compiled classes are missing. {@code POST /compile} does not
   * rebuild those classes; the list makes the missing Designer compile visible.
   */
  static JsonArray uncompiledXPages(Database db) {
    JsonArray missing = new JsonArray();
    if (db == null) {
      return missing;
    }
    db.getDesign()
        .getXPages()
        .forEach(page -> addIfUncompiled(missing, "xpage", pageName(page), page.getDocument()));
    for (CustomControls.Entry control : CustomControls.list(db)) {
      addIfUncompiled(missing, "customcontrol", control.name(), control.document());
    }
    return missing;
  }

  private static void addIfUncompiled(JsonArray missing, String type, String name, Document doc) {
    if (doc == null || name == null || name.isBlank()) {
      return;
    }
    try {
      if (doc.hasItem("$ClassData0")) {
        return;
      }
    } catch (Exception e) {
      return;
    }
    missing.add(
        new JsonObject()
            .put("type", type)
            .put("name", name)
            .put("compiled", false)
            .put(
                "message",
                "Compiled classes are missing. Designer Project > Clean recreates them."));
  }

  private static String pageName(XPage page) {
    if (page == null) {
      return null;
    }
    try {
      return page.getTitle();
    } catch (Exception e) {
      return null;
    }
  }
}
