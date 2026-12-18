package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExactTitleDedupFixTest {

  @Test
  void keepsRichestSharedActionsWhenDuplicateTitle() {
    JsonObject empty =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put("dxl", "<sharedactions hide='v3 v4strict'></sharedactions>");
    JsonObject full =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put(
                "dxl",
                "<sharedactions maxid='2'>"
                    + "<action id='1' title='A'/><action id='2' title='B'/>"
                    + "</sharedactions>");
    JsonObject other =
        new JsonObject().put("type", "form").put("name", "X").put("dxl", "<form name='X'/>");

    List<JsonObject> out = ExactTitleDedupFix.prepareBatch(List.of(empty, other, full));
    assertEquals(2, out.size());
    assertEquals("form", out.get(0).getString("type"));
    assertEquals("sharedactions", out.get(1).getString("type"));
    assertTrue(out.get(1).getString("dxl").contains("title='A'"));
    assertEquals(2, ExactTitleDedupFix.actionCount(out.get(1).getString("dxl")));
  }

  @Test
  void keepsRichestFormWhenEmptyShellSharesTitle() {
    JsonObject empty =
        new JsonObject()
            .put("type", "form")
            .put("name", "Log")
            .put("dxl", "<form name='Log'></form>");
    JsonObject full =
        new JsonObject()
            .put("type", "form")
            .put("name", "Log")
            .put(
                "dxl",
                "<form name='Log'><body><field name='f1' type='text'/></body></form>");

    List<JsonObject> out = ExactTitleDedupFix.prepareBatch(List.of(empty, full));
    assertEquals(1, out.size());
    assertTrue(out.get(0).getString("dxl").contains("field"));
    assertEquals(2, ExactTitleDedupFix.contentScore("form", out.get(0).getString("dxl")));
  }

  @Test
  void leavesHideClientVariantsAlone() {
    JsonObject notes =
        new JsonObject()
            .put("type", "form")
            .put("name", "Memo")
            .put("dxl", "<form name='Memo' hide='web mobile'><body><p/></body></form>");
    JsonObject web =
        new JsonObject()
            .put("type", "form")
            .put("name", "Memo")
            .put("dxl", "<form name='Memo' hide='notes mobile'><body><p/><p/></body></form>");

    List<JsonObject> out = ExactTitleDedupFix.prepareBatch(List.of(notes, web));
    assertEquals(2, out.size());
  }

  @Test
  void leavesSingleAlone() {
    JsonObject empty =
        new JsonObject()
            .put("type", "sharedactions")
            .put("dxl", "<sharedactions></sharedactions>");
    List<JsonObject> out = ExactTitleDedupFix.prepareBatch(List.of(empty));
    assertEquals(1, out.size());
  }
}
