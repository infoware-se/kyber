package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class XPagesCompiledTest {

  @Test
  void javaSimpleNameCapitalizesTheStarterFile() {
    assertEquals("Newxpage", XPagesCompiled.javaSimpleName("newxpage.xsp"));
    assertEquals("SmokeXPage", XPagesCompiled.javaSimpleName("SmokeXPage.xsp"));
    assertEquals("Home", XPagesCompiled.javaSimpleName("Home.xsp"));
  }

  @Test
  void withFileNameRenamesCustomControlClasses() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/customcontrol.dxl"));
    String out = XPagesCompiled.withFileName(dxl, "SmokeControl.xsp");
    assertEquals("SmokeControl.xsp", XPagesCompiled.fileName(out));
    assertTrue(out.contains("WEB-INF/classes/xsp/SmokeControl.class"));
    assertFalse(out.contains("Newcustomcontrol"));
    assertTrue(classBytesContain(out, "$ClassData0", "xsp/SmokeControl"));
    assertTrue(configXml(out).contains("SmokeControl"));
    assertFalse(configXml(out).contains("newcustomcontrol"));
  }

  @Test
  void prepareWriteRestoresClassesWhenSourceIsUnchanged() throws Exception {
    String live = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String incoming =
        """
        <?xml version='1.0' encoding='utf-8'?>
        <note xmlns='http://www.lotus.com/dxl' class='form' name='Probe.xsp'>
        <item name='$TITLE'><text>Probe.xsp</text></item>
        <item name='$FileNames'><text>Probe.xsp</text></item>
        <item name='$Flags'><text>gC~4K</text></item>
        </note>
        """;
    String out = XPagesCompiled.prepareWrite(incoming, live);
    assertTrue(XPagesCompiled.hasClassData(out));
    assertTrue(out.contains("$FileData"));
    assertEquals("Probe.xsp", XPagesCompiled.fileName(out));
    assertTrue(out.contains("WEB-INF/classes/xsp/Probe.class"));
    assertTrue(classBytesContain(out, "$ClassData1", "xsp/Probe"));
  }

  @Test
  void prepareWriteDropsStaleClassesWhenSourceChanged() throws Exception {
    String live = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String changed =
        live.replace(
            "<item name='$FileData' sign='true'>",
            "<item name='$FileData' sign='true' kyber='changed'>");
    // Same class bytes, different FileData payload marker is not enough; change the raw bytes.
    changed = changed.replaceFirst("YQAYAAAAAABlAAAA", "YQAYAAAAAABlAAAB");
    String out = XPagesCompiled.prepareWrite(changed, live);
    assertFalse(XPagesCompiled.hasClassData(out));
  }

  @Test
  void clonedWriteRenamesCompiledClassIdentity() throws Exception {
    String live = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String cloned =
        live.replace("newxpage.xsp", "KyberXpage.xsp").replace("Newxpage.xsp", "KyberXpage.xsp");
    String out = XPagesCompiled.alignClassIdentity(cloned);
    assertEquals("KyberXpage.xsp", XPagesCompiled.fileName(out));
    assertTrue(classBytesContain(out, "$ClassData0", "xsp/KyberXpage"));
    assertFalse(classBytesContain(out, "$ClassData1", "xsp/Newxpage"));
  }

  @Test
  void prepareWriteAlignsCompiledIdentityAndBlankInputs() throws Exception {
    String live = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    assertEquals(null, XPagesCompiled.prepareWrite(null, live));
    assertEquals(live, XPagesCompiled.prepareWrite(live, live));
    String noClasses = XPagesCompiled.dropClasses(live);
    assertTrue(XPagesCompiled.hasClassData(XPagesCompiled.prepareWrite(noClasses, live)));
    String changed = noClasses.replaceFirst("YQAYAAAAAABlAAAA", "YQAYAAAAAABlAAAB");
    assertFalse(XPagesCompiled.hasClassData(XPagesCompiled.prepareWrite(changed, live)));
    String mismatched =
        live.replace("newxpage.xsp", "KyberXpage.xsp")
            .replace(">Newxpage.xsp<", ">KyberXpage.xsp<");
    String dropped = XPagesCompiled.alignClassIdentity(mismatched);
    assertTrue(dropped.contains("$FileNames"));
    String cloned =
        live.replace("newxpage.xsp", "KyberXpage.xsp").replace("Newxpage.xsp", "KyberXpage.xsp");
    String aligned = XPagesCompiled.prepareWrite(cloned, live);
    assertTrue(classBytesContain(aligned, "$ClassData0", "xsp/KyberXpage"));
    assertEquals(null, XPagesCompiled.alignClassIdentity(null));
    assertEquals("  ", XPagesCompiled.alignClassIdentity("  "));
    assertEquals("<xpage/>", XPagesCompiled.alignClassIdentity("<xpage/>"));
  }

  @Test
  void renamedStarterClassSizeMatchesTheClassFile() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    String out = XPagesCompiled.withFileName(dxl, "IssueProbe.xsp");
    Matcher size =
        Pattern.compile("(?is)\\$ClassSize1'[^>]*>\\s*<number>(\\d+)</number>").matcher(out);
    assertTrue(size.find());
    assertEquals(Integer.parseInt(size.group(1)), classFileLength(out, "$ClassData1"));
    assertTrue(classBytesContain(out, "$ClassData1", "xsp/IssueProbe"));
  }

  private static String configXml(String dxl) {
    byte[] decoded = decodeItem(dxl, "$ConfigData");
    return new String(decoded, 42, decoded.length - 42, StandardCharsets.UTF_8);
  }

  private static boolean classBytesContain(String dxl, String item, String token) {
    byte[] decoded = decodeItem(dxl, item);
    return new String(decoded, StandardCharsets.ISO_8859_1).contains(token);
  }

  private static int classFileLength(String dxl, String item) {
    byte[] decoded = decodeItem(dxl, item);
    for (int i = 0; i + 3 < decoded.length; i++) {
      if (decoded[i] == (byte) 0xCA
          && decoded[i + 1] == (byte) 0xFE
          && decoded[i + 2] == (byte) 0xBA
          && decoded[i + 3] == (byte) 0xBE) {
        return decoded.length - i;
      }
    }
    return -1;
  }

  private static byte[] decodeItem(String dxl, String item) {
    Matcher matcher =
        Pattern.compile(
                "(?is)<item\\s+name=['\"]"
                    + Pattern.quote(item)
                    + "['\"][^>]*>\\s*<rawitemdata\\b[^>]*>(.*?)</rawitemdata>")
            .matcher(dxl);
    assertTrue(matcher.find());
    return Base64.getMimeDecoder().decode(matcher.group(1).replaceAll("\\s", ""));
  }
}
