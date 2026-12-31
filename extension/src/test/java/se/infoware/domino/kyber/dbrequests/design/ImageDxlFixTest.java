package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
