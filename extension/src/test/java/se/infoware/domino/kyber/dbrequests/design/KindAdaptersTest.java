package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import org.junit.jupiter.api.Test;

class KindAdaptersTest {

  @Test
  void agentNormalizeAndDetect() throws Exception {
    assertEquals(AgentKinds.LOTUSSCRIPT, AgentKinds.normalize(null));
    assertEquals(AgentKinds.FORMULA, AgentKinds.normalize("formula"));
    assertEquals(AgentKinds.IMPORTEDJAVA, AgentKinds.normalize("imported-java"));
    assertEquals("-importedjava", AgentKinds.embeddedSuffix("importedjava"));
    assertEquals("Default-JavaAgent", AgentKinds.defaultName("java"));
    assertEquals("ProbeAgentJava", DesignNames.javaTypeName("ProbeAgentJava"));
    assertEquals("My_Agent", DesignNames.javaTypeName("My Agent"));

    assertEquals(AgentKinds.IMPORTEDJAVA, AgentKinds.detect("<javaproject imported='true'>"));
    assertEquals(AgentKinds.IMPORTEDJAVA, AgentKinds.detect("<agent agenttype='java'/>"));
    assertEquals(AgentKinds.JAVA, AgentKinds.detect("<javaproject name='x'>"));
    assertEquals(AgentKinds.FORMULA, AgentKinds.detect("<simpleaction action='runformula'/>"));
    assertEquals(AgentKinds.FORMULA, AgentKinds.detect("<agent agenttype='formula'/>"));
    assertEquals(AgentKinds.SIMPLEACTION, AgentKinds.detect("<simpleaction action='sendmail'/>"));
    assertEquals(AgentKinds.SIMPLEACTION, AgentKinds.detect("<agent agenttype='simpleaction'/>"));
    assertEquals(AgentKinds.LOTUSSCRIPT, AgentKinds.detect("<lotusscript>Sub Init</lotusscript>"));
    assertNull(AgentKinds.detect("<agent name='x'/>"));
    assertThrows(KeepExceptionWrongDataRequest.class, () -> AgentKinds.normalize("cobol"));
  }

  @Test
  void scriptLibraryNormalizeAndDetect() throws Exception {
    assertEquals(ScriptLibraryKinds.LOTUSSCRIPT, ScriptLibraryKinds.normalize(""));
    assertEquals(ScriptLibraryKinds.JAVASCRIPT, ScriptLibraryKinds.normalize("clientjs"));
    assertEquals(ScriptLibraryKinds.SSJS, ScriptLibraryKinds.normalize("server"));
    assertEquals("-ssjs", ScriptLibraryKinds.embeddedSuffix("ssjs"));

    assertEquals(ScriptLibraryKinds.JAVA, ScriptLibraryKinds.detect("<javaproject/>"));
    assertEquals(
        ScriptLibraryKinds.SSJS,
        ScriptLibraryKinds.detect("$ServerJavaScriptLibrary for='server'"));
    assertEquals(
        ScriptLibraryKinds.JAVASCRIPT, ScriptLibraryKinds.detect("<javascript for='web'/>"));
    assertEquals(ScriptLibraryKinds.LOTUSSCRIPT, ScriptLibraryKinds.detectOrDefault(""));
  }

  @Test
  void javaSourceNormalizeDetectAndRewrite() throws Exception {
    assertEquals(JavaSourceKinds.CLASS, JavaSourceKinds.normalize(null));
    assertEquals(JavaSourceKinds.INTERFACE, JavaSourceKinds.normalize("iface"));
    assertEquals(JavaSourceKinds.ENUM, JavaSourceKinds.normalize("enumeration"));
    assertEquals("-interface", JavaSourceKinds.embeddedSuffix("interface"));
    assertEquals("se/infoware/kyber/NewJavaEnum.java", JavaSourceKinds.defaultName("enum"));

    assertEquals(
        JavaSourceKinds.INTERFACE,
        JavaSourceKinds.detect("<item name='$TITLE'><text>se/x/FooInterface.java</text></item>"));
    assertEquals(
        JavaSourceKinds.ENUM,
        JavaSourceKinds.detect("<item name='$TITLE'><text>se/x/ColorEnum.java</text></item>"));
    assertEquals(JavaSourceKinds.CLASS, JavaSourceKinds.detectOrDefault(""));

    String rewritten =
        JavaSourceKinds.rewriteJavaSource(
            "package old.pkg;\r\n\r\npublic class OldName {\r\n}\r\n",
            "se.infoware.kyber",
            "NewName");
    assertTrue(rewritten.contains("package se.infoware.kyber;"));
    assertTrue(rewritten.contains("public class NewName"));
    assertThrows(
        KeepExceptionWrongDataRequest.class, () -> JavaSourceKinds.withName("<note/>", "NoExt"));
  }

  @Test
  void agentWithNameUpdatesRoot() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <!DOCTYPE agent SYSTEM 'xmlschemas/domino_14_5_1.dtd'>
        <agent name='Old' xmlns='http://www.lotus.com/dxl'>
        <lotusscript>Option Public</lotusscript>
        </agent>
        """;
    String out = AgentKinds.withName(dxl, "RenamedAgent");
    assertTrue(out.contains("name=\"RenamedAgent\"") || out.contains("name='RenamedAgent'"));
    assertTrue(out.toLowerCase().contains("<!doctype agent"));
  }

  @Test
  void agentAndLibraryWithNameRewriteStarterComments() throws Exception {
    String agent =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/agent.dxl"));
    String namedAgent = AgentKinds.withName(agent, "ProbeAgentLs");
    assertTrue(namedAgent.contains("Agent ProbeAgentLs"));
    assertFalse(namedAgent.contains("newagentlotusscript"));
    String library =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/scriptlibrary.dxl"));
    String namedLibrary = ScriptLibraryKinds.withName(library, "ProbeLibLs");
    assertTrue(namedLibrary.contains("Library ProbeLibLs"));
    assertFalse(namedLibrary.contains("newscriptlibrarylotusscript"));
  }

  @Test
  void javaAgentAndLibraryFollowTheRequestedName() throws Exception {
    String agent =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/agent-java.dxl"));
    String namedAgent = AgentKinds.withName(agent, "ProbeAgentJava");
    assertTrue(
        namedAgent.contains("ProbeAgentJava.java")
            || namedAgent.contains("name=\"ProbeAgentJava.java\""));
    assertTrue(
        namedAgent.contains("class ProbeAgentJava")
            || namedAgent.contains("class=\"ProbeAgentJava"));
    assertFalse(namedAgent.contains("JavaAgent.java"));
    assertFalse(namedAgent.contains("Program Files"));
    assertFalse(namedAgent.contains("agentContext"));
    String library =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/scriptlibrary-java.dxl"));
    String namedLibrary = ScriptLibraryKinds.withName(library, "ProbeLibJava");
    assertTrue(
        namedLibrary.contains("ProbeLibJava.java")
            || namedLibrary.contains("name=\"ProbeLibJava.java\""));
    assertTrue(namedLibrary.contains("class ProbeLibJava"));
    assertFalse(namedLibrary.contains("DefaultJava"));
    String notesPath =
        "<agent name='Old'><javaproject class='JavaAgent.class' codepath='C:\\\\Notes\\\\'>"
            + "<java name='JavaAgent.java'>public class JavaAgent {}</java></javaproject></agent>";
    String rewritten = AgentKinds.withName(notesPath, "ProbeAgentJava");
    assertTrue(rewritten.contains("codepath=\"\"") || rewritten.contains("codepath=''"));
    String noClass =
        "<agent name='Old'><javaproject class='JavaAgent' codepath=''>"
            + "<java name='JavaAgent.java'>public Agent {}</java></javaproject></agent>";
    assertTrue(AgentKinds.withName(noClass, "ProbeAgentJava").contains("ProbeAgentJava.java"));
  }
}
