package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PictureDxlFixTest {

  @Test
  void stripsHidewhenFromPicture() {
    String in =
        "<form><pardef id='1'/><par def='1'>"
            + "<picture width='1px' height='1px'><gif>AA==</gif>"
            + "<code event='hidewhen'><formula>1=1</formula></code></picture>"
            + "</par></form>";
    String out = PictureDxlFix.prepareIncomingDxl(in);
    assertFalse(out.contains("hidewhen"));
    assertTrue(out.contains("<gif>AA==</gif>"));
    assertTrue(out.contains("<picture"));
  }

  @Test
  void keepsWebOnClickOnPicture() {
    String in =
        "<picture width='1px' height='1px'><gif>AA==</gif>"
            + "<code event='onClick' for='web'><javascript>alert(1)</javascript></code>"
            + "</picture>";
    assertEquals(in, PictureDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void stripsHidewhenFromButton() {
    String in =
        "<button><code event='click'><formula>1</formula></code>"
            + "<code event='hidewhen'><formula>0</formula></code></button>";
    String out = PictureDxlFix.prepareIncomingDxl(in);
    assertFalse(out.contains("hidewhen"));
    assertTrue(out.contains("event='click'"));
  }

  @Test
  void leavesPardefHidewhenAlone() {
    String in =
        "<pardef id='7'><code event='hidewhen'><formula>1=1</formula></code></pardef>"
            + "<par def='7'><picture width='1px' height='1px'><gif>AA==</gif></picture></par>";
    assertEquals(in, PictureDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void idempotent() {
    String in =
        "<picture><gif>AA==</gif><code event='hidewhen'><formula>1</formula></code></picture>";
    String once = PictureDxlFix.prepareIncomingDxl(in);
    assertEquals(once, PictureDxlFix.prepareIncomingDxl(once));
  }
}
