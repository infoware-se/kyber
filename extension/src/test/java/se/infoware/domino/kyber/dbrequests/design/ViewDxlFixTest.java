package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ViewDxlFixTest {

  private static final String WITH_READERS =
      """
      <view name='X'>
      <item name='$Readers' sign='true' readers='true'><text>[SearchSiteAdmin]</text></item>
      <code event='selection'><formula>SELECT @All</formula></code>
      </view>
      """;

  @Test
  void stripsReadersWhenAclUnknown() {
    String fixed = ViewDxlFix.prepareIncomingDxl(WITH_READERS);
    assertFalse(fixed.contains("$Readers"));
    assertTrue(fixed.contains("SELECT @All"));
    assertEquals(fixed, ViewDxlFix.prepareIncomingDxl(fixed));
  }

  @Test
  void stripsReadersWhenRoleMissingFromAcl() {
    String fixed = ViewDxlFix.prepareIncomingDxl(WITH_READERS, Set.of("OtherRole"));
    assertFalse(fixed.contains("$Readers"));
    assertTrue(fixed.contains("SELECT @All"));
  }

  @Test
  void keepsReadersWhenRoleExistsOnAcl() {
    String fixed = ViewDxlFix.prepareIncomingDxl(WITH_READERS, Set.of("SearchSiteAdmin"));
    assertTrue(fixed.contains("$Readers"));
    assertTrue(fixed.contains("[SearchSiteAdmin]"));
    assertTrue(fixed.contains("SELECT @All"));
  }

  @Test
  void keepsReadersWhenRoleListedWithBrackets() {
    String fixed = ViewDxlFix.prepareIncomingDxl(WITH_READERS, Set.of("[SearchSiteAdmin]"));
    assertTrue(fixed.contains("$Readers"));
    assertTrue(fixed.contains("bgcolor='white'"));
  }

  @Test
  void fillsReadableDefaultsWhenColorsAreOmitted() {
    String dxl =
        """
        <view name='ProbePlainView'>
        <code event='selection'><formula>SELECT @All</formula></code>
        </view>
        """;
    String fixed = ViewDxlFix.prepareIncomingDxl(dxl);
    assertTrue(fixed.contains("bgcolor='white'"));
    assertTrue(fixed.contains("headerlinecount='1'"));
    assertFalse(fixed.contains("bgcolor='black'"));
    assertEquals(fixed, ViewDxlFix.prepareIncomingDxl(fixed));
  }

  @Test
  void keepsAnExplicitViewBackground() {
    String dxl = "<view name='X' bgcolor='yellow' headerlinecount='2'></view>";
    String fixed = ViewDxlFix.withReadableDefaults(dxl);
    assertTrue(fixed.contains("bgcolor='yellow'"));
    assertTrue(fixed.contains("headerlinecount='2'"));
  }

  @Test
  void fillsReadableDefaultsOnFoldersWhenColorsAreOmitted() {
    String dxl =
        """
        <folder name='KyberAllFolder'>
        <code event='selection'><formula>SELECT @All</formula></code>
        </folder>
        """;
    String fixed = ViewDxlFix.prepareIncomingDxl(dxl);
    assertTrue(fixed.contains("<folder"));
    assertTrue(fixed.contains("bgcolor='white'"));
    assertTrue(fixed.contains("totalscolor='#0066b0'"));
    assertFalse(fixed.contains("bgcolor='black'"));
    assertEquals(fixed, ViewDxlFix.prepareIncomingDxl(fixed));
  }

  @Test
  void stripsWhenAnyBracketedRoleMissing() {
    String dxl =
        """
        <view name='X'>
        <item name='$Readers'><textlist>
        <text>[KeepMe]</text><text>[Missing]</text>
        </textlist></item>
        </view>
        """;
    String fixed = ViewDxlFix.prepareIncomingDxl(dxl, Set.of("KeepMe"));
    assertFalse(fixed.contains("$Readers"));
  }

  @Test
  void keepsPersonReadersWithoutBracketedRoles() {
    String dxl =
        """
        <view name='X'>
        <item name='$Readers'><text>CN=Alice/O=Org</text></item>
        </view>
        """;
    String fixed = ViewDxlFix.prepareIncomingDxl(dxl, Set.of());
    assertTrue(fixed.contains("$Readers"));
    assertTrue(fixed.contains("CN=Alice/O=Org"));
  }

  @Test
  void readableDefaultsLeaveNonViewsUnchanged() {
    assertNull(ViewDxlFix.withReadableDefaults(null));
    assertEquals("plain", ViewDxlFix.withReadableDefaults("plain"));
    assertEquals("  ", ViewDxlFix.prepareIncomingDxl("  "));
  }
}
