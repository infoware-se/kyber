package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ParenSoftNameFixTest {

  @Test
  void softKeyStripsOuterParensAndCase() {
    assertEquals(ParenSoftNameFix.softKey("(Activities)"), ParenSoftNameFix.softKey("Activities"));
    assertEquals(ParenSoftNameFix.softKey("(servers)"), ParenSoftNameFix.softKey("Servers"));
    assertNotEquals(ParenSoftNameFix.softKey("(wMemo)"), ParenSoftNameFix.softKey("(Memo)"));
  }

  @Test
  void replaceTitleHeadPreservesAliases() {
    assertEquals(
        "(Activities)|DomAdminActivitiesView",
        ParenSoftNameFix.replaceTitleHead(
            "kyberparen1xabc|DomAdminActivitiesView", "kyberparen1xabc", "(Activities)"));
    assertEquals("(Notice)", ParenSoftNameFix.replaceTitleHead(null, "staging", "(Notice)"));
  }

  @Test
  void prepareBatchStagesParenAndBareViewPair() {
    JsonObject hidden =
        new JsonObject()
            .put("type", "view")
            .put("dxl", "<view name='(Activities)' alias='DomAdminActivitiesView'></view>");
    JsonObject visible =
        new JsonObject()
            .put("type", "view")
            .put("dxl", "<view name='Activities' alias='DomAdminActivities'></view>");

    List<JsonObject> out = ParenSoftNameFix.prepareBatch(List.of(hidden, visible), Map.of());
    assertEquals("(Activities)", out.get(0).getString(ParenSoftNameFix.FINAL_NAME));
    assertEquals("Activities", out.get(1).getString(ParenSoftNameFix.FINAL_NAME));
    assertNotEquals("(Activities)", DesignDxl.designName(out.get(0).getString("dxl")));
    assertNotEquals("Activities", DesignDxl.designName(out.get(1).getString("dxl")));
    assertNotEquals(
        ParenSoftNameFix.softKey(DesignDxl.designName(out.get(0).getString("dxl"))),
        ParenSoftNameFix.softKey(DesignDxl.designName(out.get(1).getString("dxl"))));
  }

  @Test
  void prepareBatchStagesWhenNsfOwnsParenSibling() {
    JsonObject incoming =
        new JsonObject()
            .put("type", "view")
            .put("dxl", "<view name='(servers)' alias='servers'></view>");
    Map<String, String> claimed = Map.of("view\0servers", "Servers");

    List<JsonObject> out = ParenSoftNameFix.prepareBatch(List.of(incoming), claimed);
    assertEquals("(servers)", out.get(0).getString(ParenSoftNameFix.FINAL_NAME));
    assertTrue(
        DesignDxl.designName(out.get(0).getString("dxl")).startsWith("kyberparen"),
        "must stage when NSF already holds a paren soft sibling");
  }

  @Test
  void prepareBatchLeavesUniqueViewsAlone() {
    JsonObject a =
        new JsonObject().put("type", "view").put("dxl", "<view name='Alpha'></view>");
    JsonObject b =
        new JsonObject().put("type", "view").put("dxl", "<view name='Beta'></view>");
    List<JsonObject> out = ParenSoftNameFix.prepareBatch(List.of(a, b), Map.of());
    assertEquals("Alpha", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("Beta", DesignDxl.designName(out.get(1).getString("dxl")));
    assertEquals(null, out.get(0).getString(ParenSoftNameFix.FINAL_NAME));
  }

  @Test
  void prepareBatchStagesParenForms() {
    JsonObject hidden =
        new JsonObject().put("type", "form").put("dxl", "<form name='(Notice)'></form>");
    JsonObject visible =
        new JsonObject().put("type", "form").put("dxl", "<form name='Notice'></form>");
    List<JsonObject> out = ParenSoftNameFix.prepareBatch(List.of(hidden, visible), Map.of());
    assertEquals("(Notice)", out.get(0).getString(ParenSoftNameFix.FINAL_NAME));
    assertEquals("Notice", out.get(1).getString(ParenSoftNameFix.FINAL_NAME));
  }

  @Test
  void prepareBatchLeavesExactDuplicateTitlesAlone() {
    JsonObject a =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='$fmMiniSwitcher'></form>");
    JsonObject b =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='$fmMiniSwitcher'></form>");
    List<JsonObject> out = ParenSoftNameFix.prepareBatch(List.of(a, b), Map.of());
    assertEquals("$fmMiniSwitcher", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("$fmMiniSwitcher", DesignDxl.designName(out.get(1).getString("dxl")));
    assertEquals(null, out.get(0).getString(ParenSoftNameFix.FINAL_NAME));
    assertEquals(null, out.get(1).getString(ParenSoftNameFix.FINAL_NAME));
  }
}
