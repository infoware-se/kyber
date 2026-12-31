package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import org.junit.jupiter.api.Test;

class DesignDxlTest {

  @Test
  void forNewNoteStripsNoteinfoAndReplicaid() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <!DOCTYPE form SYSTEM 'xmlschemas/domino_14_5_1.dtd'>
        <form name='X' replicaid='0123456789ABCDEF' xmlns='http://www.lotus.com/dxl'>
        <noteinfo unid='AABBCCDDEEFF00112233445566778899' sequence='1'>
        <created><datetime>20240101T120000,00Z</datetime></created>
        </noteinfo>
        <body/>
        </form>
        """;
    String out = DesignDxl.forNewNote(dxl);
    assertFalse(out.toLowerCase().contains("<noteinfo"));
    assertFalse(out.toLowerCase().contains("replicaid="));
    assertTrue(out.contains("name='X'") || out.contains("name=\"X\""));
  }

  @Test
  void exportElementCarriesNoteIdFromDxl() {
    var row =
        DesignElementExport.exportedElement(
            "agent",
            "SmokeAgentFormula",
            "<agent><noteinfo noteid='368a' unid='AABBCCDDEEFF00112233445566778899'/></agent>");
    assertEquals("368a", row.getString("noteId"));
    assertEquals("AABBCCDDEEFF00112233445566778899", row.getString("unid"));
    assertEquals("SmokeAgentFormula", row.getString("name"));
    var acl = DesignElementExport.exportedElement("acl", null, "<database><acl/></database>");
    assertFalse(acl.containsKey("noteId"));
    assertFalse(acl.containsKey("unid"));
    assertFalse(acl.containsKey("name"));
    var singleton =
        DesignElementExport.exportedDbIcon(
            "<imageresource name='$DBIcon'><noteinfo noteid='10'"
                + " unid='AABBCCDDEEFF00112233445566778899'/><png>aa</png></imageresource>",
            false);
    assertFalse(singleton.containsKey("clone"));
    var extra =
        DesignElementExport.exportedDbIcon(
            "<imageresource name='$DBIcon'><noteinfo noteid='11'"
                + " unid='BBCCDDEEFF00112233445566778899AA'/><png>bb</png></imageresource>",
            true);
    assertEquals(Boolean.TRUE, extra.getBoolean("clone"));
    assertEquals("dbicon", extra.getString("type"));
  }

  @Test
  void agentExportParenthesesAreNotPartOfTheName() throws Exception {
    String dxl = "<agent name='(SmokeAgentJava)' xmlns='http://www.lotus.com/dxl'></agent>";
    assertEquals("SmokeAgentJava", DesignDxl.requireDesignName(dxl, "agent"));
    assertEquals("SmokeAgentJava", DesignDxl.unwrapAgentTitle("(SmokeAgentJava)"));
    assertEquals("Order Value", DesignDxl.unwrapAgentTitle("Order Value"));
  }

  @Test
  void roundTripLeavesOutAgentDataAndUntitledViews() throws Exception {
    assertEquals(
        "agentdata", DesignDxl.rootLocalName("<agentdata><agent agentname='X'/></agentdata>"));
    assertNull(
        DesignElementExport.residualRoundTrip(
            "designnote", "unid:ABC", "<agentdata><agent agentname='Ran'/></agentdata>"));
    assertNull(
        DesignElementExport.residualRoundTrip(
            "designnote", "Hello", "<document form='Hello'><item name='Subject'/></document>"));
    assertNull(DesignElementExport.residualRoundTrip("designnote", "unid:ABC", "<view></view>"));
    var named =
        DesignElementExport.residualRoundTrip(
            "designnote", "unid:ABC", "<view name='KeptView'></view>");
    assertEquals("view", named.getString("type"));
    assertEquals("KeptView", named.getString("name"));
    var note =
        DesignElementExport.residualRoundTrip(
            "designnote", "unid:ABC", "<note name='Extra'></note>");
    assertEquals("designnote", note.getString("type"));
    assertEquals("unid:ABC", note.getString("name"));
    var unnamed =
        DesignElementExport.residualRoundTrip(
            "designnote",
            "unid:ABC",
            "<note xmlns='http://www.lotus.com/dxl'><item"
                + " name='$FormulaClass'><text>20108</text></item></note>");
    assertEquals("designnote", unnamed.getString("type"));
    assertEquals("unid:ABC", unnamed.getString("name"));
    assertEquals("", ResidualDesign.fallbackNoteDxl(null));
    String prepared =
        ResidualDesign.prepareIncomingDxl(
            "<note xmlns='http://www.lotus.com/dxl'><item"
                + " name='$Formula'><formula></formula></item><item"
                + " name='$FormulaClass'><text>20108</text></item><item"
                + " name='$Collation'><rawitemdata"
                + " type='2'>AgATAAEAAEQAZgAAAAYAJFRJVExF</rawitemdata></item><item"
                + " name='$Collection'><rawitemdata"
                + " type='3'>AwABACYBAAA=</rawitemdata></item></note>");
    assertTrue(prepared.contains("class='form'"));
    assertFalse(prepared.contains("name='$Formula'"));
    assertFalse(prepared.contains("$Collation"));
    assertFalse(prepared.contains("$Collection"));
    assertTrue(prepared.contains("$FormulaClass"));
    assertEquals(prepared, ResidualDesign.prepareIncomingDxl(prepared));
    assertEquals(
        "unid:ABC",
        DesignDxl.designNameOrPreferred(
            "<note xmlns='http://www.lotus.com/dxl'><item"
                + " name='$FormulaClass'><text>20108</text></item></note>",
            "unid:ABC",
            "note"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            DesignDxl.designNameOrPreferred(
                "<note xmlns='http://www.lotus.com/dxl'/>", "  ", "note"));
    var icon =
        DesignElementExport.residualRoundTrip(
            "image", "$DBIcon", "<imageresource name='$DBIcon'><png>aa</png></imageresource>");
    assertEquals("dbicon", icon.getString("type"));
    assertEquals("$DBIcon", icon.getString("name"));
  }

  @Test
  void formulaClassViewHasNoDesignNameAndStaysOutOfTheRoundTrip() {
    String dxl =
        """
        <?xml version='1.0'?>
        <view xmlns='http://www.lotus.com/dxl' noviewformat='true'>
        <item name='$FormulaClass'><text>1</text></item>
        </view>
        """;
    assertNull(DesignDxl.designName(dxl));
    assertNull(DesignElementExport.residualRoundTrip("view", "$FormulaClass", dxl));
    assertThrows(
        KeepExceptionWrongDataRequest.class, () -> DesignDxl.requireDesignName(dxl, "view"));
  }

  @Test
  void emptyClassIndexIsRebuiltFromThePageClassBytes() {
    String inner = classItem("$ClassData0", "xsp/Newxpage$NewxpagePage");
    String outer = classItem("$ClassData1", "xsp/Newxpage");
    String dxl =
        """
        <note>
        %s
        %s
        <item name='$ClassIndexItem'><textlist/></item>
        </note>
        """
            .formatted(inner, outer);
    String out = DesignDxl.withClassIndex(dxl);
    int page = out.indexOf("<text>WEB-INF/classes/xsp/Newxpage$NewxpagePage.class</text>");
    int host = out.indexOf("<text>WEB-INF/classes/xsp/Newxpage.class</text>");
    assertTrue(page >= 0 && host > page);
    assertFalse(out.contains("xsp/page"));
    assertFalse(out.contains("<textlist/>"));
    String kept =
        dxl.replace(
            "<item name='$ClassIndexItem'><textlist/></item>",
            "<item"
                + " name='$ClassIndexItem'><textlist><text>WEB-INF/classes/xsp/Keep.class</text></textlist></item>");
    assertEquals(kept, DesignDxl.withClassIndex(kept));
  }

  @Test
  void classIndexDropsAClassNameThatIsNotAJavaInternalName() {
    String inner = classItem("$ClassData0", "xsp/<script>");
    String dxl =
        """
        <note>
        %s
        <item name='$ClassIndexItem'><textlist/></item>
        </note>
        """
            .formatted(inner);
    String out = DesignDxl.withClassIndex(dxl);
    assertFalse(out.contains("<script"));
    assertFalse(out.contains("xsp/<"));
    assertTrue(out.contains("$ClassIndexItem"));
  }

  @Test
  void starterXPageClassFilesRebuildTheIndexInItemOrder() throws Exception {
    String dxl =
        new String(
            DesignDxlTest.class.getResourceAsStream("/defaults/xpage.dxl").readAllBytes(),
            java.nio.charset.StandardCharsets.UTF_8);
    dxl =
        java.util.regex.Pattern.compile("(?s)<item name='\\$ClassIndexItem'>.*?</item>")
            .matcher(dxl)
            .replaceFirst(
                java.util.regex.Matcher.quoteReplacement(
                    "<item name='$ClassIndexItem'><textlist/></item>"));
    String out = DesignDxl.withClassIndex(dxl);
    int page = out.indexOf("<text>WEB-INF/classes/xsp/Newxpage$NewxpagePage.class</text>");
    int host = out.indexOf("<text>WEB-INF/classes/xsp/Newxpage.class</text>");
    assertTrue(page >= 0 && host > page);
    assertFalse(out.contains("xsp/page/compiled"));
  }

  /** A class-data item whose class file names {@code internalName}, plus a package-path decoy. */
  private static String classItem(String itemName, String internalName) {
    byte[] name = internalName.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    out.write(0x61);
    out.write(new byte[7], 0, 7);
    out.write(0xCA);
    out.write(0xFE);
    out.write(0xBA);
    out.write(0xBE);
    writeU2(out, 0);
    writeU2(out, 55);
    writeU2(out, 3);
    out.write(1);
    writeU2(out, name.length);
    out.write(name, 0, name.length);
    out.write(7);
    writeU2(out, 1);
    writeU2(out, 0x21);
    writeU2(out, 2);
    writeU2(out, 2);
    writeU2(out, 0);
    writeU2(out, 0);
    writeU2(out, 0);
    writeU2(out, 0);
    byte[] decoy =
        "xsp/page/compiled/AbstractCompiledPage"
            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    out.write(decoy, 0, decoy.length);
    String payload = java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    return "<item name='"
        + itemName
        + "'><rawitemdata type='1'>"
        + payload
        + "</rawitemdata></item>";
  }

  private static void writeU2(java.io.ByteArrayOutputStream out, int value) {
    out.write((value >> 8) & 0xFF);
    out.write(value & 0xFF);
  }

  @Test
  void collapseCommentItemsKeepsTheLastNonEmptyComment() {
    String dxl =
        """
        <note class='form'>
        <item name='$TITLE'><text>Smoke.theme</text></item>
        <item name='$Comment' sign='true'><text/></item>
        <item name='$Comment'><text>Hello World</text></item>
        </note>
        """;
    String out = DesignDxl.collapseCommentItems(dxl);
    assertEquals(1, out.split("\\$Comment", -1).length - 1);
    assertTrue(out.contains("Hello World"));
    assertFalse(out.contains("<text/>"));
    String one = "<note><item name='$Comment'><text>One</text></item></note>";
    assertEquals(one, DesignDxl.collapseCommentItems(one));
    assertNull(DesignDxl.collapseCommentItems(null));
    String empty =
        "<note><item name='$Comment'><text/></item><item name='$Comment'>no text</item></note>";
    String collapsed = DesignDxl.collapseCommentItems(empty);
    assertEquals(1, collapsed.split("\\$Comment", -1).length - 1);
    String broken =
        "<note><item name='$Comment'><text>A</item><item"
            + " name='$Comment'><text>B</text></item></note>";
    assertTrue(DesignDxl.collapseCommentItems(broken).contains("$Comment"));
    String noGt =
        "<note><item name='$Comment'><text</item><item"
            + " name='$Comment'><text>Keep</text></item></note>";
    assertTrue(DesignDxl.collapseCommentItems(noGt).contains("Keep"));
  }

  @Test
  void withoutReplicaIdKeepsTheDesignNote() {
    String dxl =
        "<form name='X' replicaid='C1258E90004E3F19'><noteinfo unid='U'/></noteinfo></form>";
    String out = DesignDxl.withoutReplicaId(dxl);
    assertFalse(out.toLowerCase().contains("replicaid"));
    assertTrue(out.contains("name='X'"));
    assertTrue(out.contains("<noteinfo unid='U'/>"));
    assertNull(DesignDxl.withoutReplicaId(null));
    assertEquals("  ", DesignDxl.withoutReplicaId("  "));
    String quoted =
        DesignDxl.withoutReplicaId(
            "<form name='URL -> X' REPLICAID=\"AAA\"><formula>ReplicaID=\"BBB\"</formula></form>");
    assertFalse(quoted.contains("REPLICAID="));
    assertTrue(quoted.contains("ReplicaID=\"BBB\""));
    assertTrue(quoted.contains("name='URL -> X'"));
  }

  @Test
  void forNewNoteRejectsBlank() {
    assertThrows(KeepExceptionWrongDataRequest.class, () -> DesignDxl.forNewNote("  "));
  }

  @Test
  void withNameSetsRootAndItems() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <form name='Old' xmlns='http://www.lotus.com/dxl'>
        <item name='$TITLE'><text>Old</text></item>
        <item name='$$ScriptName'><text>Old</text></item>
        </form>
        """;
    String out = DesignDxl.withName(dxl, "NewForm", "form");
    assertEquals("NewForm", DesignDxl.requireDesignName(out, "form"));
    assertTrue(out.contains(">NewForm<"));
  }

  @Test
  void withNameRewritesXPageFileNameAndClassNames() throws Exception {
    String dxl =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/xpage.dxl"));
    String out = DesignDxl.withName(dxl, "SmokeXPage.xsp", "note");
    assertEquals("SmokeXPage.xsp", DesignDxl.requireDesignName(out, "note"));
    assertTrue(out.contains("<item name='$FileNames' sign='true'><text>SmokeXPage.xsp</text>"));
    assertTrue(out.contains("<item name='$ClassData0'"));
    assertTrue(out.contains("<item name='$ClassData1'"));
    assertTrue(out.contains("WEB-INF/classes/xsp/SmokeXPage.class"));
    assertFalse(out.contains("WEB-INF/classes/xsp/Newxpage.class"));
  }

  @Test
  void withNameRewritesFolderNameAndSharedField() throws Exception {
    String folder =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/folder.dxl"));
    String namedFolder = DesignDxl.withName(folder, "ProbeFolder", "folder");
    assertEquals("ProbeFolder", DesignDxl.requireDesignName(namedFolder, "folder"));
    assertTrue(namedFolder.contains("<item name='$Name' sign='true'><text>ProbeFolder</text>"));
    assertFalse(namedFolder.contains(">newfolder<"));

    String field =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/sharedfield.dxl"));
    String namedField = DesignDxl.withName(field, "ProbeSharedField", "sharedfield");
    assertEquals("ProbeSharedField", DesignDxl.requireDesignName(namedField, "sharedfield"));
    assertTrue(namedField.contains("name='ProbeSharedField'"));
    assertFalse(namedField.contains("newsharedfield"));
  }

  @Test
  void withNameRewritesNonXspFileNames() throws Exception {
    String jar =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/jar.dxl"));
    String namedJar = DesignDxl.withName(jar, "ProbeJar.jar", "note");
    assertTrue(namedJar.contains("<text>ProbeJar.jar</text>"));
    assertFalse(namedJar.contains("Default-Jar.jar"));

    String theme =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/theme.dxl"));
    String namedTheme = DesignDxl.withName(theme, "ProbeTheme", "note");
    assertTrue(namedTheme.contains("<text>ProbeTheme.theme</text>"));
    assertFalse(namedTheme.contains("newtheme.theme"));
  }

  @Test
  void rewriteStarterCommentsUsesRequestedName() {
    String agent = "<lotusscript>Agent newagentlotusscript</lotusscript>";
    assertEquals(
        "<lotusscript>Agent ProbeAgentLs</lotusscript>",
        DesignDxl.rewriteStarterComments(agent, "ProbeAgentLs"));
    String library = "<lotusscript>Library newscriptlibrarylotusscript</lotusscript>";
    assertEquals(
        "<lotusscript>Library ProbeLibLs</lotusscript>",
        DesignDxl.rewriteStarterComments(library, "ProbeLibLs"));
    assertNull(DesignDxl.rewriteStarterComments(null, "Probe"));
    assertEquals("keep", DesignDxl.rewriteStarterComments("keep", " "));
  }

  @Test
  void requireDesignNameUsesTitlePipeSegment() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <view xmlns='http://www.lotus.com/dxl'>
        <item name='$TITLE'><text>Hello|Alias</text></item>
        </view>
        """;
    assertEquals("Hello", DesignDxl.requireDesignName(dxl, "view"));
  }

  @Test
  void requireRootOnlyAcceptsSingletonRoots() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <helpaboutdocument xmlns='http://www.lotus.com/dxl'/>
        """;
    DesignDxl.requireRootOnly(dxl, "helpaboutdocument");
  }

  @Test
  void aclReplaceKeepsDefaultAndLocalDomainServers() throws Exception {
    String blank =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/blank/acl_default.dxl"));
    DesignDxl.requireProtectedAclEntries(blank);
    DesignDxl.requireProtectedAclEntries(
        """
        <acl xmlns='http://www.lotus.com/dxl'>
        <aclentry name='-default-' level='editor'/>
        <aclentry name='localdomainservers' level='manager'/>
        </acl>
        """);
  }

  @Test
  void aclReplaceRejectsAPayloadThatDropsAProtectedEntry() {
    String noDefault =
        """
        <acl>
        <aclentry name='LocalDomainServers' level='manager'/>
        <logentry>updated -Default-</logentry>
        </acl>
        """;
    String noServers =
        """
        <acl>
        <aclentry name='-Default-' level='noaccess'/>
        </acl>
        """;
    String neither = "<acl><aclentry name='Anonymous' level='noaccess'/></acl>";
    KeepExceptionWrongDataRequest missingDefault =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> DesignDxl.requireProtectedAclEntries(noDefault));
    assertTrue(missingDefault.getMessage().contains("-Default-"));
    assertFalse(missingDefault.getMessage().contains("LocalDomainServers"));
    KeepExceptionWrongDataRequest missingServers =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> DesignDxl.requireProtectedAclEntries(noServers));
    assertTrue(missingServers.getMessage().contains("LocalDomainServers"));
    KeepExceptionWrongDataRequest missingBoth =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> DesignDxl.requireProtectedAclEntries(neither));
    assertTrue(missingBoth.getMessage().contains("-Default-"));
    assertTrue(missingBoth.getMessage().contains("LocalDomainServers"));
  }

  @Test
  void requireDesignNameRejectsWrongRoot() {
    String dxl = "<?xml version='1.0'?><form name='X' xmlns='http://www.lotus.com/dxl'/>";
    assertThrows(
        KeepExceptionWrongDataRequest.class, () -> DesignDxl.requireDesignName(dxl, "view"));
  }

  @Test
  void sharedActionsDefaultsToActionsWhenNameless() throws Exception {
    String dxl =
        """
        <sharedactions xmlns='http://www.lotus.com/dxl' maxid='1'>
        <action title='Go' id='1'/>
        </sharedactions>
        """;
    assertEquals("$ACTIONS", DesignDxl.requireSharedActionsName(dxl));
    String fixed = DesignDxl.ensureSharedActionsDxl(dxl, null);
    assertTrue(fixed.contains("name='$ACTIONS'") || fixed.contains("name=\"$ACTIONS\""));
    assertTrue(fixed.contains("$$ScriptName"));
    assertTrue(fixed.contains("$ACTIONS"));
  }

  @Test
  void sharedActionsRejectsANonSingletonName() throws Exception {
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> DesignDxl.requireSharedActionsSingleton("ProbeSharedActions"));
    assertThrows(
        KeepExceptionWrongDataRequest.class, () -> DesignDxl.requireSharedActionsSingleton(null));
    DesignDxl.requireSharedActionsSingleton("$ACTIONS");
  }

  @Test
  void withNameRewritesAppletStarterClass() throws Exception {
    String applet =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/applet.dxl"));
    String named = DesignDxl.withName(applet, "ProbeApplet", "appletresource");
    assertTrue(named.contains("name='ProbeApplet'") || named.contains("name=\"ProbeApplet\""));
    assertTrue(named.contains("ProbeApplet.java"));
    assertTrue(named.contains("class ProbeApplet"));
    assertFalse(named.contains("DefaultApplet"));
  }

  @Test
  void withNameRewritesImageStarterIdentity() throws Exception {
    String image =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/image.dxl"));
    String gif = DesignDxl.withName(image, "ProbeImage.gif", "imageresource");
    assertTrue(gif.contains("imagename='ProbeImage.gif'"));
    assertTrue(gif.contains("<gif>"));
    assertFalse(gif.contains("<png>"));
    assertTrue(gif.contains("image/gif"));
    assertFalse(gif.contains("projectkeep.png"));
    String png = DesignDxl.withName(image, "ProbeImage.png", "imageresource");
    assertTrue(png.contains("imagename='ProbeImage.png'"));
    assertTrue(png.contains("<png>"));
    assertTrue(png.contains("image/png"));
  }

  @Test
  void forNewNoteStripsDesignerHelpComment() throws Exception {
    String dxl =
        """
        <?xml version='1.0'?>
        <view name='X' comment='https://help.hcl-software.com/dom_designer/14.5.1/index.html'
         xmlns='http://www.lotus.com/dxl'>
        <item name='$Comment'><text>https://help.hcl-software.com/dom_designer/14.5.1/index.html</text></item>
        </view>
        """;
    String out = DesignDxl.forNewNote(dxl);
    assertFalse(out.contains("help.hcl-software.com"));
    assertNull(DesignDxl.withoutDesignerHelpComment(null));
  }

  @Test
  void withNameRewritesDataconnectionStarterIdentity() throws Exception {
    String dxl =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/dataconnection.dxl"));
    String named = DesignDxl.withName(dxl, "ProbeDataConnection", "dataconnection");
    assertTrue(named.contains("name='ProbeDataConnection'"));
    assertTrue(named.contains("datasource='ProbeDataConnection'"));
    assertTrue(named.contains("objectname='ProbeDataConnection'"));
    assertFalse(named.contains("DefaultDSN"));
    assertFalse(named.contains("DefaultTable"));
    assertEquals(null, DataconnectionStarter.withName(null, "ProbeDataConnection"));
    assertEquals("  ", DataconnectionStarter.withName("  ", "ProbeDataConnection"));
  }

  @Test
  void withNameRewritesFileNamesAndSharedFieldFallbacks() throws Exception {
    String field = "<sharedfield name='Old'><field type='text'/></sharedfield>";
    String namedField = DesignDxl.withName(field, "ProbeSharedField", "sharedfield");
    assertTrue(namedField.contains("name='ProbeSharedField'"));
    String names = "<note name='Old'><item name='$FileNames'><text>folder/old</text></item></note>";
    assertTrue(DesignDxl.withName(names, "Probe", "note").contains("<text>Probe</text>"));
    String dotted = "<note name='Old'><item name='$FileNames'><text>old.theme</text></item></note>";
    assertTrue(DesignDxl.withName(dotted, "ProbeTheme", "note").contains("ProbeTheme.theme"));
    String pathName = "<note name='Old'><item name='$FileNames'><text>old.jar</text></item></note>";
    assertTrue(DesignDxl.withName(pathName, "lib/Probe.jar", "note").contains("lib/Probe.jar"));
  }

  @Test
  void compositeStarterRewritesFileNames() throws Exception {
    String dxl =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/compositeapplication.dxl"));
    String named = DesignDxl.withName(dxl, "ProbeCompositeApp", "note");
    assertTrue(named.contains("ProbeCompositeApp.xml"));
    assertFalse(named.contains("DefaultCompositeApplication.xml"));
    byte[] raw =
        java.util.Base64.getMimeDecoder().decode(fileDataBody(named).replaceAll("\\s+", ""));
    int xmlEnd = raw.length;
    for (int i = 42; i < raw.length; i++) {
      if (raw[i] == 0) {
        xmlEnd = i;
        break;
      }
    }
    String xml = new String(raw, 42, xmlEnd - 42, java.nio.charset.StandardCharsets.ISO_8859_1);
    assertTrue(xml.contains("ProbeCompositeApp"));
    assertFalse(xml.contains("notes:///[rep_id]/"));
    assertFalse(xml.contains("Discussion"));
  }

  @Test
  void compositeComponentStarterRewritesInnerName() throws Exception {
    String dxl =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/compositecomponent.dxl"));
    String named = DesignDxl.withName(dxl, "ProbeCompositeComponent", "note");
    assertTrue(named.contains("ProbeCompositeComponent.component"));
    byte[] raw =
        java.util.Base64.getMimeDecoder().decode(fileDataBody(named).replaceAll("\\s+", ""));
    String xml = new String(raw, 42, raw.length - 42, java.nio.charset.StandardCharsets.UTF_8);
    assertTrue(xml.contains("name=\"ProbeCompositeComponent\""));
    assertFalse(xml.contains("Default-CompositeComponent"));
    byte[] starter =
        java.util.Base64.getMimeDecoder().decode(fileDataBody(dxl).replaceAll("\\s+", ""));
    assertEquals(starter.length, raw.length);
    assertArrayEquals(java.util.Arrays.copyOf(starter, 42), java.util.Arrays.copyOf(raw, 42));
  }

  @Test
  void ensureProtectedAclEntriesInjectsMissingServers() throws Exception {
    String noServers =
        """
        <acl>
        <aclentry name='-Default-' level='noaccess'/>
        </acl>
        """;
    String fixed = DesignDxl.ensureProtectedAclEntries(noServers);
    DesignDxl.requireProtectedAclEntries(fixed);
    assertTrue(fixed.contains("LocalDomainServers"));
  }

  @Test
  void wrapAclForImportPutsBareAclInsideDatabase() {
    String acl = "<acl xmlns='http://www.lotus.com/dxl'><aclentry name='-Default-'/></acl>";
    String wrapped = DesignDxl.wrapAclForImport(acl);
    assertTrue(wrapped.startsWith("<database"));
    assertTrue(wrapped.contains(acl));
    assertTrue(wrapped.endsWith("</database>"));
    assertEquals(wrapped, DesignDxl.wrapAclForImport(wrapped));
  }

  private static String fileDataBody(String dxl) {
    int start = dxl.indexOf("<rawitemdata");
    start = dxl.indexOf('>', start) + 1;
    int end = dxl.indexOf("</rawitemdata>", start);
    return dxl.substring(start, end);
  }
}
