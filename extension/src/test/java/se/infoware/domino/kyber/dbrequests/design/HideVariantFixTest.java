package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HideVariantFixTest {

  @Test
  void hideFinalNameMarkerIsDistinctFromImageSoftName() {
    // Shared key let ImageSoftNameFix.finalizeIfStaged rename hide staging images away.
    assertTrue(!HideVariantFix.FINAL_NAME.equals(ImageSoftNameFix.FINAL_NAME));
  }

  @Test
  void hideKeyNormalizesWhitespaceAndCase() {
    assertEquals(
        "web mobile",
        HideVariantFix.hideKey("<form name='A' hide='Web  Mobile'></form>"));
    assertEquals("notes", HideVariantFix.hideKey("<frameset name='A' hide='NOTES'></frameset>"));
    assertEquals("", HideVariantFix.hideKey("<page name='A'></page>"));
  }

  @Test
  void prepareBatchKeepsFirstAndStagesRest() {
    JsonObject web =
        new JsonObject()
            .put("type", "form")
            .put(
                "dxl",
                "<form name='$fmMiniSwitcher' alias='$fmMiniSwitcher' hide='web mobile'></form>");
    JsonObject notes =
        new JsonObject()
            .put("type", "form")
            .put(
                "dxl",
                "<form name='$fmMiniSwitcher' alias='$fmMiniSwitcher' hide='notes mobile'></form>");

    List<JsonObject> out = HideVariantFix.prepareBatch(List.of(web, notes), Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertEquals("$fmMiniSwitcher", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("$fmMiniSwitcher", out.get(1).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kyberhide"));
    assertNull(DesignDxl.rootAlias(out.get(1).getString("dxl")));
    assertEquals("$fmMiniSwitcher", out.get(1).getString(HideVariantFix.FINAL_ALIAS));
  }

  @Test
  void prepareBatchStagesFramesetAndPageSeconds() {
    JsonObject fsWeb =
        new JsonObject()
            .put("type", "frameset")
            .put("dxl", "<frameset name='$fsTop' hide='web'><frame/></frameset>");
    JsonObject fsNotes =
        new JsonObject()
            .put("type", "frameset")
            .put("dxl", "<frameset name='$fsTop' hide='notes'><frame/></frameset>");
    JsonObject pgWeb =
        new JsonObject()
            .put("type", "page")
            .put("dxl", "<page name='$pgBridge' hide='web mobile'></page>");
    JsonObject pgNotes =
        new JsonObject()
            .put("type", "page")
            .put("dxl", "<page name='$pgBridge' hide='notes mobile'></page>");

    List<JsonObject> out =
        HideVariantFix.prepareBatch(List.of(fsWeb, fsNotes, pgWeb, pgNotes), Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kyberhide"));
    assertNull(out.get(2).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(3).getString("dxl")).startsWith("kyberhide"));
  }

  @Test
  void prepareBatchLeavesSameHideExactDupsAlone() {
    JsonObject a =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='Dup' hide='web'></form>");
    JsonObject b =
        new JsonObject()
            .put("type", "form")
            .put("dxl", "<form name='Dup' hide='web'></form>");
    List<JsonObject> out = HideVariantFix.prepareBatch(List.of(a, b), Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertEquals("Dup", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("Dup", DesignDxl.designName(out.get(1).getString("dxl")));
  }

  @Test
  void supportsNamedClassicTypesNotSingletons() {
    assertTrue(HideVariantFix.supportsType("view"));
    assertTrue(HideVariantFix.supportsType("agent"));
    assertTrue(HideVariantFix.supportsType("subform"));
    assertTrue(HideVariantFix.supportsType("Form"));
    assertTrue(!HideVariantFix.supportsType("acl"));
    assertTrue(!HideVariantFix.supportsType("about"));
  }

  @Test
  void prepareBatchStagesImageHidePair() {
    JsonObject notes =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='$PlusMinus.gif' hide='web'><gif>aa</gif></imageresource>");
    JsonObject web =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='$PlusMinus.gif' hide='notes'><gif>bb</gif></imageresource>");
    List<JsonObject> imaged = ImageSoftNameFix.prepareBatch(List.of(notes, web), Map.of());
    List<JsonObject> out = HideVariantFix.prepareBatch(imaged, Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertEquals("$PlusMinus.gif", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("$PlusMinus.gif", out.get(1).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kyberhide"));
  }

  @Test
  void prepareBatchStagesViewHidePair() {
    JsonObject notes =
        new JsonObject()
            .put("type", "view")
            .put("dxl", "<view name='All' hide='web mobile'><column/></view>");
    JsonObject web =
        new JsonObject()
            .put("type", "view")
            .put("dxl", "<view name='All' hide='notes mobile'><column/></view>");
    List<JsonObject> out = HideVariantFix.prepareBatch(List.of(notes, web), Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertEquals("All", out.get(1).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kyberhide"));
  }

  @Test
  void prepareBatchLeavesWhenNsfOwnsSameHide() {
    JsonObject incoming =
        new JsonObject()
            .put("type", "page")
            .put("dxl", "<page name='$pgBridge' hide='web mobile'></page>");
    Map<String, Set<String>> claimed = Map.of("page\0$pgBridge", Set.of("web mobile"));

    List<JsonObject> out = HideVariantFix.prepareBatch(List.of(incoming), claimed);
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertEquals("$pgBridge", DesignDxl.designName(out.get(0).getString("dxl")));
  }

  @Test
  void hideFromFlagsMatchesDxlClientTokens() {
    assertEquals("web mobile", HideClient.hideFromFlags("w1"));
    assertEquals(
        HideVariantFix.hideKey("<page name='A' hide='web mobile'></page>"),
        HideClient.hideFromFlags("w1"));
  }

  @Test
  void prepareBatchStagesWhenNsfOwnsOtherHide() {
    JsonObject incoming =
        new JsonObject()
            .put("type", "page")
            .put("dxl", "<page name='$pgBridge' hide='notes mobile'></page>");
    Map<String, Set<String>> claimed = Map.of("page\0$pgBridge", Set.of("web mobile"));

    List<JsonObject> out = HideVariantFix.prepareBatch(List.of(incoming), claimed);
    assertEquals("$pgBridge", out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(0).getString("dxl")).startsWith("kyberhide"));
  }

  @Test
  void prepareBatchStagesRealDircat5MiniSwitcherAfterAliasFix() throws Exception {
    String web = readResource("hidevariant/mini0.dxl");
    String notes = readResource("hidevariant/mini1.dxl");
    assertTrue(HideVariantFix.hideKey(web).contains("web"));
    assertTrue(HideVariantFix.hideKey(notes).contains("notes"));
    JsonObject a = new JsonObject().put("type", "form").put("name", "$fmMiniSwitcher").put("dxl", web);
    JsonObject b =
        new JsonObject().put("type", "form").put("name", "$fmMiniSwitcher").put("dxl", notes);
    List<JsonObject> aliased = AliasCollisionFix.prepareBatch(List.of(a, b), Map.of());
    List<JsonObject> out = HideVariantFix.prepareBatch(aliased, Map.of());
    assertNull(out.get(0).getString(HideVariantFix.FINAL_NAME));
    assertNotNull(out.get(1).getString(HideVariantFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kyberhide"));
  }

  private static String readResource(String path) throws Exception {
    try (var in =
        Objects.requireNonNull(
            HideVariantFixTest.class.getClassLoader().getResourceAsStream(path), path)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
