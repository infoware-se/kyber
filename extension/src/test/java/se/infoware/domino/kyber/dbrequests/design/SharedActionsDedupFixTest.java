package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Compatibility coverage for the thin {@link SharedActionsDedupFix} delegate. */
class SharedActionsDedupFixTest {

  @Test
  void prepareBatchKeepsRichestActionsWhenDuplicateTitle() {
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

    @SuppressWarnings("deprecation")
    List<JsonObject> out = SharedActionsDedupFix.prepareBatch(List.of(empty, other, full));
    assertEquals(2, out.size());
    assertEquals("form", out.get(0).getString("type"));
    assertEquals("sharedactions", out.get(1).getString("type"));
    assertTrue(out.get(1).getString("dxl").contains("title='A'"));
    assertEquals(2, SharedActionsDedupFix.actionCount(out.get(1).getString("dxl")));
  }

  @Test
  void prepareBatchLeavesSingleSharedActionsAlone() {
    JsonObject empty =
        new JsonObject()
            .put("type", "sharedactions")
            .put("dxl", "<sharedactions></sharedactions>");
    @SuppressWarnings("deprecation")
    List<JsonObject> out = SharedActionsDedupFix.prepareBatch(List.of(empty));
    assertEquals(1, out.size());
  }
}
