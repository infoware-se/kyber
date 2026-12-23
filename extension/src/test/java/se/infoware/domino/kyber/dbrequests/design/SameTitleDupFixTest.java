package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SameTitleDupFixTest {

  @Test
  void prepareBatchKeepsFirstAndStagesRest() {
    JsonObject a =
        new JsonObject()
            .put("type", "agent")
            .put("dxl", "<agent name='Edit Configuration'><noteinfo/></agent>");
    JsonObject b =
        new JsonObject()
            .put("type", "agent")
            .put("dxl", "<agent name='Edit Configuration'><trigger/></agent>");
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(a, b), Map.of());
    assertNull(out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("Edit Configuration", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("Edit Configuration", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(1).getString("dxl")).startsWith("kybersame"));
  }

  @Test
  void prepareBatchStagesSharedActionsAndClasspathCopies() {
    JsonObject actionsEn =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put(
                "dxl",
                "<sharedactions name='$ACTIONS'><item"
                    + " name='$LANGUAGE'><text>en</text></item></sharedactions>");
    JsonObject actionsBare =
        new JsonObject()
            .put("type", "sharedactions")
            .put("name", "$ACTIONS")
            .put("dxl", "<sharedactions name='$ACTIONS'></sharedactions>");
    JsonObject classpathA =
        new JsonObject()
            .put("type", "xpagesresource")
            .put(
                "dxl",
                "<note name='.classpath'><item"
                    + " name='$TITLE'><text>.classpath</text></item></note>");
    JsonObject classpathB =
        new JsonObject()
            .put("type", "xpagesresource")
            .put(
                "dxl",
                "<note name='.classpath'><item name='$TITLE'><text>.classpath</text></item><item"
                    + " name='$FileData'><text>dup</text></item></note>");
    List<JsonObject> out =
        SameTitleDupFix.prepareBatch(
            List.of(actionsEn, actionsBare, classpathA, classpathB), Map.of());
    assertNull(out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("$ACTIONS", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(out.get(1).getString("name").startsWith("kybersame"));
    assertTrue(SameTitleDupFix.skipStagingImport(out.get(1)));
    assertTrue(!SameTitleDupFix.skipStagingImport(out.get(0)));
    assertNull(out.get(2).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals(".classpath", out.get(3).getString(SameTitleDupFix.FINAL_NAME));
  }

  @Test
  void prepareBatchKeepsXspSuffixOnCustomControlStagingName() {
    JsonObject incoming =
        new JsonObject()
            .put("type", "customcontrol")
            .put(
                "dxl",
                "<note class='form'><item"
                    + " name='$TITLE'><text>SmokeControl.xsp</text></item></note>");
    Map<String, Integer> claimed = Map.of("customcontrol\0smokecontrol.xsp", 1);
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(incoming), claimed);
    String staging = out.get(0).getString("name");
    assertTrue(staging.startsWith("kybersame"));
    assertTrue(staging.endsWith(".xsp"));
    assertEquals("SmokeControl.xsp", out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals(staging, DesignDxl.designName(out.get(0).getString("dxl")));
  }

  @Test
  void prepareBatchStagesWhenNsfAlreadyHoldsTitle() {
    JsonObject incoming =
        new JsonObject().put("type", "form").put("dxl", "<form name='Dup'></form>");
    Map<String, Integer> claimed = Map.of("form\0dup", 1);
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(incoming), claimed);
    assertEquals("Dup", out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(DesignDxl.designName(out.get(0).getString("dxl")).startsWith("kybersame"));
  }

  @Test
  void prepareBatchLeavesHideStagedNotesAlone() {
    JsonObject web =
        new JsonObject().put("type", "form").put("dxl", "<form name='Dup' hide='web'></form>");
    JsonObject notes =
        new JsonObject().put("type", "form").put("dxl", "<form name='Dup' hide='notes'></form>");
    List<JsonObject> hidden = HideVariantFix.prepareBatch(List.of(web, notes), Map.of());
    List<JsonObject> out = SameTitleDupFix.prepareBatch(hidden, Map.of());
    assertNull(out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("Dup", out.get(1).getString(HideVariantFix.FINAL_NAME));
    assertNull(out.get(1).getString(SameTitleDupFix.FINAL_NAME));
  }

  @Test
  void prepareBatchStagesDbIconImageCopies() {
    JsonObject first =
        new JsonObject()
            .put("type", "image")
            .put("dxl", "<imageresource name='$DBIcon'><png>aaa</png></imageresource>");
    JsonObject second =
        new JsonObject()
            .put("type", "image")
            .put("dxl", "<imageresource name='$DBIcon'><png>bbb</png></imageresource>");
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(first, second), Map.of());
    assertNull(out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("$DBIcon", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(SameTitleDupFix.skipStagingImport(out.get(1)));
    assertTrue(out.get(1).getString("name").startsWith("kybersame"));
    assertTrue(out.get(1).getString("dxl").contains("bbb"));
  }

  @Test
  void prepareBatchStagesDbIconCopiesAndLeavesALoneIconUnstaged() {
    JsonObject first =
        new JsonObject()
            .put("type", "dbicon")
            .put("dxl", "<imageresource name='$DBIcon'><png>aaa</png></imageresource>");
    JsonObject second =
        new JsonObject()
            .put("type", "dbicon")
            .put("dxl", "<imageresource name='$DBIcon'><png>bbb</png></imageresource>");
    List<JsonObject> pair = SameTitleDupFix.prepareBatch(List.of(first, second), Map.of());
    assertNull(pair.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("$DBIcon", pair.get(1).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(SameTitleDupFix.skipStagingImport(pair.get(1)));
    assertTrue(pair.get(1).getString("name").startsWith("kybersame"));
    assertTrue(pair.get(1).getString("dxl").contains("bbb"));

    List<JsonObject> lone =
        SameTitleDupFix.prepareBatch(List.of(first), Map.of("dbicon\0$dbicon", 1));
    assertNull(lone.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("$DBIcon", DesignDxl.designName(lone.get(0).getString("dxl")));

    JsonObject clone =
        new JsonObject()
            .put("type", "dbicon")
            .put("clone", true)
            .put("dxl", "<imageresource name='$DBIcon'><png>ccc</png></imageresource>");
    List<JsonObject> loneClone = SameTitleDupFix.prepareBatch(List.of(clone), Map.of());
    assertEquals("$DBIcon", loneClone.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(SameTitleDupFix.skipStagingImport(loneClone.get(0)));
    assertTrue(loneClone.get(0).getString("name").startsWith("kybersame"));
  }

  @Test
  void skipStagingImportForSharedActionsAndImages() {
    JsonObject imageA =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='UltraliteLoginBanner.gif' alias='UltraliteLoginBanner'"
                    + " language='en'></imageresource>");
    JsonObject imageB =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='UltraliteLoginBanner.gif' alias='UltraliteLoginBanner'"
                    + " language='de'></imageresource>");
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(imageA, imageB), Map.of());
    assertTrue(!SameTitleDupFix.skipStagingImport(out.get(0)));
    assertTrue(SameTitleDupFix.skipStagingImport(out.get(1)));
    assertEquals("UltraliteLoginBanner.gif", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
    assertTrue(out.get(1).getString("dxl").contains("language='de'"));
  }

  @Test
  void prepareBatchKeepsAgentParenthesesName() {
    JsonObject a =
        new JsonObject()
            .put("type", "agent")
            .put("dxl", "<agent name='(wmrGetReplicaID)' language='en'></agent>");
    JsonObject b =
        new JsonObject()
            .put("type", "agent")
            .put("dxl", "<agent name='(wmrGetReplicaID)' language='de'></agent>");
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(a, b), Map.of());
    assertEquals("(wmrGetReplicaID)", out.get(1).getString(SameTitleDupFix.FINAL_DXL_NAME));
    assertEquals("wmrGetReplicaID", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
  }

  @Test
  void itemsFromDxlReadsBabelInfoAndBuildTime() throws Exception {
    String dxl =
        "<imageresource language='de' name='dWMR-Bullet' xmlns='http://www.lotus.com/dxl'>"
            + "<gif>aa</gif>"
            + "<item name='$LastBuildTime'><datetime>20121128T133322,49+08</datetime></item>"
            + "<item name='$BabelInfo'><textlist><text>C2DF4B9EB21AFA3B80256C6A005D8B29</text>"
            + "<text>de-DE</text></textlist></item>"
            + "<item name='$TITLE'><text>dWMR-Bullet</text></item>"
            + "</imageresource>";
    var items = SameTitleDupFix.itemsFromDxl(dxl);
    assertEquals(2, items.size());
    assertEquals("$LastBuildTime", items.get(0).name());
    assertEquals("datetime", items.get(0).kind());
    assertEquals("20121128T133322,49+08", items.get(0).value());
    assertEquals("$BabelInfo", items.get(1).name());
    assertEquals("textlist", items.get(1).kind());
    assertEquals(
        java.util.List.of("C2DF4B9EB21AFA3B80256C6A005D8B29", "de-DE"), items.get(1).value());
  }

  @Test
  void itemsFromDxlReadsSharedFieldBuildDate() throws Exception {
    String dxl =
        "<sharedfield language='de' name='$TemplateBuild' xmlns='http://www.lotus.com/dxl'>"
            + "<field name='$TemplateBuild' type='text'/>"
            + "<item name='$TemplateBuild'><text>14.5</text></item>"
            + "<item name='$TemplateBuildDate'><datetime>20250326T084935,00+09</datetime></item>"
            + "</sharedfield>";
    var items = SameTitleDupFix.itemsFromDxl(dxl);
    assertEquals(2, items.size());
    assertEquals("$TemplateBuild", items.get(0).name());
    assertEquals("14.5", items.get(0).value());
    assertEquals("$TemplateBuildDate", items.get(1).name());
    assertEquals("20250326T084935,00+09", items.get(1).value());
  }

  @Test
  void dxlDateTimeToIsoConvertsDominoStamp() {
    assertEquals(
        "2025-03-27T10:44:59.52-05:00", SameTitleDupFix.dxlDateTimeToIso("20250327T104459,52-05"));
    assertEquals(
        "2012-11-28T13:33:22.49+08:00", SameTitleDupFix.dxlDateTimeToIso("20121128T133322,49+08"));
    assertEquals(
        "2025-03-26T08:49:35.00+09:00", SameTitleDupFix.dxlDateTimeToIso("20250326T084935,00+09"));
  }

  @Test
  void itemsEqualComparesDatetimeStampText() {
    var left =
        new SameTitleDupFix.RestoredItem("$LastBuildTime", "datetime", "20220910T112855,64-04");
    var right =
        new SameTitleDupFix.RestoredItem("$LastBuildTime", "datetime", "20220910T112855,64-04");
    assertTrue(SameTitleDupFix.itemsEqual(left, right));
  }

  @Test
  void copyRootAttrsLeavesViewOnrefreshAlone() {
    String live =
        "<view name='($All)' language='ar' onrefresh='displayindicator' unreadmarks='none'></view>";
    String source =
        "<view name='($All)' language='ar' onrefresh='displayindicator' unreadmarks='none'></view>";
    String out = SameTitleDupFix.copyRootAttrs(live, source);
    assertEquals(live, out);
    assertTrue(out.contains("onrefresh='displayindicator'"));
  }

  @Test
  void copyRootAttrsKeepsQuotedGreaterThanInRoot() {
    String live =
        "<view name='Help' alias='x>y' language='de'><code event='selection'><formula>SELECT"
            + " 1</formula></code></view>";
    String source =
        "<view name='Help' alias='x>y' language='de' noquery='true'><code"
            + " event='selection'><formula>SELECT 1</formula></code></view>";
    String out = SameTitleDupFix.copyRootAttrs(live, source);
    assertTrue(out.contains("alias='x>y'"));
    assertTrue(out.contains("noquery='true'"));
    assertTrue(out.contains("<formula>SELECT 1</formula>"));
  }

  @Test
  void copyRootAttrsRestoresMimeTypeAndRefresh() {
    String liveFile =
        "<fileresource language='ar' name='domino-icon.svg' publicaccess='true'></fileresource>";
    String sourceFile =
        "<fileresource language='ar' mimetype='image/svg+xml' name='domino-icon.svg'"
            + " publicaccess='true'></fileresource>";
    String fileOut = SameTitleDupFix.copyRootAttrs(liveFile, sourceFile);
    assertTrue(fileOut.contains("mimetype='image/svg+xml'"));
    String liveImage =
        "<imageresource language='fr' name='dWMR-Web-Submit' publicaccess='false'></imageresource>";
    String sourceImage =
        "<imageresource language='fr' name='dWMR-Web-Submit' refresh='true'"
            + " publicaccess='false'></imageresource>";
    String imageOut = SameTitleDupFix.copyRootAttrs(liveImage, sourceImage);
    assertTrue(imageOut.contains("refresh='true'"));
  }

  @Test
  void patchLiveIdentityRestoresDstAndRootAttrs() {
    String live =
        "<sharedfield name='$TemplateBuild'><item name='$TemplateBuildDate'>"
            + "<datetime>20250326T084935,00+09</datetime></item></sharedfield>";
    String source =
        "<sharedfield name='$TemplateBuild'><item name='$TemplateBuildDate'>"
            + "<datetime dst='true'>20250326T084935,00+09</datetime></item></sharedfield>";
    String out = SameTitleDupFix.patchLiveIdentity(live, source);
    assertTrue(out.contains("dst='true'"));
  }

  @Test
  void reorderItemsLikeSourceOrder() {
    String live =
        "<sharedfield name='$TemplateBuild'><item name='$TemplateBuild'><text>14.5</text></item>"
            + "<item name='$TemplateBuildName'><text>DWAREDIRECT</text></item>"
            + "<item name='$TemplateBuildTool'><text>CICO</text></item>"
            + "<item name='$TemplateBuildDate'><datetime>20250326T084935,00+09</datetime></item>"
            + "</sharedfield>";
    String source =
        "<sharedfield name='$TemplateBuild'><item name='$TemplateBuild'><text>14.5</text></item>"
            + "<item name='$TemplateBuildName'><text>DWAREDIRECT</text></item>"
            + "<item name='$TemplateBuildDate'><datetime>20250326T084935,00+09</datetime></item>"
            + "<item name='$TemplateBuildTool'><text>CICO</text></item>"
            + "</sharedfield>";
    String out = SameTitleDupFix.reorderItemsLike(live, source);
    assertTrue(out.indexOf("$TemplateBuildDate") < out.indexOf("$TemplateBuildTool"));
  }

  @Test
  void prepareBatchStagesXspPropertiesCopies() {
    JsonObject a =
        new JsonObject()
            .put("type", "xspproperties")
            .put(
                "dxl",
                "<note name='WEB-INF/xsp.properties'><item"
                    + " name='$TITLE'><text>WEB-INF/xsp.properties</text></item></note>");
    JsonObject b =
        new JsonObject()
            .put("type", "xspproperties")
            .put(
                "dxl",
                "<note name='WEB-INF/xsp.properties'><item"
                    + " name='$TITLE'><text>WEB-INF/xsp.properties</text></item><item"
                    + " name='$FileData'><text>b</text></item></note>");
    List<JsonObject> out = SameTitleDupFix.prepareBatch(List.of(a, b), Map.of());
    assertNull(out.get(0).getString(SameTitleDupFix.FINAL_NAME));
    assertEquals("WEB-INF/xsp.properties", out.get(1).getString(SameTitleDupFix.FINAL_NAME));
  }
}
