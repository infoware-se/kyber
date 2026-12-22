package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LotusScriptCompileFilterTest {

  @Test
  void onlyLotusScriptLibrariesAreCompiled() {
    assertTrue(
        DesignLotusScriptCompile.isLotusScriptDxl(
            "<scriptlibrary><code event='library'><lotusscript>Sub Initialize\nEnd Sub</lotusscript></code></scriptlibrary>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptDxl(
            "<scriptlibrary><code event='library'><javascript>function hello(){return \"hi\";}</javascript></code></scriptlibrary>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptDxl(
            "<scriptlibrary><item name='$ServerJavaScriptLibrary'><text>1</text></item><code event='library' for='server'><javascript>function hello(){return \"hi\";}</javascript></code></scriptlibrary>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptDxl(
            "<scriptlibrary><code event='library'><javaproject><java name='A.java'>class A {}</java></javaproject></code></scriptlibrary>"));
    assertFalse(DesignLotusScriptCompile.isLotusScriptDxl(""));
  }

  @Test
  void onlyLotusScriptAgentsAreCompiled() {
    assertTrue(
        DesignLotusScriptCompile.isLotusScriptAgentDxl(
            "<agent name='SmokeAgentLs'><code event='options'><lotusscript>Option Public</lotusscript></code></agent>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptAgentDxl(
            "<agent name='SmokeAgentFormula'><code event='action'><formula>SELECT @All</formula></code></agent>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptAgentDxl(
            "<agent name='SmokeAgentSimple'><code event='action'><simpleaction action='modifyfield'/></code></agent>"));
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptAgentDxl(
            "<agent name='SmokeAgentJava' agenttype='java'><javaproject/></agent>"));
  }

  @Test
  void webServiceConsumerDxlIsNotALotusScriptLibrary() {
    assertFalse(
        DesignLotusScriptCompile.isLotusScriptDxl(
            "<note class='filter'><item name='$FlagsExt'><text>W</text></item>"
                + "<item name='$ScriptLib'><text>Option Public</text></item></note>"));
  }

  @Test
  void parsesUseAndUseLsxModuleNames() {
    String dxl =
        "<scriptlibrary><code event='options'><lotusscript>Option Public\n"
            + "Use \"LogHandler\"\n"
            + "UseLSX \"*javacon\"\n"
            + "Use &quot;EncryptionHandler&quot;\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(List.of("LogHandler", "EncryptionHandler"), DesignLotusScriptCompile.usedModules(dxl));
    assertEquals(List.of("*javacon"), DesignLotusScriptCompile.usedLsxModules(dxl));
  }
}
