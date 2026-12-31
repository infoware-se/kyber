package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class NewCodeBranchTest {

  @Test
  void remainingDominoFreeBranchesAreExercised() throws Exception {
    assertEquals("A_B", DesignNames.javaTypeName("A_B"));
    assertNull(SubformRefDxlFix.prepareIncomingDxl(null));
    assertEquals("  ", SubformRefDxlFix.prepareIncomingDxl("  "));
    assertEquals("plain", SubformRefDxlFix.prepareIncomingDxl("plain"));

    String mixedQuotes =
        "<imageresource name=\"ProbePng.png\" alias='x'><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(ImageDxlFix.restoreExportedDxl(mixedQuotes, "ProbePng.png").contains("imagename='"));
    assertEquals("  ", ImageDxlFix.prepareIncomingDxl("  "));
    assertEquals("image/jpeg", ImageDxlFix.mimeOf("<jpg>/9j/</jpg>", "x"));
    String noRootName = "<imageresource><gif>R0lGOD</gif></imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(noRootName).contains("image/gif"));
    String blankName = "<imageresource name=' '><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(blankName).contains("image/png"));
    assertNull(ImageDxlFix.applyAfterImport(null, null, "ProbePng.png", blankName));

    assertNull(DesignComment.commentItem(""));
    String twoEmpty =
        "<note><item name='$Comment'><text></text></item>"
            + "<item name='$Comment'><text>Later</text></item></note>";
    assertEquals("Later", DesignComment.commentItem(twoEmpty));

    String javaLib =
        "<scriptlibrary name='Old'><java name='Old.java'>interface Old {}</java>"
            + "<java name='Keep.txt'>class Keep</java></scriptlibrary>";
    String namedLib = ScriptLibraryKinds.withName(javaLib, "ProbeLibJava");
    assertTrue(namedLib.contains("ProbeLibJava.java"));

    assertEquals("  ", CompositeComponentStarter.withName("  ", "Probe"));
    assertEquals("plain", CompositeComponentStarter.withName("plain", null));
    String starter =
        Files.readString(Path.of("src/main/resources/defaults/compositecomponent.dxl"));
    String quoted = CompositeComponentStarter.withName(starter, "Probe\"Name");
    assertTrue(quoted.contains("$FileData"));
    assertEquals(
        "<component>ab</component>",
        CompositeComponentStarter.keepPayloadLength("<component>ab</component>", 25));
    assertNull(CompositeComponentStarter.keepPayloadLength("<component>ab</component>", 22));
    String tabbed =
        CompositeComponentStarter.keepPayloadLength("<component>ab\t \n</component>", 26);
    assertEquals(26, tabbed.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);

    assertEquals("  ", ViewDxlFix.prepareIncomingDxl("  ", java.util.Set.of()));
    assertEquals("  ", ViewDxlFix.withReadableDefaults("  "));

    String remDrop =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "%REM\n"
            + "Dim Hidden As Integer\n"
            + "%END REM\n"
            + "Dim Shown As Integer\n"
            + "</lotusscript></code></scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(remDrop).contains("Dim Shown"));
    String formulaCode =
        "<scriptlibrary name='Lib'><code event='options'><formula>1</formula></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "</scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(formulaCode).contains("event='Helper'"));
    String nullishOptions =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript> </lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "</scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(nullishOptions).contains("Helper"));
    String propertyOnly =
        "<scriptlibrary name='Lib'><code event='ProbeProp'><lotusscript>Property Get ProbeProp As"
            + " String\n"
            + "End Property\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(propertyOnly, ScriptLibraryDxlFix.prepareIncomingDxl(propertyOnly));

    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", "ProbeView", "<view/>"));
    assertEquals(
        "<view/>", SharedColumnDxlFix.restoreExportedDxl(null, "folder", "ProbeFolder", "<view/>"));
    assertEquals(List.of(), SharedColumnDxlFix.incomingFormulas("  "));
    assertFalse(
        SharedColumnDxlFix.hasValueFormula("<column><code event='value'>x</code></column>"));
    assertTrue(
        SharedColumnDxlFix.spliceMissingFormulas(
                "<view><column itemname='X'></column><column itemname='Y'></column></view>",
                List.of("One"))
            .contains("<formula>One</formula>"));
    assertEquals(null, SharedColumnDxlFix.spliceMissingFormulas(null, List.of("One")));
    assertEquals("<view/>", SharedColumnDxlFix.spliceMissingFormulas("<view/>", null));

    String agentNoProject = "<agent name='Old'><java name='Old.java'>class Old {}</java></agent>";
    assertTrue(AgentKinds.withName(agentNoProject, "ProbeAgentJava").contains("ProbeAgentJava"));
    String agentNoClass =
        "<agent name='Old'><javaproject><java name='Old.java'>no type here</java>"
            + "</javaproject></agent>";
    assertTrue(AgentKinds.withName(agentNoClass, "ProbeAgentJava").contains("ProbeAgentJava.java"));

    assertEquals("plain", WebServices.withName("plain", null, WebServices.Kind.PROVIDER));
    assertEquals("  ", WebServices.withName("  ", "Probe", WebServices.Kind.PROVIDER));
    assertEquals("designnote", BulkOnlyNotes.classify("keep.txt", "", ""));
    assertEquals("designnote", BulkOnlyNotes.classify("keep.txt", "~C4", ""));
    assertEquals("xpagesresource", BulkOnlyNotes.classify("keep.txt", "~C4g", ""));

    String image = Files.readString(Path.of("src/main/resources/defaults/image.dxl"));
    assertEquals(image, ImageStarter.withName(image, null));
    assertEquals("  ", ImageStarter.withName("  ", "Probe.gif"));
    String noSize = image.replaceAll("(?is)<item name='\\$FileSize'.*?</item>", "");
    noSize = noSize.replaceAll("(?is)<item name='\\$MimeType'.*?</item>", "");
    assertTrue(ImageStarter.withName(noSize, "Probe.gif").contains("<gif>"));

    assertNull(AppletStarter.withName(null, "Probe"));
    assertEquals("  ", AppletStarter.withName("  ", "Probe"));
    assertEquals("plain", AppletStarter.withName("plain", null));
    assertEquals("plain", AppletStarter.withName("plain", " "));

    String namespaced =
        "<?xml version='1.0'?><view xmlns='http://www.lotus.com/dxl' name='Old'></view>";
    assertTrue(DesignDxl.withName(namespaced, "ProbeView", "view").contains("ProbeView"));
    assertNull(DesignDxl.rewriteStarterComments(null, "Probe"));
    assertEquals("keep", DesignDxl.rewriteStarterComments("keep", null));
    assertEquals("  ", DesignDxl.withoutDesignerHelpComment("  "));
    assertEquals("  ", DesignDxl.collapseCommentItems("  "));
    String noText =
        "<note><item name='$Comment'>Hello</item><item"
            + " name='$Comment'><text>Keep</text></item></note>";
    assertTrue(DesignDxl.collapseCommentItems(noText).contains("Keep"));
    String slashPath =
        "<note name='Old'><item name='$FileNames'><text>dir/old.jar</text></item></note>";
    assertTrue(DesignDxl.withName(slashPath, "Probe", "note").contains("Probe"));
    String backslash =
        "<note name='Old'><item name='$FileNames'><text>dir\\old.jar</text></item></note>";
    assertTrue(DesignDxl.withName(backslash, "Probe", "note").contains("Probe"));
  }
}
