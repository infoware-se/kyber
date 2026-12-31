package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DatabaseScriptDxlFixTest {

  private static final String WITH_PUBLIC =
      "<databasescript xmlns='http://www.lotus.com/dxl'>"
          + "<code event='options'><lotusscript>\n"
          + "Option Public\n"
          + "Option Declare\n"
          + "</lotusscript></code>"
          + "<code event='initialize'><lotusscript>Sub Initialize\n"
          + "End Sub</lotusscript></code>"
          + "</databasescript>";

  @Test
  void stripsOptionPublicAndKeepsOptionDeclare() {
    assertTrue(DatabaseScriptDxlFix.hasOptionPublic(WITH_PUBLIC));
    String prepared = DatabaseScriptDxlFix.prepareIncomingDxl(WITH_PUBLIC);
    assertFalse(DatabaseScriptDxlFix.hasOptionPublic(prepared));
    assertFalse(prepared.toLowerCase().contains("option public"));
    assertTrue(prepared.contains("Option Declare"));
    assertEquals(prepared, DatabaseScriptDxlFix.prepareIncomingDxl(prepared));
  }

  @Test
  void keepsCommentedAndRemOptionPublic() {
    String commented =
        "<databasescript><code event='options'><lotusscript>\n"
            + "' Option Public\n"
            + "REM Option Public\n"
            + "%REM\n"
            + "Option Public\n"
            + "%END REM\n"
            + "Option Declare\n"
            + "</lotusscript></code></databasescript>";
    assertFalse(DatabaseScriptDxlFix.hasOptionPublic(commented));
    assertEquals(commented, DatabaseScriptDxlFix.prepareIncomingDxl(commented));
  }

  @Test
  void prepareIncomingDropsDatabaseScriptOptionPublic() {
    String prepared = DxlImportFixes.prepareIncoming(null, "databasescript", WITH_PUBLIC);
    assertFalse(DatabaseScriptDxlFix.hasOptionPublic(prepared));
    assertTrue(prepared.contains("Option Declare"));
  }

  @Test
  void scriptLibraryKeepsOptionPublic() {
    String library =
        "<scriptlibrary name='ProbeLib'><code event='options'><lotusscript>\n"
            + "Option Public\n"
            + "Option Declare\n"
            + "</lotusscript></code></scriptlibrary>";
    String prepared = DxlImportFixes.prepareIncoming(null, "scriptlibrary", library);
    assertTrue(prepared.contains("Option Public"));
  }

  @Test
  void blankAndMissingLotusScriptStayUnchanged() {
    assertEquals(null, DatabaseScriptDxlFix.prepareIncomingDxl(null));
    assertEquals("  ", DatabaseScriptDxlFix.prepareIncomingDxl("  "));
    assertFalse(DatabaseScriptDxlFix.hasOptionPublic(null));
    assertFalse(DatabaseScriptDxlFix.hasOptionPublic("<databasescript/>"));
  }
}
