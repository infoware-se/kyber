package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScriptLibraryDxlFixTest {

  @Test
  void movesClassEventIntoDeclarations() {
    String in =
        "<scriptlibrary name='ProbeLib'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='Collect'><lotusscript>Class ProbeClass\n"
            + "  Public Sub Collect\n  End Sub\nEnd Class\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Function Helper As Integer\n"
            + "  Helper = 1\nEnd Function</lotusscript></code>"
            + "</scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(out.contains("event='declarations'"));
    assertTrue(declarations(out).contains("Class ProbeClass"));
    assertTrue(declarations(out).contains("Dim Flag As Integer"));
    assertFalse(out.contains("event='Collect'"));
    assertTrue(out.contains("event='Helper'"));
    assertTrue(out.contains("event='initialize'"));
  }

  @Test
  void keepsClassAlreadyInDeclarations() {
    String in =
        "<scriptlibrary name='ProbeLib'>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n"
            + "Class ProbeClass\nEnd Class\n</lotusscript></code>"
            + "</scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void movesLeadingRemWithTheClass() {
    String in =
        "<scriptlibrary name='Lib'><code event='declarations'><lotusscript>Dim Flag As Integer\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>%REM\n"
            + " Class ProbeClass\n"
            + " Description: probe\n"
            + "%END REM\n"
            + "Class ProbeClass\n"
            + "End Class\n"
            + "</lotusscript></code></scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    String decl = declarations(out);
    assertTrue(decl.contains("%REM"));
    assertTrue(decl.contains("Class ProbeClass"));
    assertTrue(decl.contains("%END REM"));
    assertFalse(out.contains("event='Collect'"));
  }

  @Test
  void createsDeclarationsWhenMissing() {
    String in =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeClass\n"
            + "End Class\n"
            + "</lotusscript></code></scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(out.contains("event='declarations'"));
    assertTrue(declarations(out).contains("Class ProbeClass"));
    assertFalse(out.contains("event='Collect'"));
    assertTrue(out.indexOf("event='options'") < out.indexOf("event='declarations'"));
  }

  @Test
  void ignoresClassTextInsideRemComment() {
    String in =
        "<scriptlibrary name='Lib'>"
            + "<code event='Helper'><lotusscript>%REM\nClass NotAClass\n%END REM\n"
            + "Function Helper As Integer\nHelper = 1\nEnd Function\n</lotusscript></code>"
            + "</scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void leavesJavascriptLibraryAlone() {
    String in =
        "<scriptlibrary name='JsLib'><code event='library'><javascript>function x()"
            + " {}</javascript></code></scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void storesSubsBeforeFunctionsWhenFunctionsCameFirst() {
    String in =
        "<scriptlibrary name='ProbeSubs'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='weekly_data'><lotusscript>Function weekly_data As String\n"
            + "  weekly_data = \"w\"\nEnd Function\n</lotusscript></code>"
            + "<code event='snapshot_data'><lotusscript>Function snapshot_data As String\n"
            + "  snapshot_data = \"s\"\nEnd Function\n</lotusscript></code>"
            + "<code event='daily_data'><lotusscript>Function daily_data As String\n"
            + "  daily_data = \"d\"\nEnd Function\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub</lotusscript></code>"
            + "</scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals(
        "options,declarations,initialize,Helper,weekly_data,snapshot_data,daily_data", events(out));
  }

  @Test
  void keepsDesignerSubsThenFunctionsOrder() {
    String in =
        "<scriptlibrary name='ProbeSubs'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "<code event='weekly_data'><lotusscript>Function weekly_data As String\n"
            + "End Function</lotusscript></code>"
            + "</scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void movesAgentClassEventIntoDeclarations() {
    String in =
        "<agent name='ProbeAgentClass'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='Collect'><lotusscript>Class ProbeAgentClassType\n"
            + "  Public Sub Collect\n  End Sub\nEnd Class\n</lotusscript></code>"
            + "</agent>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeAgentClassType"));
    assertFalse(out.contains("event='Collect'"));
    assertTrue(out.contains("event='initialize'"));
  }

  @Test
  void storesAgentSubsBeforeFunctionsWhenFunctionsCameFirst() {
    String in =
        "<agent name='ProbeAgentSubs'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='weekly_data'><lotusscript>Function weekly_data As String\n"
            + "  weekly_data = \"w\"\nEnd Function\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub</lotusscript></code>"
            + "</agent>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals("options,declarations,initialize,Helper,weekly_data", events(out));
  }

  @Test
  void storesFormSubsBeforeFunctionsAndKeepsQueryopen() {
    String in =
        "<form name='ProbeFormLs'><code event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='declarations'><lotusscript>Dim Flag As Integer\n"
            + "</lotusscript></code><code event='queryopen'><lotusscript>Sub Queryopen(Source As"
            + " Notesuidocument, Mode As Integer, Isnewdoc As Variant, Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Function weekly_data As"
            + " String\n"
            + "  weekly_data = \"w\"\n"
            + "End Function\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Sub Helper\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeFormClass\n"
            + "  Public Sub Collect\n"
            + "  End Sub\n"
            + "End Class\n"
            + "</lotusscript></code></form>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeFormClass"));
    assertFalse(out.contains("event='Collect'"));
    assertEquals("options,declarations,queryopen,Helper,weekly_data", events(out));
  }

  @Test
  void storesViewSubsBeforeFunctionsAndKeepsQueryopendocument() {
    String in =
        "<view name='ProbeViewLs'><code event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='declarations'><lotusscript>Dim Flag As Integer\n"
            + "</lotusscript></code><code event='queryopendocument'><lotusscript>Sub"
            + " Queryopendocument(Source As Notesuiview, Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Function weekly_data As"
            + " String\n"
            + "  weekly_data = \"w\"\n"
            + "End Function\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Sub Helper\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeViewClass\n"
            + "  Public Sub Collect\n"
            + "  End Sub\n"
            + "End Class\n"
            + "</lotusscript></code></view>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeViewClass"));
    assertFalse(out.contains("event='Collect'"));
    assertEquals("options,declarations,queryopendocument,Helper,weekly_data", events(out));
  }

  @Test
  void storesFolderSubsBeforeFunctionsAndMovesClass() {
    String in =
        "<folder name='ProbeFolderLs'>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='weekly_data'><lotusscript>Function weekly_data As String\n"
            + "  weekly_data = \"w\"\nEnd Function\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "<code event='Collect'><lotusscript>Class ProbeFolderClass\n"
            + "  Public Sub Collect\n  End Sub\nEnd Class\n</lotusscript></code>"
            + "</folder>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeFolderClass"));
    assertFalse(out.contains("event='Collect'"));
    assertEquals("options,declarations,initialize,Helper,weekly_data", events(out));
  }

  @Test
  void movesDatabaseScriptClassAndReordersSubs() {
    String in =
        "<databasescript>"
            + "<code event='options'><lotusscript>Option Public\n</lotusscript></code>"
            + "<code event='declarations'><lotusscript>Dim Flag As Integer\n</lotusscript></code>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='weekly_data'><lotusscript>Function weekly_data As String\n"
            + "  weekly_data = \"w\"\nEnd Function\n</lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "<code event='Collect'><lotusscript>Class ProbeDbClass\n"
            + "  Public Sub Collect\n  End Sub\nEnd Class\n</lotusscript></code>"
            + "</databasescript>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeDbClass"));
    assertFalse(out.contains("event='Collect'"));
    assertEquals("options,declarations,initialize,Helper,weekly_data", events(out));
  }

  @Test
  void createsAgentDeclarationsWhenMissing() {
    String in =
        "<agent name='ProbeAgentClass'><code event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeAgentClassType\n"
            + "End Class\n"
            + "</lotusscript></code></agent>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(out.contains("event='declarations'"));
    assertTrue(declarations(out).contains("Class ProbeAgentClassType"));
    assertFalse(out.contains("event='Collect'"));
    assertTrue(out.indexOf("event='options'") < out.indexOf("event='declarations'"));
  }

  @Test
  void keepsActionClickOnTheActionWhenGlobalsReorder() {
    String in =
        "<form name='ProbeFormActions'><code event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Function Helper As String\n"
            + "  Helper = \"ok\"\n"
            + "End Function\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Sub weekly_data\n"
            + "End Sub\n"
            + "</lotusscript></code><actionbar><action title='ProbeClick'><code"
            + " event='click'><lotusscript>Sub Click(Source As Button)\n"
            + "End Sub\n"
            + "</lotusscript></code></action></actionbar></form>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals("options,weekly_data,Helper,click", events(out));
    assertTrue(out.contains("<action title='ProbeClick'><code event='click'>"));
    assertFalse(out.contains("<action title='ProbeClick'><code event='Helper'>"));
    assertTrue(out.indexOf("event='Helper'") < out.indexOf("<actionbar>"));
  }

  @Test
  void storesSharedFieldSubsBeforeFunctionsAndMovesClass() {
    String in =
        "<sharedfield name='ProbeFieldLs'><field type='text' name='ProbeFieldLs'><code"
            + " event='options'><lotusscript>Option Public\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Function Helper As String\n"
            + "  Helper = \"ok\"\n"
            + "End Function\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Sub weekly_data\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeFieldClass\n"
            + "  Public Sub Collect\n"
            + "  End Sub\n"
            + "End Class\n"
            + "</lotusscript></code><code event='onchange'><lotusscript>Sub Onchange(Source As"
            + " Field)\n"
            + "End Sub\n"
            + "</lotusscript></code></field></sharedfield>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(declarations(out).contains("Class ProbeFieldClass"));
    assertFalse(out.contains("event='Collect'"));
    assertEquals("options,declarations,weekly_data,Helper,onchange", events(out));
  }

  @Test
  void storesSharedActionSubsBeforeFunctionsInsideTheAction() {
    String in =
        "<sharedactions name='$ACTIONS'><action title='Reply To All'><code"
            + " event='options'><lotusscript>Option Declare\n"
            + "</lotusscript></code><code event='NameCreateCopyList'><lotusscript>Function"
            + " NameCreateCopyList As String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='click'><lotusscript>Sub Click(Source As Button)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeSaClass\n"
            + "  Public Sub Collect\n"
            + "  End Sub\n"
            + "End Class\n"
            + "</lotusscript></code></action><action title='Other'><code"
            + " event='declarations'><lotusscript>Dim OtherFlag As Integer\n"
            + "</lotusscript></code><code event='click'><lotusscript>Sub Click(Source As Button)\n"
            + "End Sub\n"
            + "</lotusscript></code></action></sharedactions>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(out.contains("Class ProbeSaClass"));
    assertFalse(out.contains("event='Collect'"));
    int firstAction = out.indexOf("<action title='Reply To All'>");
    int secondAction = out.indexOf("<action title='Other'>");
    String first = out.substring(firstAction, secondAction);
    assertTrue(first.contains("event='declarations'"));
    assertTrue(first.contains("Class ProbeSaClass"));
    assertTrue(first.indexOf("event='click'") < first.indexOf("event='NameCreateCopyList'"));
    String second = out.substring(secondAction);
    assertFalse(second.contains("Class ProbeSaClass"));
  }

  @Test
  void storesAboutUsingAndNavigatorLayout() {
    String about =
        "<helpaboutdocument><body><richtext><par def='1'>About</par></richtext></body><code"
            + " event='Helper'><lotusscript>Function Helper As String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Sub weekly_data\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeAboutClass\n"
            + "End Class\n"
            + "</lotusscript></code></helpaboutdocument>";
    String preparedAbout = ScriptLibraryDxlFix.prepareIncomingDxl(about);
    assertTrue(declarations(preparedAbout).contains("Class ProbeAboutClass"));
    assertFalse(preparedAbout.contains("event='Collect'"));
    assertEquals("declarations,weekly_data,Helper", events(preparedAbout));
    assertTrue(preparedAbout.indexOf("</body>") < preparedAbout.indexOf("event='declarations'"));

    String using =
        "<helpusingdocument><body><richtext><par def='1'>Using</par></richtext></body><code"
            + " event='Collect'><lotusscript>Class ProbeUsingClass\n"
            + "End Class\n"
            + "</lotusscript></code></helpusingdocument>";
    String preparedUsing = ScriptLibraryDxlFix.prepareIncomingDxl(using);
    assertTrue(declarations(preparedUsing).contains("Class ProbeUsingClass"));
    assertFalse(preparedUsing.contains("event='Collect'"));

    String navigator =
        "<note class='view' name='ProbeNavigator'><code event='Helper'><lotusscript>Function Helper"
            + " As String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Sub weekly_data\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeNavClass\n"
            + "End Class\n"
            + "</lotusscript></code></note>";
    String preparedNav = ScriptLibraryDxlFix.prepareIncomingDxl(navigator);
    assertTrue(declarations(preparedNav).contains("Class ProbeNavClass"));
    assertFalse(preparedNav.contains("event='Collect'"));
    assertEquals("declarations,weekly_data,Helper", events(preparedNav));
  }

  @Test
  void splitsOptionsMethodsIntoOwnEvents() {
    String in =
        "<scriptlibrary name='ProbeLib'>"
            + "<code event='options'><lotusscript>Option Public\n"
            + "Option Declare\n"
            + "\n"
            + "Function ProbeHello() As String\n"
            + "  ProbeHello = \"hello\"\n"
            + "End Function\n"
            + "</lotusscript></code></scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals("options,ProbeHello", events(out));
    assertFalse(options(out).contains("Function ProbeHello"));
    assertTrue(out.contains("event='ProbeHello'"));
    assertTrue(out.contains("ProbeHello = \"hello\""));
  }

  @Test
  void splitsAgentInitializeOutOfOptions() {
    String in =
        "<agent name='ApplyProposal'>"
            + "<code event='options'><lotusscript>Option Public\n"
            + "Option Declare\n"
            + "Use \"BraccaLib\"\n"
            + "\n"
            + "Sub Initialize\n"
            + "  Dim session As New NotesSession\n"
            + "End Sub\n"
            + "</lotusscript></code></agent>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals("options,initialize", events(out));
    assertTrue(options(out).contains("Use \"BraccaLib\""));
    assertFalse(options(out).contains("Sub Initialize"));
    assertTrue(out.contains("event='initialize'"));
    assertTrue(out.contains("Dim session As New NotesSession"));
  }

  @Test
  void movesOptionsConstAndDimIntoDeclarations() {
    String in =
        "<scriptlibrary name='ProbeDecl'>"
            + "<code event='options'><lotusscript>Option Public\n"
            + "Option Declare\n"
            + "Const PROBE_CONST = \"c\"\n"
            + "Dim ProbeFlag As Integer\n"
            + "</lotusscript></code></scriptlibrary>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertTrue(out.contains("event='declarations'"));
    assertTrue(declarations(out).contains("Const PROBE_CONST"));
    assertTrue(declarations(out).contains("Dim ProbeFlag As Integer"));
    assertFalse(options(out).contains("Const PROBE_CONST"));
    assertFalse(options(out).contains("Dim ProbeFlag"));
    assertTrue(options(out).contains("Option Declare"));
  }

  @Test
  void keepsDesignerOptionsLayout() {
    String in =
        "<scriptlibrary name='Default-LotusScript'>"
            + "<code event='options'><lotusscript>Option Public\n"
            + "Option Declare\n"
            + "</lotusscript></code>"
            + "<code event='myFunction'><lotusscript>Function myFunction As String\n"
            + "  myFunction = \"HelloWorld\"\n"
            + "End Function\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void ignoresMethodTextInsideRemInOptions() {
    String in =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>%REM\n"
            + "Function NotAMethod\n"
            + "%END REM\n"
            + "Option Public\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  @Test
  void mapsFormQueryopenFromOptions() {
    String in =
        "<form name='ProbeFormLs'><code event='options'><lotusscript>Option Public\n"
            + "Sub Queryopen(Source As Notesuidocument, Mode As Integer, Isnewdoc As Variant,"
            + " Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><body><richtext><par"
            + " def='1'>probe</par></richtext></body></form>";
    String out = ScriptLibraryDxlFix.prepareIncomingDxl(in);
    assertEquals("options,queryopen", events(out));
    assertFalse(options(out).contains("Sub Queryopen"));
  }

  @Test
  void optionsSplitCoversPropertiesContinuationsAndExistingEvents() {
    assertEquals("plain", ScriptLibraryDxlFix.prepareIncomingDxl("plain"));
    String props =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Property Get ProbeProp As String\n"
            + "  ProbeProp = \"x\"\n"
            + "End Property\n"
            + "</lotusscript></code></scriptlibrary>";
    String split = ScriptLibraryDxlFix.prepareIncomingDxl(props);
    assertTrue(split.contains("event='ProbeProp'") || split.contains("event='probeprop'"));
    String continued =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Dim ProbeFlag As _\n"
            + "Integer\n"
            + "</lotusscript></code></scriptlibrary>";
    String moved = ScriptLibraryDxlFix.prepareIncomingDxl(continued);
    assertTrue(declarations(moved).contains("Dim ProbeFlag"));
    String existing =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Function ProbeHello()\n"
            + "End Function\n"
            + "</lotusscript></code><code event='ProbeHello'><lotusscript>Function ProbeHello()\n"
            + "End Function\n"
            + "</lotusscript></code></scriptlibrary>";
    String kept = ScriptLibraryDxlFix.prepareIncomingDxl(existing);
    assertTrue(kept.contains("Function ProbeHello()"));
    String unclosed =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Class ProbeClass\n"
            + "</lotusscript></code></scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(unclosed).contains("Class ProbeClass"));
    String formulaOnly =
        "<form name='F'><code event='options'><formula>SELECT @All</formula></code></form>";
    assertEquals(formulaOnly, ScriptLibraryDxlFix.prepareIncomingDxl(formulaOnly));
    String blankEvent =
        "<scriptlibrary name='Lib'><code event=''><lotusscript>Option Public\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(blankEvent, ScriptLibraryDxlFix.prepareIncomingDxl(blankEvent));
    String unclosedCode =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public";
    assertEquals(unclosedCode, ScriptLibraryDxlFix.prepareIncomingDxl(unclosedCode));
    String emptyOptions =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript></lotusscript></code>"
            + "<code event='Helper'><lotusscript>Sub Helper\nEnd Sub\n</lotusscript></code>"
            + "</scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(emptyOptions).contains("event='Helper'"));
    String typeBlock =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Type ProbeType\n"
            + "  Flag As Integer\n"
            + "End Type\n"
            + "</lotusscript></code></scriptlibrary>";
    assertTrue(
        declarations(ScriptLibraryDxlFix.prepareIncomingDxl(typeBlock)).contains("Type ProbeType"));
    String unclosedFn =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Function ProbeOpen()\n"
            + "</lotusscript></code></scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(unclosedFn).contains("Function ProbeOpen()"));
    String remEnd =
        "<scriptlibrary name='Lib'><code event='options'><lotusscript>Option Public\n"
            + "Function ProbeHello()\n"
            + "%REM\n"
            + "End Function\n"
            + "%END REM\n"
            + "  ProbeHello = 1\n"
            + "End Function\n"
            + "</lotusscript></code></scriptlibrary>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(remEnd).contains("event='ProbeHello'"));
    String mixed =
        "<form name='F'><code event='options'><lotusscript>Option Public\n"
            + "Sub Queryopen(Source As Notesuidocument, Mode As Integer, Isnewdoc As Variant,"
            + " Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='windowtitle'><formula>@DbTitle</formula></code>"
            + "</form>";
    assertTrue(ScriptLibraryDxlFix.prepareIncomingDxl(mixed).contains("event='windowtitle'"));
  }

  @Test
  void keepsInterleavedSubFunctionOrder() {
    String in =
        "<scriptlibrary name='IASControls'>"
            + "<code event='initialize'><lotusscript>Sub Initialize\nEnd Sub\n</lotusscript></code>"
            + "<code event='flag_value'><lotusscript>Private Function flag_value As String\n"
            + "End Function\n</lotusscript></code>"
            + "<code event='lockout_load'><lotusscript>Private Sub lockout_load\nEnd Sub\n"
            + "</lotusscript></code>"
            + "<code event='disk_ok'><lotusscript>Private Function disk_ok As String\n"
            + "End Function</lotusscript></code>"
            + "</scriptlibrary>";
    assertEquals(in, ScriptLibraryDxlFix.prepareIncomingDxl(in));
  }

  private static String declarations(String dxl) {
    int start = dxl.indexOf("event='declarations'");
    int end = dxl.indexOf("</code>", start);
    return dxl.substring(start, end);
  }

  private static String options(String dxl) {
    int start = dxl.indexOf("event='options'");
    int end = dxl.indexOf("</code>", start);
    return dxl.substring(start, end);
  }

  private static String events(String dxl) {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("event='([^']+)'").matcher(dxl);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      if (out.length() > 0) {
        out.append(',');
      }
      out.append(m.group(1));
    }
    return out.toString();
  }
}
