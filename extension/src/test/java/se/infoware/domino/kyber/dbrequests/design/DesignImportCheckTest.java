package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

class DesignImportCheckTest {

  @Test
  void wellFormedFormIsAccepted() {
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject()
                .put("type", "form")
                .put("dxl", "<form name='Contact' xmlns='http://www.lotus.com/dxl'/>")));
  }

  @Test
  void brokenDxlIsRejected() {
    KeepExceptionWrongDataRequest error =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () ->
                DesignImportCheck.check(
                    new JsonObject()
                        .put("type", "form")
                        .put("name", "Contact")
                        .put("dxl", "<form>")));
    assertTrue(error.getMessage().contains("invalid design DXL"));
  }

  @Test
  void aclWithoutDefaultIsRejected() {
    KeepExceptionWrongDataRequest error =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () ->
                DesignImportCheck.check(
                    new JsonObject()
                        .put("type", "acl")
                        .put(
                            "dxl",
                            "<acl><aclentry name='LocalDomainServers' level='manager'/></acl>")));
    assertTrue(error.getMessage().contains("-Default-"));
  }

  @Test
  void imageDbIconIsRejected() {
    KeepExceptionWrongDataRequest error =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () ->
                DesignImportCheck.check(
                    new JsonObject()
                        .put("type", "image")
                        .put("dxl", "<imageresource name='$DBIcon'/>")));
    assertTrue(error.getMessage().contains("/dbicon"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            DesignImportCheck.check(
                new JsonObject().put("type", "image").put("name", "$DBIcon").put("delete", true)));
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject().put("type", "dbicon").put("dxl", "<imageresource name='$DBIcon'/>")));
  }

  @Test
  void webContentUnderWebInfIsRejected() {
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            DesignImportCheck.check(
                new JsonObject()
                    .put("type", "webcontent")
                    .put(
                        "dxl",
                        "<note><item name='$TITLE'><text>WEB-INF/web.xml</text></item></note>")));
  }

  @Test
  void unnamedResidualDesignNoteUsesTheExportName() {
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject()
                .put("type", "designnote")
                .put("name", "unid:ABC")
                .put(
                    "dxl",
                    "<note class='form' xmlns='http://www.lotus.com/dxl'><item"
                        + " name='$FormulaClass'><text>20108</text></item></note>")));
  }

  @Test
  void databaseScriptOptionPublicIsRejected() {
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject()
                .put("type", "databasescript")
                .put(
                    "dxl",
                    "<databasescript xmlns='http://www.lotus.com/dxl'><code event='options'>"
                        + "<lotusscript>Option Declare</lotusscript></code></databasescript>")));
    KeepExceptionWrongDataRequest error =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () ->
                DesignImportCheck.check(
                    new JsonObject()
                        .put("type", "databasescript")
                        .put(
                            "dxl",
                            "<databasescript xmlns='http://www.lotus.com/dxl'><code"
                                + " event='options'><lotusscript>Option Public\nOption Declare"
                                + "</lotusscript></code></databasescript>")));
    assertTrue(error.getMessage().contains("Option Public"));
  }

  @Test
  void launchSettingsDatabaseDxlIsAccepted() {
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject()
                .put("type", "launchsettings")
                .put(
                    "dxl",
                    "<database xmlns='http://www.lotus.com/dxl'><launchsettings>"
                        + "<noteslaunch whenopened='openframeset' frameset='Main'/>"
                        + "</launchsettings></database>")));
  }

  @Test
  void deleteNeedsANameAndCannotRemoveTheAcl() {
    assertDoesNotThrow(() ->
        DesignImportCheck.check(
            new JsonObject().put("type", "form").put("name", "Contact").put("delete", true)));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> DesignImportCheck.check(new JsonObject().put("type", "form").put("delete", true)));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            DesignImportCheck.check(
                new JsonObject().put("type", "acl").put("name", "acl").put("delete", true)));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            DesignImportCheck.check(
                new JsonObject()
                    .put("type", "webcontent")
                    .put("name", "WEB-INF/faces-config.xml")
                    .put("delete", true)));
  }
}
