package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AliasCollisionFixTest {

  @Test
  void withAliasSetsAndClearsRootAttribute() {
    String dxl =
        "<?xml version='1.0'?><frameset name='MainFrameset Notes' alias='MainFrameset'></frameset>";
    String renamed = DesignDxl.withAlias(dxl, "MainFrameset Notes");
    assertEquals("MainFrameset Notes", DesignDxl.rootAlias(renamed));
    assertTrue(renamed.contains("name='MainFrameset Notes'"));
    String cleared = DesignDxl.withAlias(renamed, "");
    assertEquals(null, DesignDxl.rootAlias(cleared));
    assertTrue(!cleared.contains("alias="));
  }

  @Test
  void prepareBatchUniquifiesSharedAliasKeepingOneOriginal() {
    JsonObject notes =
        new JsonObject()
            .put("type", "frameset")
            .put("name", "MainFrameset Notes")
            .put(
                "dxl",
                "<frameset name='MainFrameset Notes' alias='MainFrameset'></frameset>");
    JsonObject web =
        new JsonObject()
            .put("type", "frameset")
            .put("name", "MainFramesetWeb")
            .put(
                "dxl",
                "<frameset name='MainFramesetWeb' alias='MainFrameset'></frameset>");
    JsonObject border =
        new JsonObject()
            .put("type", "frameset")
            .put("name", "BorderFrame")
            .put("dxl", "<frameset name='BorderFrame' alias='BorderFrame'></frameset>");

    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(notes, web, border));
    assertEquals(3, out.size());
    assertEquals("MainFrameset", DesignDxl.rootAlias(out.get(0).getString("dxl")));
    assertEquals("MainFramesetWeb", DesignDxl.rootAlias(out.get(1).getString("dxl")));
    assertEquals("BorderFrame", DesignDxl.rootAlias(out.get(2).getString("dxl")));
    assertNotEquals(
        DesignDxl.rootAlias(out.get(0).getString("dxl")),
        DesignDxl.rootAlias(out.get(1).getString("dxl")));
  }

  @Test
  void prepareBatchLeavesUniqueAliasesAlone() {
    JsonObject a =
        new JsonObject()
            .put("type", "frameset")
            .put("dxl", "<frameset name='A' alias='AliasA'></frameset>");
    JsonObject b =
        new JsonObject()
            .put("type", "frameset")
            .put("dxl", "<frameset name='B' alias='AliasB'></frameset>");
    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(a, b));
    assertEquals("AliasA", DesignDxl.rootAlias(out.get(0).getString("dxl")));
    assertEquals("AliasB", DesignDxl.rootAlias(out.get(1).getString("dxl")));
  }

  @Test
  void prepareBatchUniquifiesSharedPipeTokenNotOnlyFirst() {
    // Domino matches any alias token; first-token-only grouping misses this pair.
    JsonObject multi =
        new JsonObject()
            .put("type", "form")
            .put(
                "dxl",
                "<form name='(wNonDelivery Report)' alias='DeliveryReport|NonDelivery Report'></form>");
    JsonObject single =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='(NonDelivery Report)' alias='NonDelivery Report'></form>");

    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(multi, single));
    List<String> multiTokens = DesignDxl.rootAliasTokens(out.get(0).getString("dxl"));
    List<String> singleTokens = DesignDxl.rootAliasTokens(out.get(1).getString("dxl"));
    assertFalse(
        multiTokens.stream().anyMatch(t -> t.equalsIgnoreCase("NonDelivery Report"))
            && singleTokens.stream().anyMatch(t -> t.equalsIgnoreCase("NonDelivery Report")),
        "both notes must not keep the shared NonDelivery Report token");
    assertTrue(
        multiTokens.contains("DeliveryReport")
            || multiTokens.stream().anyMatch(t -> t.equalsIgnoreCase("(wNonDelivery Report)")),
        "non-colliding DeliveryReport (or name fallback) should remain on the multi-alias form");
  }

  @Test
  void prepareBatchStripsAliasClaimedByPriorChunkInNsf() {
    JsonObject web =
        new JsonObject()
            .put("type", "frameset")
            .put("name", "WebInteriorCalendarFS")
            .put(
                "dxl",
                "<frameset name='WebInteriorCalendarFS' alias='CalendarFS'></frameset>");
    Map<String, String> claimed = Map.of("frameset\0calendarfs", "CalendarFS");

    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(web), claimed);
    assertEquals(
        "WebInteriorCalendarFS",
        DesignDxl.rootAlias(out.get(0).getString("dxl")),
        "later chunk must not keep an alias already owned by an earlier NSF note");
  }

  @Test
  void prepareBatchStripsAliasWhenAnotherBatchNameOwnsToken() {
    JsonObject named =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='Reply'></form>");
    JsonObject aliased =
        new JsonObject()
            .put("type", "form")
            .put(
                "dxl",
                "<form name='(wReply With History)' alias='ReplyWithHistory|Reply with History|Reply'></form>");

    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(named, aliased));
    List<String> tokens = DesignDxl.rootAliasTokens(out.get(1).getString("dxl"));
    assertFalse(
        tokens.stream().anyMatch(t -> t.equalsIgnoreCase("Reply")),
        "alias Reply must not collide with form name Reply");
    assertTrue(tokens.stream().anyMatch(t -> t.equalsIgnoreCase("ReplyWithHistory")));
  }

  @Test
  void rootAliasTokensSplitsPipeSeparatedAttribute() {
    String dxl = "<form name='(wMemo)' alias='AlternateMemo|Memo'></form>";
    assertEquals(List.of("AlternateMemo", "Memo"), DesignDxl.rootAliasTokens(dxl));
    assertEquals("AlternateMemo", DesignDxl.rootAlias(dxl));
  }

  @Test
  void prepareBatchDoesNotReintroduceNameAsAliasWhenNameWasTheCollision() {
    // Hide-variant pairs often share name == alias; fallback-to-name would re-collide.
    JsonObject a =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='$fmMiniSwitcher' alias='$fmMiniSwitcher' hide='web mobile'></form>");
    JsonObject b =
        new JsonObject()
            .put("type", "form")
            .put(
                "dxl",
                "<form name='$fmMiniSwitcher' alias='$fmMiniSwitcher' hide='notes mobile'></form>");

    List<JsonObject> out = AliasCollisionFix.prepareBatch(List.of(a, b));
    String aliasA = DesignDxl.rootAlias(out.get(0).getString("dxl"));
    String aliasB = DesignDxl.rootAlias(out.get(1).getString("dxl"));
    assertTrue(
        (aliasA == null) ^ (aliasB == null),
        "exactly one note should keep the shared alias token");
    assertTrue(
        aliasA == null || aliasA.equals("$fmMiniSwitcher"),
        "kept alias must be the original token");
    assertTrue(
        aliasB == null || aliasB.equals("$fmMiniSwitcher"),
        "kept alias must be the original token");
  }
}
