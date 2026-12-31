package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class WebServicesCompileTest {

  @Test
  void lotusScriptConsumersAreCompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item><item"
            + " name='$ScriptLib'><text>++LotusScript Development Environment:2:5:(Options):0:66\n"
            + "Option Public\n"
            + "Sub Initialize\n"
            + "End Sub</text></item></note>";
    assertTrue(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
    assertTrue(WebServices.isLotusScriptSource("Option Public\nSub Initialize\nEnd Sub"));
  }

  @Test
  void javaConsumersStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item><item"
            + " name='$ScriptLib'><text>import lotus.domino.*;\n"
            + "public class IASConsumer {}</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
  }

  @Test
  void javaConsumersWithSourceJarStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item>"
            + "<item name='%%source%%.jar'><object><file name='%%source%%.jar'/></object></item>"
            + "<item name='$AssistAction'><text>Option Public</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
  }

  @Test
  void lotusScriptProvidersAreCompiledFromRawAssistAction() {
    String raw =
        Base64.getEncoder()
            .encodeToString(
                "++LotusScript Development Environment\nOption Public\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
    String dxl =
        "<note class='filter'><item name='$Flags'><text>{</text></item>"
            + "<item name='$AssistAction'><rawitemdata>"
            + raw
            + "</rawitemdata></item></note>";
    assertTrue(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.PROVIDER));
  }

  @Test
  void javaProvidersStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$AssistAction'><text>public class IASProvider"
            + " {}</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.PROVIDER));
  }

  @Test
  void emptyCreateRewritesProviderAndConsumerIdentity() throws Exception {
    String provider =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/webservice.dxl"));
    String namedProvider =
        WebServices.withName(
            DesignDxl.withName(provider, "ProbeWebService", "note"),
            "ProbeWebService",
            WebServices.Kind.PROVIDER);
    assertTrue(namedProvider.contains("<text>ProbeWebService</text>"));
    assertFalse(namedProvider.contains("DefaultProvider"));
    assertFalse(namedProvider.contains("$AgentHScript_O"));
    String consumer =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/webserviceconsumer.dxl"));
    String namedConsumer =
        WebServices.withName(
            DesignDxl.withName(consumer, "ProbeConsumer", "note"),
            "ProbeConsumer",
            WebServices.Kind.CONSUMER);
    assertTrue(namedConsumer.contains("Class ProbeConsumer"));
    assertFalse(namedConsumer.contains("DefaultProvider"));
    assertFalse(namedConsumer.contains("http://localhost"));
    assertFalse(namedConsumer.contains("$ScriptLib_O"));
  }
}
