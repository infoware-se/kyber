package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class XPagesCompileTest {

  @BeforeAll
  static void useHostedStubsWhenDesignerJarsAreMissing() {
    Path stubs = Path.of("target-hosted/test-classes");
    if (Files.isDirectory(stubs)
        && (System.getProperty("kyber.xpages.classpath") == null
            || System.getProperty("kyber.xpages.classpath").isBlank())) {
      System.setProperty("kyber.xpages.classpath", stubs.toAbsolutePath().toString());
    }
  }

  @Test
  void fileDataXmlReadsTheStarterView() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String xml = XPagesCompile.fileDataXml(dxl);
    assertTrue(xml.contains("<xp:view"));
    assertTrue(xml.contains("</xp:view>"));
  }

  @Test
  void generateJavaBuildsAnEmptyStarterPage() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String java = XPagesCompile.generateJava("SmokeXPage", XPagesCompile.fileDataXml(dxl), false);
    assertTrue(java.contains("class SmokeXPage"));
    assertTrue(java.contains("class SmokeXPagePage"));
    assertTrue(java.contains("UIViewRootEx2"));
    assertFalse(java.contains("isCustomControl"));
  }

  @Test
  void generateJavaMarksACustomControl() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/customcontrol.dxl"));
    String java = XPagesCompile.generateJava("SmokeControl", XPagesCompile.fileDataXml(dxl), true);
    assertTrue(java.contains("isCustomControl() { return true; }"));
  }

  @Test
  void generateJavaWritesLiteralText() throws Exception {
    String xml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <xp:view xmlns:xp="http://www.ibm.com/xsp/core">Kyber XPage</xp:view>
        """;
    String java = XPagesCompile.generateJava("KyberXpage", xml, false);
    assertTrue(java.contains("Kyber XPage"));
    assertTrue(java.contains("EMPTY_MARKUP"));
  }

  @Test
  void generateJavaWritesAButton() throws Exception {
    String xml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <xp:view xmlns:xp="http://www.ibm.com/xsp/core">
          <xp:button id="button1" value="Go"></xp:button>
        </xp:view>
        """;
    String java = XPagesCompile.generateJava("ProbeButton", xml, false);
    assertTrue(java.contains("XspCommandButton"));
    assertTrue(java.contains("button1"));
    assertTrue(java.contains("Go"));
    String nested =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <xp:view xmlns:xp="http://www.ibm.com/xsp/core">
          <xp:button id="button2"><xp:this.value>Save</xp:this.value></xp:button>
          <xp:inputText id="inputText1" value="Ada"></xp:inputText>
        </xp:view>
        """;
    String nestedJava = XPagesCompile.generateJava("ProbeNested", nested, false);
    assertTrue(nestedJava.contains("Save"));
    assertTrue(nestedJava.contains("XspInputText"));
    assertTrue(nestedJava.contains("Ada"));
  }

  @Test
  void generateJavaWritesAViewPanelAndComboBox() throws Exception {
    String xml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <xp:view xmlns:xp="http://www.ibm.com/xsp/core">
          <xp:viewPanel id="viewPanel1" rows="10"></xp:viewPanel>
          <xp:comboBox id="comboBox1" value="Ada">
            <xp:selectItem itemLabel="Ada" itemValue="Ada"></xp:selectItem>
          </xp:comboBox>
        </xp:view>
        """;
    String java = XPagesCompile.generateJava("ProbeViewPanel", xml, false);
    assertTrue(java.contains("XspViewPanel"));
    assertTrue(java.contains("viewPanel1"));
    assertTrue(java.contains("XspSelectOneMenu"));
    assertTrue(java.contains("UISelectItemEx"));
    assertTrue(java.contains("setItemLabel(\"Ada\")"));
    assertTrue(java.contains("setItemValue(\"Ada\")"));
    assertTrue(java.contains("Ada"));
  }

  @Test
  void wrapClassKeepsTheCafeHeaderAfterTheDominoPrefix() {
    byte[] classFile = new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 61};
    byte[] wrapped = XPagesCompile.wrapClass(classFile);
    assertEquals(50, wrapped.length);
    assertEquals((byte) 0xCA, wrapped[42]);
    assertEquals(8, wrapped[8] & 0xFF);
  }

  @Test
  void withCompiledClassesRebuildsMissingStarterClassesWhenJavacIsPresent() throws Exception {
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String named =
        XPagesCompiled.withFileName(XPagesCompiled.dropClasses(starter), "ProbeXpage.xsp");
    assertFalse(XPagesCompiled.hasClassData(named));
    String compiled = XPagesCompile.withCompiledClasses(named, false);
    assertTrue(XPagesCompiled.hasClassData(compiled));
    assertTrue(compiled.contains("WEB-INF/classes/xsp/ProbeXpage.class"));
    assertEquals("ProbeXpage.xsp", XPagesCompiled.fileName(compiled));
  }
}
