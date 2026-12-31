package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ImageDxlFixTest {

  @Test
  void addsImageNameAndPngMimeWhenMissing() {
    String dxl =
        """
        <imageresource name='ProbePng.png' xmlns='http://www.lotus.com/dxl'>
        <png>iVBORw0KGgo=</png>
        </imageresource>
        """;
    String fixed = ImageDxlFix.prepareIncomingDxl(dxl);
    assertTrue(fixed.contains("imagename='ProbePng.png'"));
    assertTrue(fixed.contains("$MimeType"));
    assertTrue(fixed.contains("image/png"));
    assertEquals(fixed, ImageDxlFix.prepareIncomingDxl(fixed));
  }

  @Test
  void keepsAnExplicitMimeType() {
    String dxl =
        """
        <imageresource name='ProbePng.png' imagename='ProbePng.png'>
        <png>iVBORw0KGgo=</png>
        <item name='$MimeType'><text>image/png</text></item>
        </imageresource>
        """;
    String fixed = ImageDxlFix.prepareIncomingDxl(dxl);
    assertEquals(1, fixed.split("\\$MimeType", -1).length - 1);
  }

  @Test
  void restoresImagenameOnExportWhenDominoDroppedIt() {
    String exported =
        """
        <imageresource name='ProbePng.png'>
        <png>iVBORw0KGgo=</png>
        </imageresource>
        """;
    String restored = ImageDxlFix.restoreExportedDxl(exported, "ProbePng.png");
    assertTrue(restored.contains("imagename='ProbePng.png'"));
    assertEquals(restored, ImageDxlFix.restoreExportedDxl(restored, "ProbePng.png"));
  }

  @Test
  void gifAndJpegMimeComeFromThePayloadOrFileName() {
    assertEquals(
        "image/gif",
        ImageDxlFix.mimeOf("<imageresource name='x'><gif>R0lGOD</gif></imageresource>", "x"));
    assertEquals(
        "image/jpeg",
        ImageDxlFix.mimeOf("<imageresource name='x'><jpeg>/9j/</jpeg></imageresource>", "x"));
    assertEquals("image/png", ImageDxlFix.mimeOf(null, "Probe.png"));
    assertEquals("image/gif", ImageDxlFix.mimeOf("", "Probe.gif"));
    assertEquals("image/jpeg", ImageDxlFix.mimeOf("", "Probe.jpg"));
    assertEquals("image/jpeg", ImageDxlFix.mimeOf("", "Probe.jpeg"));
    assertNull(ImageDxlFix.mimeOf("plain", "Probe.bmp"));
  }

  @Test
  void prepareIncomingCoversTheRemainingBranches() {
    assertNull(ImageDxlFix.prepareIncomingDxl(null));
    assertEquals("plain", ImageDxlFix.prepareIncomingDxl("plain"));
    String noName = "<imageresource><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(noName).contains("image/png"));
    String gif = "<imageresource name=\"Probe.gif\"><gif>R0lGOD</gif></imageresource>";
    String gifFixed = ImageDxlFix.prepareIncomingDxl(gif);
    assertTrue(gifFixed.contains("imagename=\"Probe.gif\""));
    assertTrue(gifFixed.contains("image/gif"));
    String unnamedMime =
        "<imageresource name='Probe.jpg'><item name='$Other'><text>x</text></item></imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(unnamedMime).contains("image/jpeg"));
    assertTrue(
        ImageDxlFix.prepareIncomingDxl("<imageresource name='Probe.bmp'>no close")
            .contains("imagename='Probe.bmp'"));
    String quoted = "<imageresource name=\"ProbePng.png\"><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(ImageDxlFix.restoreExportedDxl(quoted, "ProbePng.png").contains("imagename=\""));
    assertEquals(quoted, ImageDxlFix.restoreExportedDxl(quoted, ""));
    assertEquals("plain", ImageDxlFix.restoreExportedDxl("plain", "ProbePng.png"));
    assertNull(ImageDxlFix.applyAfterImport(null, null, "ProbePng.png", gif));
    assertNull(ImageDxlFix.applyAfterImport(null, null, "", gif));
    assertNull(ImageDxlFix.applyAfterImport(null, null, null, gif));
    assertNull(ImageDxlFix.restoreExportedDxl(null, "ProbePng.png"));
    assertEquals("  ", ImageDxlFix.restoreExportedDxl("  ", "ProbePng.png"));
    assertEquals(quoted, ImageDxlFix.restoreExportedDxl(quoted, null));
    assertEquals("<imageresource", ImageDxlFix.prepareIncomingDxl("<imageresource"));
    String blankImageName =
        "<imageresource name='Probe.png' imagename=' '><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(blankImageName).contains("$MimeType"));
    String fromName = "<imageresource name='Probe.gif'>no payload</imageresource>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(fromName).contains("image/gif"));
    String noClose = "<imageresource name='Probe.png'><png>iVBORw0KGgo=</png>";
    assertTrue(ImageDxlFix.prepareIncomingDxl(noClose).contains("imagename='Probe.png'"));
    assertFalse(ImageDxlFix.prepareIncomingDxl(noClose).contains("$MimeType"));
    String exported = "<imageresource name='ProbePng.png'><png>iVBORw0KGgo=</png></imageresource>";
    assertTrue(
        DesignElementLookup.repairExportedDxl(null, "image", "ProbePng.png", exported)
            .contains("imagename='ProbePng.png'"));
    assertEquals(
        "<view/>", DesignElementLookup.repairExportedDxl(null, "view", "ProbeView", "<view/>"));
  }
}
