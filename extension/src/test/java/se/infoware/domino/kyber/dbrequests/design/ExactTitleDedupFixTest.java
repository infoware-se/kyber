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

    ExactTitleDedupFix.Result result =
        ExactTitleDedupFix.prepare(List.of(empty, other, full));
    assertEquals(2, result.elements.size());
    assertEquals("form", result.elements.get(0).getString("type"));
    assertEquals("sharedactions", result.elements.get(1).getString("type"));
    assertTrue(result.elements.get(1).getString("dxl").contains("title='A'"));
    assertEquals(2, ExactTitleDedupFix.actionCount(result.elements.get(1).getString("dxl")));
    assertEquals(1, result.deduped.size());
    assertEquals("empty_shell", result.deduped.get(0).getString("reason"));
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
  void keepsRichestDbIconWhenEmptyShellSharesTitle() {
    JsonObject empty =
        new JsonObject()
            .put("type", "dbicon")
            .put("dxl", "<imageresource name='$DBIcon'></imageresource>");
    JsonObject full =
        new JsonObject()
            .put("type", "dbicon")
            .put("dxl", "<imageresource name='$DBIcon'><png>aaa</png></imageresource>");
    ExactTitleDedupFix.Result result = ExactTitleDedupFix.prepare(List.of(empty, full));
    assertEquals(1, result.elements.size());
    assertTrue(result.elements.get(0).getString("dxl").contains("png"));
  }

  @Test
  void keepsBothNonEmptySameTitleEvenIfOneRicher() {
    JsonObject lean =
        new JsonObject()
            .put("type", "agent")
            .put("name", "wmrGetReplicaID")
            .put("dxl", "<agent name='wmrGetReplicaID'><code><formula>1</formula></code></agent>");
    JsonObject rich =
        new JsonObject()
            .put("type", "agent")
            .put("name", "wmrGetReplicaID")
            .put(
                "dxl",
                "<agent name='wmrGetReplicaID'><code><formula>1</formula></code>"
                    + "<code event='options'><formula>2</formula></code></agent>");

    ExactTitleDedupFix.Result result = ExactTitleDedupFix.prepare(List.of(lean, rich));
    assertEquals(2, result.elements.size());
    assertTrue(result.deduped.isEmpty());
  }

  @Test
  void keepsLanguageVariantsEvenIfOneEmptyLooking() {
    JsonObject en =
        new JsonObject()
            .put("type", "agent")
            .put("name", "AutoLogin")
            .put(
                "dxl",
                "<agent name='AutoLogin'><item name='$LANGUAGE'><text>en</text></item>"
                    + "<code><formula>@True</formula></code></agent>");
    JsonObject ar =
        new JsonObject()
            .put("type", "agent")
            .put("name", "AutoLogin")
            .put(
                "dxl",
                "<agent name='AutoLogin'><item name='$LANGUAGE'><text>ar</text></item>"
                    + "<code><formula>@True</formula></code></agent>");

    ExactTitleDedupFix.Result result = ExactTitleDedupFix.prepare(List.of(en, ar));
    assertEquals(2, result.elements.size());
    assertTrue(result.deduped.isEmpty());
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

  @Test
  void languageKeyReadsItem() {
    assertEquals(
        "en",
        ExactTitleDedupFix.languageKey(
            "<agent><item name='$LANGUAGE'><text>EN</text></item></agent>"));
    assertEquals("", ExactTitleDedupFix.languageKey("<agent/>"));
  }

  @Test
  void languageKeyReadsRootLanguageAttribute() {
    assertEquals(
        "en",
        ExactTitleDedupFix.languageKey(
            "<sharedactions language='en' hide='v3 v4strict'></sharedactions>"));
    assertEquals(
        "",
        ExactTitleDedupFix.languageKey("<sharedactions hide='v3 v4strict'></sharedactions>"));
  }

  @Test
  void keepsSharedActionsWhenRootLanguageDiffersEvenIfOneEmpty() {
    JsonObject empty =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put("dxl", "<sharedactions hide='v3 v4strict'></sharedactions>");
    JsonObject english =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put(
                "dxl",
                "<sharedactions language='en' maxid='2'>"
                    + "<action id='1' title='A'/>"
                    + "</sharedactions>");
    ExactTitleDedupFix.Result result = ExactTitleDedupFix.prepare(List.of(empty, english));
    assertEquals(2, result.elements.size());
    assertTrue(result.deduped.isEmpty());
  }
}
