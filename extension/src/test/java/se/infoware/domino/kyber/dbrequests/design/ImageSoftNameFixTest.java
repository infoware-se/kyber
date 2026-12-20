package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ImageSoftNameFixTest {

  @Test
  void softKeyStripsUnderscoresAndCase() {
    assertEquals(
        ImageSoftNameFix.softKey("V14Folder_Grey.png"),
        ImageSoftNameFix.softKey("V14foldergrey.png"));
    assertNotEquals(
        ImageSoftNameFix.softKey("act_trash-delete.gif"),
        ImageSoftNameFix.softKey("act_trashdelete.gif"));
  }

  @Test
  void prepareBatchStagesSoftCollidingPair() {
    JsonObject a =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='V14Folder_Grey.png'><png>aa</png></imageresource>");
    JsonObject b =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='V14foldergrey.png'><png>bb</png></imageresource>");

    List<JsonObject> out = ImageSoftNameFix.prepareBatch(List.of(a, b), Map.of());
    assertEquals("V14Folder_Grey.png", out.get(0).getString(ImageSoftNameFix.FINAL_NAME));
    assertEquals("V14foldergrey.png", out.get(1).getString(ImageSoftNameFix.FINAL_NAME));
    assertNotEquals("V14Folder_Grey.png", DesignDxl.designName(out.get(0).getString("dxl")));
    assertNotEquals("V14foldergrey.png", DesignDxl.designName(out.get(1).getString("dxl")));
    assertNotEquals(
        ImageSoftNameFix.softKey(DesignDxl.designName(out.get(0).getString("dxl"))),
        ImageSoftNameFix.softKey(DesignDxl.designName(out.get(1).getString("dxl"))));
  }

  @Test
  void prepareBatchStagesWhenNsfOwnsSoftSibling() {
    JsonObject incoming =
        new JsonObject()
            .put("type", "image")
            .put(
                "dxl",
                "<imageresource name='V14Folder_Grey.png'><png>aa</png></imageresource>");
    Map<String, String> claimed =
        Map.of("image\0" + ImageSoftNameFix.softKey("V14foldergrey.png"), "V14foldergrey.png");

    List<JsonObject> out = ImageSoftNameFix.prepareBatch(List.of(incoming), claimed);
    assertEquals("V14Folder_Grey.png", out.get(0).getString(ImageSoftNameFix.FINAL_NAME));
    assertTrue(
        DesignDxl.designName(out.get(0).getString("dxl")).startsWith("kyberimg"),
        "must stage when NSF already holds a soft sibling");
  }

  @Test
  void prepareBatchLeavesSameExactTitlePairAlone() {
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
    List<JsonObject> out = ImageSoftNameFix.prepareBatch(List.of(notes, web), Map.of());
    assertEquals("$PlusMinus.gif", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("$PlusMinus.gif", DesignDxl.designName(out.get(1).getString("dxl")));
    assertEquals(null, out.get(0).getString(ImageSoftNameFix.FINAL_NAME));
    assertEquals(null, out.get(1).getString(ImageSoftNameFix.FINAL_NAME));
  }

  @Test
  void prepareBatchLeavesUniqueImagesAlone() {
    JsonObject a =
        new JsonObject()
            .put("type", "image")
            .put("dxl", "<imageresource name='alpha.png'><png>a</png></imageresource>");
    JsonObject b =
        new JsonObject()
            .put("type", "image")
            .put("dxl", "<imageresource name='beta.png'><png>b</png></imageresource>");
    List<JsonObject> out = ImageSoftNameFix.prepareBatch(List.of(a, b), Map.of());
    assertEquals("alpha.png", DesignDxl.designName(out.get(0).getString("dxl")));
    assertEquals("beta.png", DesignDxl.designName(out.get(1).getString("dxl")));
    assertEquals(null, out.get(0).getString(ImageSoftNameFix.FINAL_NAME));
  }

  @Test
  void prepareBatchStagesSoftCollidingFileResources() {
    JsonObject underscored =
        new JsonObject()
            .put("type", "fileresource")
            .put("dxl", "<fileresource name='dijit/_Calendar.js'></fileresource>");
    JsonObject bare =
        new JsonObject()
            .put("type", "fileresource")
            .put("dxl", "<fileresource name='dijit/Calendar.js'></fileresource>");

    List<JsonObject> out = ImageSoftNameFix.prepareBatch(List.of(underscored, bare), Map.of());
    assertEquals("dijit/_Calendar.js", out.get(0).getString(ImageSoftNameFix.FINAL_NAME));
    assertEquals("dijit/Calendar.js", out.get(1).getString(ImageSoftNameFix.FINAL_NAME));
    assertNotEquals(
        ImageSoftNameFix.softKey(DesignDxl.designName(out.get(0).getString("dxl"))),
        ImageSoftNameFix.softKey(DesignDxl.designName(out.get(1).getString("dxl"))));
  }
}
