package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HideSiblingsTest {

  @Test
  void hintDxlUsesImageRootAndOptionalHide() {
    assertEquals("<form name='$fmMiniSwitcher'/>", HideSiblings.hintDxl("form", "$fmMiniSwitcher", null));
    assertEquals(
        "<imageresource name='PlusMinus.gif' hide='web'/>",
        HideSiblings.hintDxl("image", "PlusMinus.gif", "Web"));
    assertEquals("web mobile", HideClient.hideKey(HideSiblings.hintDxl("page", "$pgBridge", "web mobile")));
    assertTrue(HideSiblings.supports("form"));
    assertTrue(HideSiblings.supports("frameset"));
  }
}
