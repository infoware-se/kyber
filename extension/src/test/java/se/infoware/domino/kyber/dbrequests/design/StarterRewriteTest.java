package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class StarterRewriteTest {

  @Test
  void appletStarterRewritesTheClass() {
    assertNull(AppletStarter.withName(null, "ProbeApplet"));
    assertEquals("plain", AppletStarter.withName("plain", "ProbeApplet"));
    String starter = "DefaultApplet.java DefaultApplet.class class DefaultApplet";
    String named = AppletStarter.withName(starter, "Probe Applet");
    assertTrue(named.contains("Probe_Applet.java"));
    assertTrue(named.contains("class Probe_Applet"));
    assertFalse(named.contains("DefaultApplet"));
  }

  @Test
  void imageStarterFollowsTheRequestedExtension() throws Exception {
    String starter = Files.readString(Path.of("src/main/resources/defaults/image.dxl"));
    assertNull(ImageStarter.withName(null, "Probe.gif"));
    assertEquals("plain", ImageStarter.withName("plain", "Probe.gif"));
    String gif = ImageStarter.withName(starter, "Probe.gif");
    assertTrue(gif.contains("<gif>"));
    assertTrue(gif.contains("image/gif"));
    assertTrue(gif.contains("imagename='Probe.gif'"));
    String jpeg = ImageStarter.withName(starter, "Probe.jpg");
    assertTrue(jpeg.contains("<jpeg>"));
    assertTrue(jpeg.contains("image/jpeg"));
    assertTrue(ImageStarter.withName(starter, "Probe.jpeg").contains("<jpeg>"));
    assertEquals(starter, ImageStarter.withName(starter, " "));
    String noPng = starter.replace("<png>", "<raw>").replace("</png>", "</raw>");
    assertTrue(ImageStarter.withName(noPng, "Probe.gif").contains("imagename='Probe.gif'"));
    String png = ImageStarter.withName(starter, "Probe.png");
    assertTrue(png.contains("<png>"));
    String quoted = starter.replace("imagename='projectkeep.png'", "imagename=\"projectkeep.png\"");
    assertTrue(ImageStarter.withName(quoted, "Probe.png").contains("imagename=\"Probe.png\""));
    String noImageName = starter.replace(" imagename='projectkeep.png'", "");
    assertTrue(ImageStarter.withName(noImageName, "Probe.png").contains("imagename='Probe.png'"));
  }

  @Test
  void compositeComponentStarterKeepsPayloadLength() throws Exception {
    String starter =
        Files.readString(Path.of("src/main/resources/defaults/compositecomponent.dxl"));
    assertNull(CompositeComponentStarter.withName(null, "Probe"));
    assertEquals("plain", CompositeComponentStarter.withName("plain", "Probe"));
    assertEquals(starter, CompositeComponentStarter.withName(starter, " "));
    String named = CompositeComponentStarter.withName(starter, "ProbeCompositeComponent");
    byte[] raw = decodeFileData(named);
    String xml = new String(raw, 42, raw.length - 42, StandardCharsets.UTF_8);
    assertTrue(xml.contains("ProbeCompositeComponent"));
    assertEquals(decodeFileData(starter).length, raw.length);
    String longer = CompositeComponentStarter.withName(starter, "ProbeCompositeComponentLongName");
    byte[] longRaw = decodeFileData(longer);
    assertEquals(raw.length, longRaw.length);
    assertTrue(
        new String(longRaw, 42, longRaw.length - 42, StandardCharsets.UTF_8)
            .contains("ProbeCompositeComponentLongName"));
    assertEquals(named, CompositeComponentStarter.withName(named, "Probe"));
    String bad =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>", "<rawitemdata type='1'>@@@</rawitemdata>");
    assertEquals(bad, CompositeComponentStarter.withName(bad, "Probe"));
    assertEquals("xml", CompositeComponentStarter.keepPayloadLength("xml", 3));
    assertNull(CompositeComponentStarter.keepPayloadLength(null, 3));
    assertNull(CompositeComponentStarter.keepPayloadLength("no close tag here extra", 8));
    String padded = CompositeComponentStarter.keepPayloadLength("<component>ab</component>", 26);
    assertEquals(26, padded.getBytes(StandardCharsets.UTF_8).length);
    assertTrue(padded.contains("</component>"));
    String shrunk = CompositeComponentStarter.keepPayloadLength("<component>ab  </component>", 25);
    assertEquals(25, shrunk.getBytes(StandardCharsets.UTF_8).length);
    assertNull(CompositeComponentStarter.keepPayloadLength("<component>abcdef</component>", 10));
    assertNull(CompositeComponentStarter.keepPayloadLength("ab", 4));
    String spaced = CompositeComponentStarter.keepPayloadLength("< a>x  </component>", 18);
    assertEquals(18, spaced.getBytes(StandardCharsets.UTF_8).length);
    String shortData =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>",
            "<rawitemdata type='1'>YQAYAAAA</rawitemdata>");
    assertEquals(shortData, CompositeComponentStarter.withName(shortData, "Probe"));
  }

  @Test
  void compositeApplicationStarterBecomesEmptyAndKeepsLength() throws Exception {
    String starter =
        Files.readString(Path.of("src/main/resources/defaults/compositeapplication.dxl"));
    assertEquals("plain", CompositeApplicationStarter.withName("plain", "Probe"));
    assertEquals(starter, CompositeApplicationStarter.withName(starter, " "));
    assertNull(CompositeApplicationStarter.withName(null, "Probe"));
    String named = CompositeApplicationStarter.withName(starter, "ProbeCompositeApp");
    byte[] raw = decodeFileData(named);
    byte[] original = decodeFileData(starter);
    assertEquals(original.length, raw.length);
    for (int i = 0; i < 42; i++) {
      assertEquals(original[i], raw[i]);
    }
    String latin = new String(raw, StandardCharsets.ISO_8859_1);
    assertTrue(latin.contains("ProbeCompositeApp"));
    assertFalse(latin.contains("notes:///[rep_id]/"));
    assertFalse(latin.contains("com.ibm.portal.blank.paa"));
    assertFalse(latin.contains("Discussion"));
    assertFalse(latin.contains("discussiontabicon"));
    assertArrayEquals(raw, CompositeApplicationStarter.blankDiscussion(raw));
    assertNull(CompositeApplicationStarter.blankDiscussion(null));
    String bound = CompositeApplicationStarter.prepareIncoming(null, named);
    byte[] boundRaw = decodeFileData(bound);
    assertEquals(raw.length, boundRaw.length);
    assertTrue(new String(boundRaw, StandardCharsets.ISO_8859_1).contains("ProbeCompositeApp"));
    assertEquals("  ", CompositeApplicationStarter.prepareIncoming(null, "  "));
    byte[] starterBound = CompositeApplicationStarter.bindReplica(original, "C1258EDE0008B8AC");
    String starterLatin = new String(starterBound, StandardCharsets.ISO_8859_1);
    assertEquals(original.length, starterBound.length);
    assertTrue(starterLatin.contains("C1258EDE0008B8AC"));
    assertFalse(starterLatin.contains("notes:///[rep_id]/"));
    byte[] replicaBound = CompositeApplicationStarter.bindReplica(raw, "C1258EDE0008B8AC");
    assertEquals(raw.length, replicaBound.length);
    String replicaLatin = new String(replicaBound, StandardCharsets.ISO_8859_1);
    assertFalse(replicaLatin.contains("[rep_id]"));
    assertFalse(replicaLatin.contains("Discussion"));
    assertEquals(
        replicaBound.length,
        CompositeApplicationStarter.bindReplica(replicaBound, "C1258EDE0008B8AC").length);
    String bad =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>", "<rawitemdata type='1'>@@@</rawitemdata>");
    assertEquals(bad, CompositeApplicationStarter.withName(bad, "Probe"));
    String noData = "<note name='X'><item name='$TITLE'><text>X</text></item></note>";
    assertEquals(noData, CompositeApplicationStarter.withName(noData, "Probe"));
    String shortData =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>",
            "<rawitemdata type='1'>YQAYAAAA</rawitemdata>");
    assertEquals(shortData, CompositeApplicationStarter.withName(shortData, "Probe"));
    String quoted = starter.replace("name='$FileData'", "name=\"$FileData\"");
    assertTrue(
        new String(
                decodeFileData(CompositeApplicationStarter.withName(quoted, "ProbeQuoted")),
                StandardCharsets.ISO_8859_1)
            .contains("ProbeQuoted"));
    assertArrayEquals(raw, CompositeApplicationStarter.bindReplica(raw, "short"));
    assertNull(CompositeApplicationStarter.bindReplica(null, "C1258EDE0008B8AC"));
    byte[] noPlaceholder = "abcdefghij".getBytes(StandardCharsets.ISO_8859_1);
    assertArrayEquals(
        noPlaceholder, CompositeApplicationStarter.bindReplica(noPlaceholder, "C1258EDE0008B8AC"));
    assertNull(CompositeApplicationStarter.emptyPrefix(original, 42, "x".repeat(20000)));
    byte[] noNul = original.clone();
    for (int i = 42; i < noNul.length; i++) {
      if (noNul[i] == 0) {
        noNul[i] = 'x';
      }
    }
    assertTrue(
        CompositeApplicationStarter.emptyPrefix(noNul, noNul.length, "ProbeNoNul").length
            == noNul.length);
    String escaped = CompositeApplicationStarter.withName(starter, "A&B<C>");
    assertTrue(
        new String(decodeFileData(escaped), StandardCharsets.ISO_8859_1)
            .contains("A&amp;B&lt;C&gt;"));
  }

  @Test
  void wiringStarterBecomesEmptyAndDropsBody() throws Exception {
    String starter = Files.readString(Path.of("src/main/resources/defaults/wiringproperties.dxl"));
    assertEquals("plain", WiringStarter.withName("plain", "Probe"));
    assertEquals(starter, WiringStarter.withName(starter, " "));
    assertNull(WiringStarter.withName(null, "Probe"));
    String named = WiringStarter.withName(starter, "ProbeWiring");
    assertFalse(named.contains("name='$Body'"));
    byte[] raw = decodeFileData(named);
    byte[] original = decodeFileData(starter);
    assertEquals(original.length, raw.length);
    String latin = new String(raw, StandardCharsets.ISO_8859_1);
    assertTrue(latin.contains("ProbeWiring"));
    assertFalse(latin.contains("Property Broker WSDL"));
    assertFalse(latin.contains("CreateNewMemoUsingEmailAddress"));
    assertEquals(named, WiringStarter.withName(named, "ProbeWiring"));
    assertEquals(named, WiringStarter.prepareIncoming(named));
    assertEquals("  ", WiringStarter.prepareIncoming("  "));
    assertNull(WiringStarter.prepareIncoming(null));
    String quoted = starter.replace("name='$Body'", "name=\"$Body\"");
    assertFalse(WiringStarter.dropBody(quoted).contains("$Body"));
    assertEquals("plain", WiringStarter.dropBody("plain"));
    String bad =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>", "<rawitemdata type='1'>@@@</rawitemdata>");
    assertEquals(bad, WiringStarter.withName(bad, "Probe"));
    String noData = "<note name='X'><item name='$TITLE'><text>X</text></item></note>";
    assertEquals(noData, WiringStarter.withName(noData, "Probe"));
    String shortData =
        starter.replaceFirst(
            "(?s)<rawitemdata[^>]*>.*?</rawitemdata>",
            "<rawitemdata type='1'>YQAYAAAA</rawitemdata>");
    assertEquals(shortData, WiringStarter.withName(shortData, "Probe"));
    String quotedFileData = starter.replace("name='$FileData'", "name=\"$FileData\"");
    assertTrue(
        new String(
                decodeFileData(WiringStarter.withName(quotedFileData, "ProbeQuoted")),
                StandardCharsets.ISO_8859_1)
            .contains("ProbeQuoted"));
    assertNull(WiringStarter.emptyPrefix(original, 42, "x".repeat(20000)));
    assertNull(WiringStarter.dropBody(null));
    assertEquals("<item name='$Body'>", WiringStarter.dropBody("<item name='$Body'>"));
    String escaped = WiringStarter.withName(starter, "A\"B");
    assertTrue(
        new String(decodeFileData(escaped), StandardCharsets.ISO_8859_1).contains("A&quot;B"));
  }

  private static byte[] decodeFileData(String dxl) {
    int start = dxl.indexOf("<rawitemdata");
    start = dxl.indexOf('>', start) + 1;
    int end = dxl.indexOf("</rawitemdata>", start);
    return Base64.getMimeDecoder().decode(dxl.substring(start, end).replaceAll("\\s+", ""));
  }
}
