package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

class XPagesProjectPolicyTest {

  @Test
  void requiredOnlyForXPageAndJava() {
    assertTrue(XPagesProject.requiredFor("xpage", null));
    assertTrue(XPagesProject.requiredFor("javasource", "java"));
    assertTrue(XPagesProject.requiredFor("agent", AgentKinds.JAVA));
    assertTrue(XPagesProject.requiredFor("agent", AgentKinds.IMPORTEDJAVA));
    assertTrue(XPagesProject.requiredFor("scriptlibrary", ScriptLibraryKinds.JAVA));

    assertFalse(XPagesProject.requiredFor("agent", AgentKinds.LOTUSSCRIPT));
    assertFalse(XPagesProject.requiredFor("agent", AgentKinds.FORMULA));
    assertFalse(XPagesProject.requiredFor("scriptlibrary", ScriptLibraryKinds.LOTUSSCRIPT));
    assertFalse(XPagesProject.requiredFor("scriptlibrary", ScriptLibraryKinds.JAVASCRIPT));
    assertFalse(XPagesProject.requiredFor("form", null));
    assertFalse(XPagesProject.requiredFor("view", null));
  }

  @Test
  void detectsDesignerLocalPollution() {
    assertTrue(
        XPagesProject.classpathPayloadNeedsRepair("<classpathentry kind=\"src\" path=\"Local\"/>"));
    assertTrue(
        XPagesProject.classpathPayloadNeedsRepair(
            "<classpathentry kind=\"src\" path=\"Local/\"/>"));
    assertFalse(
        XPagesProject.classpathPayloadNeedsRepair(
            "<classpathentry kind=\"con\" path=\"org.eclipse.jdt.launching.JRE_CONTAINER\"/>"));
    assertTrue(
        XPagesProject.pluginXmlPayloadNeedsRepair("<plugin class=\"plugin.Activator\" id=\"x\">"));
    assertFalse(XPagesProject.pluginXmlPayloadNeedsRepair("<plugin id=\"kyber_nsf\">"));
  }

  @Test
  void requiredForElementsLooksAtPayload() {
    assertFalse(XPagesProject.requiredForElements(new JsonArray()));
    assertFalse(
        XPagesProject.requiredForElements(
            new JsonArray()
                .add(new JsonObject().put("type", "form").put("dxl", "<form name='a'/>"))));
    assertTrue(
        XPagesProject.requiredForElements(
            new JsonArray()
                .add(new JsonObject().put("type", "xpage").put("dxl", "<xpage name='Home'/>"))));
    assertTrue(
        XPagesProject.requiredForElements(
            new JsonArray()
                .add(
                    new JsonObject()
                        .put("type", "agent")
                        .put("dxl", "<agent name='J'><javaproject name='x'/></agent>"))));
    assertFalse(
        XPagesProject.requiredForElements(
            new JsonArray()
                .add(
                    new JsonObject()
                        .put("type", "agent")
                        .put(
                            "dxl",
                            "<agent name='L'><lotusscript>Sub Initialize\n"
                                + "End Sub</lotusscript></agent>"))));
  }

  @Test
  void fileDataPayloadReadsRawItemData() {
    assertNull(XPagesProject.fileDataPayload(null));
    assertNull(XPagesProject.fileDataPayload("  "));
    assertNull(XPagesProject.fileDataPayload("<note/>"));
    assertNull(XPagesProject.fileDataPayload("<filedata/>"));
    assertNull(
        XPagesProject.fileDataPayload(
            "<filedata><rawitemdata type='1'>  </rawitemdata></filedata>"));
    assertEquals(
        "abc",
        XPagesProject.fileDataPayload(
            "<filedata><rawitemdata type='1'>\n abc \n</rawitemdata></filedata>"));
    assertNull(XPagesProject.fileDataPayload("<filedata><rawitemdata type='1'>abc</filedata>"));
    assertNull(XPagesProject.fileDataPayload("<filedata><rawitemdata type='1'"));
  }
}
