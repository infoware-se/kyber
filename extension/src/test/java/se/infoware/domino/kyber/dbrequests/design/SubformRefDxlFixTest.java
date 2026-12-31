package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SubformRefDxlFixTest {

  @Test
  void liftsSubformrefOutOfAParagraph() {
    String dxl =
        "<form name='X'><body><richtext><par def='1'><subformref"
            + " name='ProbeSubform'/></par></richtext></body></form>";
    String fixed = SubformRefDxlFix.prepareIncomingDxl(dxl);
    assertTrue(fixed.contains("<subformref name='ProbeSubform'/>"));
    assertFalse(fixed.contains("<par def='1'><subformref"));
    assertEquals(fixed, SubformRefDxlFix.prepareIncomingDxl(fixed));
  }

  @Test
  void keepsSiblingSubformref() {
    String dxl =
        "<form name='X'><body><richtext><par def='1'>Subject</par><subformref"
            + " name='ProbeSubform'/></richtext></body></form>";
    assertEquals(dxl, SubformRefDxlFix.prepareIncomingDxl(dxl));
  }

  @Test
  void keepsTextBesideALiftedSubformref() {
    String dxl = "<form name='X'><par def='1'>Keep<subformref name='ProbeSubform'/></par></form>";
    String fixed = SubformRefDxlFix.prepareIncomingDxl(dxl);
    assertTrue(fixed.contains("<par def='1'>Keep</par>"));
    assertTrue(fixed.contains("<subformref name='ProbeSubform'/>"));
  }
}
