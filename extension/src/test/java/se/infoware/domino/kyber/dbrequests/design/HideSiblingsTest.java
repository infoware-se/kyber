package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HideSiblingsTest {

  @Test
  void hintDxlUsesImageRootAndOptionalHide() {
    assertEquals(
        "<form name='$fmMiniSwitcher'/>", HideSiblings.hintDxl("form", "$fmMiniSwitcher", null));
    assertEquals(
        "<imageresource name='PlusMinus.gif' hide='web'/>",
        HideSiblings.hintDxl("image", "PlusMinus.gif", "Web"));
    assertEquals(
        "web mobile", HideClient.hideKey(HideSiblings.hintDxl("page", "$pgBridge", "web mobile")));
    assertTrue(HideSiblings.supports("form"));
    assertTrue(HideSiblings.supports("frameset"));
  }

  @Test
  void selectorAndAmbiguousHideGroup() {
    assertFalse(HideSiblings.hasSelector(null));
    assertFalse(HideSiblings.hasSelector("<form name='$fmMiniSwitcher'/>"));
    assertTrue(HideSiblings.hasSelector("<form name='$fmMiniSwitcher' hide='notes mobile'/>"));
    assertTrue(
        HideSiblings.hasSelector(
            "<form name='$fmMiniSwitcher'><noteinfo"
                + " unid='8BBDF8AADB55E94F85256EFD007B98C4'/></form>"));
    assertFalse(HideSiblings.ambiguousHideGroup(1, 1));
    assertFalse(HideSiblings.ambiguousHideGroup(4, 1));
    assertFalse(HideSiblings.ambiguousHideGroup(7, 1));
    assertTrue(HideSiblings.ambiguousHideGroup(2, 2));
  }

  @Test
  void duplicateTitleNeedsSelectorUnlessUnidOrUniqueHide() {
    assertFalse(HideSiblings.duplicateTitleNeedsSelector(1, false, false, 0));
    assertTrue(HideSiblings.duplicateTitleNeedsSelector(2, false, false, 0));
    assertFalse(HideSiblings.duplicateTitleNeedsSelector(2, true, false, 0));
    assertFalse(HideSiblings.duplicateTitleNeedsSelector(2, false, true, 1));
    assertTrue(HideSiblings.duplicateTitleNeedsSelector(2, false, true, 2));
    assertTrue(HideSiblings.duplicateTitleNeedsSelector(3, false, true, 0));
  }
}
