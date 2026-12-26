package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

class DesignDiffTest {

  @Test
  void identicalAfterNormalize() {
    String left =
        "<form name='A' noteid='1' unid='U1' comment='Hi'><field name='S' type='text'"
            + " kind='editable'/></form>";
    String right =
        "<form name='A' noteid='2' unid='U2' comment='Hi'><field name='S' type='text'"
            + " kind='editable'/></form>";
    JsonObject out =
        DesignDiff.compare(
            new DesignDiff.Side("form", "A", left, "note"),
            new DesignDiff.Side("form", "A", right, "dxl"));
    assertTrue(out.getBoolean("identical"));
    assertEquals(0, out.getInteger("changeCount"));
  }

  @Test
  void fieldAddAndCommentChange() {
    String left =
        "<form name='A' comment='Old'><field name='S' type='text' kind='editable'/></form>";
    String right =
        "<form name='A' comment='New'><field name='S' type='text' kind='editable'/><field name='T'"
            + " type='text' kind='editable'/></form>";
    JsonObject out =
        DesignDiff.compare(
            new DesignDiff.Side("form", "A", left, "note"),
            new DesignDiff.Side("form", "A", right, "dxl"));
    assertFalse(out.getBoolean("identical"));
    JsonArray changes = out.getJsonArray("changes");
    assertTrue(changes.size() >= 2);
    boolean sawFieldAdd = false;
    boolean sawComment = false;
    for (int i = 0; i < changes.size(); i++) {
      JsonObject c = changes.getJsonObject(i);
      if ("fields".equals(c.getString("path")) && "add".equals(c.getString("op"))) {
        sawFieldAdd = "T".equals(c.getString("name"));
      }
      if ("comment".equals(c.getString("path"))) {
        sawComment = true;
        assertEquals("Old", c.getString("left"));
        assertEquals("New", c.getString("right"));
      }
    }
    assertTrue(sawFieldAdd);
    assertTrue(sawComment);
  }

  @Test
  void lineHunksShowReplace() {
    JsonArray hunks = DesignDiff.lineHunks("a\nb\nc\n", "a\nB\nc\n");
    assertTrue(hunks.size() >= 1);
    JsonArray lines = hunks.getJsonObject(0).getJsonArray("lines");
    boolean sawMinus = false;
    boolean sawPlus = false;
    for (int i = 0; i < lines.size(); i++) {
      String op = lines.getJsonObject(i).getString("op");
      if ("-".equals(op)) {
        sawMinus = true;
      }
      if ("+".equals(op)) {
        sawPlus = true;
      }
    }
    assertTrue(sawMinus && sawPlus);
  }

  @Test
  void normalizeStripsVolatileAttrs() {
    String n =
        DesignDiff.normalizeForDiff(
            "<form name='A' noteid='1' unid='UU'><item"
                + " name='$DesignerBuild'><text>x</text></item></form>");
    assertFalse(n.contains("noteid"));
    assertFalse(n.contains("unid"));
    assertFalse(n.contains("DesignerBuild"));
  }

  @Test
  void normalizeStripsNoteinfoLogentryAndScriptName() {
    String left =
        "<form name='A'><noteinfo><created><datetime>20260101T000000,00+01</datetime></created>"
            + "</noteinfo><body>Hi</body></form>";
    String right =
        "<form name='A'><noteinfo><created><datetime>20261217T120000,00+01</datetime></created>"
            + "</noteinfo><item name='$$ScriptName'><text>A</text></item><body>Hi</body></form>";
    assertEquals(DesignDiff.normalizeForDiff(left), DesignDiff.normalizeForDiff(right));
    String aclLeft =
        "<acl><logentry>2026/01/01 added X</logentry><aclentry name='-Default-'/></acl>";
    String aclRight =
        "<acl><logentry>2026/12/17 added X</logentry><aclentry name='-Default-'/></acl>";
    assertEquals(DesignDiff.normalizeForDiff(aclLeft), DesignDiff.normalizeForDiff(aclRight));
    String aclOrderLeft =
        "<acl maxinternetaccess='reader'><aclentry name='LocalDomainServers' level='manager'/>"
            + "<aclentry name='LocalDomainAdmins' level='manager'/></acl>";
    String aclOrderRight =
        "<acl maxinternetaccess='reader'><aclentry name='LocalDomainAdmins' level='manager'/>"
            + "<aclentry name='LocalDomainServers' level='manager'/></acl>";
    assertEquals(
        DesignDiff.normalizeForDiff(aclOrderLeft), DesignDiff.normalizeForDiff(aclOrderRight));
  }

  @Test
  void normalizeRemapsPardefIdsAndCompositeCounters() {
    String left =
        "<form><compositedata afterparcount='7' prevtype='1'/><pardef id='4'/><par"
            + " def='4'>X</par></form>";
    String right =
        "<form><compositedata afterparcount='6' prevtype='9'/><pardef id='9'/><par"
            + " def='9'>X</par></form>";
    assertEquals(DesignDiff.normalizeForDiff(left), DesignDiff.normalizeForDiff(right));
  }

  @Test
  void normalizeStripsOpaqueBinaryAndDatetimeExpansion() {
    String left =
        "<form><field type='datetime'><datetimeformat date='yearmonthday' show='datetime'/>"
            + "</field><rawitemdata type='14'>AAAA</rawitemdata></form>";
    String right =
        "<form><field type='datetime'><datetimeformat date='yearmonthday' dayformat='twodigitday'"
            + " preference='usersetting' show='datetime'/></field>"
            + "<rawitemdata type='14'>BBBB</rawitemdata></form>";
    assertEquals(DesignDiff.normalizeForDiff(left), DesignDiff.normalizeForDiff(right));
  }

  @Test
  void normalizeStripsRedundantAliasEqNameAndSchemaNoise() {
    String withAlias =
        "<!DOCTYPE form SYSTEM 'x.dtd'><form name='$fm' alias='$fm' version='14.5'"
            + " maintenanceversion='1.0' hide='notes mobile'><item name='A' sign='true'"
            + " summary='false'><text>x</text></item></form>";
    String withoutAlias =
        "<form name='$fm' hide='notes mobile'><item name='A'><text>x</text></item></form>";
    assertEquals(DesignDiff.normalizeForDiff(withAlias), DesignDiff.normalizeForDiff(withoutAlias));
    assertFalse(DesignDiff.normalizeForDiff(withAlias).contains("alias="));
    assertFalse(DesignDiff.normalizeForDiff(withAlias).contains("DOCTYPE"));
  }

  @Test
  void normalizeDropsAliasesRewrittenBySoftIdentity() {
    String dxl = "<form name='Reply With History' alias='Reply'></form>";
    assertFalse(DesignDiff.normalizeForDiff(dxl).contains("alias="));
  }

  @Test
  void normalizeStripsInjectedTableLeftMarginZero() {
    String with =
        "<form><table leftmargin='0' refwidth='1in' widthtype='fixedleft'></table></form>";
    String without = "<form><table refwidth='1in' widthtype='fixedleft'></table></form>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsInjectedViewDefaultChrome() {
    String with =
        "<view name='V' allowcustomizations='false' allownewdocuments='false'"
            + " boldunreadrows='false' evaluateactions='false' hidemarginborder='false'"
            + " marginwidth='0px' bgcolor='white'/>";
    String without = "<view name='V' bgcolor='white'/>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsActionButtonStyleSystemBgcolor() {
    String with = "<form><actionbar><actionbuttonstyle bgcolor='system'/></actionbar></form>";
    String without = "<form><actionbar><actionbuttonstyle/></actionbar></form>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsSharedActionsMaxid() {
    String with = "<sharedactions language='en' maxid='0'/>";
    String without = "<sharedactions language='en'/>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsInjectedHideV3V4Strict() {
    String with = "<sharedactions hide='v3 v4strict' language='en' maxid='2'/>";
    String without = "<sharedactions language='en' maxid='2'/>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeRemapsSectiontitlePardefRefs() {
    // Non-empty pardef (empty id-only shells are collapsed before remap).
    String left =
        "<form><pardef id='34' leftmargin='1in'/><sectiontitle pardef='34'>"
            + "<text>Advanced</text></sectiontitle></form>";
    String right =
        "<form><pardef id='36' leftmargin='1in'/><sectiontitle pardef='36'>"
            + "<text>Advanced</text></sectiontitle></form>";
    assertEquals(DesignDiff.normalizeForDiff(left), DesignDiff.normalizeForDiff(right));
  }

  @Test
  void normalizeMapsPaleCyanButtonText() {
    String with = "<font color='#d0fff7' style='bold'/>";
    String without = "<font color='#e0ffff' style='bold'/>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsEmptyLotusscriptAndPopuptext() {
    String with =
        "<databasescript><code event='declarations'><lotusscript/></code>"
            + "<popup><popuptext/><run>X</run></popup></databasescript>";
    String without = "<databasescript><popup><run>X</run></popup></databasescript>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeMapsComputedForDisplayToWhenComposed() {
    String display = "<field name='ValueD3' kind='computedfordisplay' type='password'/>";
    String composed = "<field name='ValueD3' kind='computedwhencomposed' type='password'/>";
    assertEquals(DesignDiff.normalizeForDiff(display), DesignDiff.normalizeForDiff(composed));
  }

  @Test
  void normalizeStripsAgentVolatileFlagsAndHideV3() {
    String with =
        "<agent name='(Unlock Document)' formulatype='modifydocs' unrestrictedoperations='true'"
            + " hide='v3'><trigger type='actionsmenu'/></agent>";
    String without = "<agent name='(Unlock Document)'><trigger type='actionsmenu'/></agent>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsInjectedV3FromMixedHide() {
    String src =
        "<agent name='(Unlock Document)' hide='web' language='en'>"
            + "<trigger type='actionsmenu'/></agent>";
    String after =
        "<agent name='(Unlock Document)' hide='web v3' language='en'>"
            + "<trigger type='actionsmenu'/></agent>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(after));
  }

  @Test
  void normalizeStripsMobileFromAgentHideOnly() {
    String agentSrc =
        "<agent name='(ViewReportLS)' hide='web mobile'><trigger type='agentlist'/></agent>";
    String agentAfter =
        "<agent name='(ViewReportLS)' hide='web'><trigger type='agentlist'/></agent>";
    assertEquals(DesignDiff.normalizeForDiff(agentSrc), DesignDiff.normalizeForDiff(agentAfter));
    // Forms keep mobile — hide client variants must stay distinct.
    String formMobile = "<form name='Memo' hide='web mobile'><body/></form>";
    String formWeb = "<form name='Memo' hide='web'><body/></form>";
    assertTrue(
        !DesignDiff.normalizeForDiff(formMobile).equals(DesignDiff.normalizeForDiff(formWeb)));
  }

  @Test
  void normalizeStripsClientOnSelectAndOnBlurJavascript() {
    String with =
        "<field name='CurrentFolders'><code event='onSelect'"
            + " for='web'><javascript>w();</javascript></code><code event='onSelect'"
            + " for='client'><javascript>c();</javascript></code></field>";
    String without =
        "<field name='CurrentFolders'><code event='onSelect'"
            + " for='web'><javascript>w();</javascript></code></field>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
    String blurWith =
        "<action title='X'><code event='onBlur' for='client'><javascript>//x</javascript></code>"
            + "<code event='onClick' for='client'><javascript>y()</javascript></code>"
            + "<code event='onClick' for='web'><javascript>w()</javascript></code></action>";
    String blurWithout =
        "<action title='X'><code event='onClick'"
            + " for='web'><javascript>w()</javascript></code></action>";
    assertEquals(DesignDiff.normalizeForDiff(blurWith), DesignDiff.normalizeForDiff(blurWithout));
  }

  @Test
  void normalizeStripsEmptyCompositedataHrefAndHtmlid() {
    String with =
        "<par><run/><compositedata/><run html='true'>x</run>"
            + "<urllink href='' htmlid='MFALink' showborder='false'>y</urllink></par>";
    String without =
        "<par><run/><run html='true'>x</run>" + "<urllink showborder='false'>y</urllink></par>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsEmptyAndTrivialUnidHidewhen() {
    String empty = "<pardef id='1'><code event='hidewhen'><formula></formula></code></pardef>";
    String filled =
        "<pardef id='1'><code event='hidewhen'><formula>UNID=\"\"</formula></code></pardef>";
    String remUnid =
        "<pardef id='1'><code event='hidewhen'><formula>REM {DNT Begin};"
            + " UNID=\"\"</formula></code></pardef>";
    String bare = "<pardef id='1'></pardef>";
    // After hidewhen strip the pardef is empty and collapses away (same as bare).
    assertEquals("", DesignDiff.normalizeForDiff(empty));
    assertEquals("", DesignDiff.normalizeForDiff(filled));
    assertEquals("", DesignDiff.normalizeForDiff(remUnid));
    assertEquals("", DesignDiff.normalizeForDiff(bare));
  }

  @Test
  void normalizeStripsVolatileAttrsWhenNameContainsGt() {
    // name='URL -> X' must not truncate the open tag before replicaid=/version=.
    String a =
        "<form name='Mapping URL -> Directory' version='14.5' replicaid='AAA'"
            + " xmlns='http://www.lotus.com/dxl'><body/></form>";
    String b =
        "<form name='Mapping URL -> Directory' version='14.5' replicaid='BBB'"
            + " xmlns='http://www.lotus.com/dxl'><body/></form>";
    assertEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(b));
    assertTrue(!DesignDiff.normalizeForDiff(a).contains("replicaid="));
  }

  @Test
  void normalizePreservesFormulaReplicaIdNotVolatileAttr() {
    // Volatile attr strip must not eat Lotus formula text ReplicaID="" / similar.
    String withRem =
        "<pardef id='1' keeptogether='true'><code event='hidewhen'>"
            + "<formula>REM {DNT Begin}; ReplicaID=\"\"</formula></code></pardef>";
    String withoutRem =
        "<pardef id='1' keeptogether='true'><code event='hidewhen'>"
            + "<formula>ReplicaID=\"\"</formula></code></pardef>";
    assertEquals(DesignDiff.normalizeForDiff(withRem), DesignDiff.normalizeForDiff(withoutRem));
    assertTrue(DesignDiff.normalizeForDiff(withoutRem).contains("ReplicaID=\"\""));
  }

  @Test
  void normalizeStripsFormulaDntRemWithoutEatingRestOfDocument() {
    // Single-line DXL (post whitespace-collapse): REM {DNT} must not swallow body.
    String with =
        "<page name='P'><code event='htmlbody'><formula>REM {DNT Begin}; \"class='navpage'\""
            + "</formula></code><body><richtext><par>Hi</par></richtext></body></page>";
    String without =
        "<page name='P'><code event='htmlbody'><formula>\"class='navpage'\"</formula></code>"
            + "<body><richtext><par>Hi</par></richtext></body></page>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
    assertTrue(DesignDiff.normalizeForDiff(with).contains("<par>Hi</par>"));
  }

  @Test
  void normalizeCollapsesInjectedEmptyCompositedata() {
    String src = "<form><button/><compositedata/><button/></form>";
    String tgt = "<form><button/><compositedata/><compositedata/><button/></form>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(tgt));
  }

  @Test
  void normalizeDropsNonRoundtrippableWebJavaInJavascript() {
    String with =
        "<form><code event='jsheader' for='web'><javascript>var"
            + " ok=1</javascript></code><button>Check Syntax<code event='onClick'"
            + " for='web'><javascript>import java.util.*;\n"
            + "Session s = getSession();\n"
            + "</javascript></code><code event='options'><lotusscript>Option"
            + " Declare</lotusscript></code></button></form>";
    String without =
        "<form><code event='jsheader' for='web'><javascript>var ok=1</javascript></code>"
            + "<button>Check Syntax<code event='options'><lotusscript>Option Declare</lotusscript>"
            + "</code></button></form>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
    assertTrue(DesignDiff.normalizeForDiff(with).contains("var ok=1"));
  }

  @Test
  void normalizeStripsSwiperScriptObjectItemsAndEmptyPardef() {
    String withO =
        "<form name='A'><item name='$Subject_O'><rawitemdata/></item>"
            + "<body><richtext><pardef id='9'/><par def='9'>Hi</par></richtext></body></form>";
    String bare = "<form name='A'><body><richtext><par>Hi</par></richtext></body></form>";
    assertEquals(DesignDiff.normalizeForDiff(withO), DesignDiff.normalizeForDiff(bare));
    assertFalse(DesignDiff.normalizeForDiff(withO).contains("_O"));
  }

  @Test
  void normalizeCollapsesEmptyPardefBeforeRemap() {
    String src =
        "<form><body><richtext><par>A</par><pardef id='1' leftmargin='1in'/>"
            + "<par def='1'>B</par></richtext></body></form>";
    String tgt =
        "<form><body><richtext><pardef id='1'/><par def='1'>A</par>"
            + "<pardef id='2' leftmargin='1in'/><par def='2'>B</par></richtext></body></form>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(tgt));
  }

  @Test
  void normalizeCollapsesEmptyOpenCloseToSelfClose() {
    String openClose =
        "<form><actionbar><actionbarstyle height='5.1670ex'></actionbarstyle></actionbar></form>";
    String selfClose = "<form><actionbar><actionbarstyle height='5.1670ex'/></actionbar></form>";
    assertEquals(DesignDiff.normalizeForDiff(openClose), DesignDiff.normalizeForDiff(selfClose));
  }

  @Test
  void normalizeFoldsLotusScriptIdentifierCaseOutsideStrings() {
    String a =
        "<scriptlibrary name='DOMUtils'><code event='options'><lotusscript>"
            + "Call z.Appendstyle(theme.Default)\n"
            + "Call z.AppendText(\"NodeName\")\n"
            + "</lotusscript></code></scriptlibrary>";
    String b =
        "<scriptlibrary name='DOMUtils'><code event='options'><lotusscript>"
            + "Call z.AppendStyle(theme.Default)\n"
            + "Call z.AppendText(\"NodeName\")\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(b));
    String c =
        "<scriptlibrary name='DOMUtils'><code event='options'><lotusscript>"
            + "Call z.AppendText(\"nodename\")\n"
            + "</lotusscript></code></scriptlibrary>";
    assertNotEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(c));
  }

  @Test
  void normalizeCollapsesLotusScriptStatementSeparators() {
    String colon =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "Call z.AppendStyle(theme.Default) : Call z.AppendText(\"&lt;\")\n"
            + "</lotusscript></code></scriptlibrary>";
    String lines =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "Call z.AppendStyle(theme.Default)\n Call z.AppendText(\"&lt;\")\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(DesignDiff.normalizeForDiff(colon), DesignDiff.normalizeForDiff(lines));
  }

  @Test
  void normalizePreservesLotusScriptBraceStringsWithEmbeddedQuotes() {
    String a =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "Call z.AppendText({=\"}) : Call z.AppendStyle(theme.Default)\n"
            + "</lotusscript></code></scriptlibrary>";
    String b =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "Call z.AppendText({=\"})\n Call z.AppendStyle(theme.Default)\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(b));
  }

  @Test
  void normalizeStripsFontFamilyIdAndPitch() {
    String a =
        "<form><actionbarstyle height='5ex'><font familyid='0' name='Arial' truetype='false'/>"
            + "</actionbarstyle></form>";
    String b =
        "<form><actionbarstyle height='5ex'><font familyid='20' name='Arial' pitch='variable'"
            + " truetype='false'/></actionbarstyle></form>";
    assertEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(b));
  }

  @Test
  void normalizeStripsFormulaClassItem() {
    String a =
        "<view name='V'><code event='selection'><formula>SELECT @All</formula></code>"
            + "<item name='$FormulaClass'><text>3998</text></item></view>";
    String b =
        "<view name='V'><code event='selection'><formula>SELECT @All</formula></code>"
            + "<item name='$FormulaClass'><text>1</text></item></view>";
    assertEquals(DesignDiff.normalizeForDiff(a), DesignDiff.normalizeForDiff(b));
  }

  @Test
  void normalizeStripsXpageClassReadersFileSizeAndFileItems() {
    String withClass =
        "<xpage name='P.xsp'><item name='$ClassIndexItem'><text>x</text></item>"
            + "<item name='$ClassData1'><rawitemdata type='1'>AAAA</rawitemdata></item>"
            + "<item name='$ClassSize1'><number>12</number></item><body/></xpage>";
    String noClass = "<xpage name='P.xsp'><body/></xpage>";
    assertEquals(DesignDiff.normalizeForDiff(withClass), DesignDiff.normalizeForDiff(noClass));

    String withReaders =
        "<view name='V'><code event='selection'><formula>SELECT @All</formula></code>"
            + "<item name='$Readers'><textlist><text>[SearchSiteAdmin]</text></textlist></item>"
            + "</view>";
    String noReaders =
        "<view name='V'><code event='selection'><formula>SELECT @All</formula></code></view>";
    assertEquals(DesignDiff.normalizeForDiff(withReaders), DesignDiff.normalizeForDiff(noReaders));

    String withFileMeta =
        "<xpagesresource name='.classpath'><item name='$FileSize'><number>99</number></item>"
            + "<item name='$FILE'><file name='.classpath'>AAA</file></item></xpagesresource>";
    String noFileMeta = "<xpagesresource name='.classpath'/>";
    assertEquals(
        DesignDiff.normalizeForDiff(withFileMeta), DesignDiff.normalizeForDiff(noFileMeta));

    String wsA =
        "<webserviceconsumer name='C'><item name='$FILE'><file name='c.jar'>"
            + "<created><datetime>20200101T000000,00</datetime></created>AAAA</file></item>"
            + "</webserviceconsumer>";
    String wsB =
        "<webserviceconsumer name='C'><item name='$FILE'><file name='c.jar'>"
            + "<created><datetime>20210101T000000,00</datetime></created>BBBB</file></item>"
            + "</webserviceconsumer>";
    assertEquals(DesignDiff.normalizeForDiff(wsA), DesignDiff.normalizeForDiff(wsB));

    String providerA =
        "<note class='filter'><item"
            + " name='$AssistVersion'><datetime>20261221T100117,34+01</datetime></item><item"
            + " name='$AssistAction'><rawitemdata>QQ==</rawitemdata></item></note>";
    String providerB =
        "<note class='filter'><item"
            + " name='$AssistVersion'><datetime>20261221T100616,89+01</datetime></item><item"
            + " name='$AssistAction'><rawitemdata>QQ==</rawitemdata></item></note>";
    assertEquals(DesignDiff.normalizeForDiff(providerA), DesignDiff.normalizeForDiff(providerB));
    assertFalse(
        DesignDiff.normalizeVolatile(providerA).equals(DesignDiff.normalizeVolatile(providerB)));
  }

  @Test
  void normalizeStripsColumnHideDetailRowsDefaultFalse() {
    String with = "<view name='V'><column hidedetailrows='false' itemname='A'/></view>";
    String without = "<view name='V'><column itemname='A'/></view>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsTableWidthtypeFitmargins() {
    String with = "<table refwidth='6in' widthtype='fitmargins'><tablerow/></table>";
    String without = "<table refwidth='6in'><tablerow/></table>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeUnwrapsRegionAroundPicture() {
    String selfClose =
        "<par><region regionid='2'/><picture name='P'><imageref name='i'/></picture></par>";
    String wrapped =
        "<par><region regionid='2'><picture name='P'><imageref name='i'/></picture>"
            + "</region></par>";
    assertEquals(DesignDiff.normalizeForDiff(selfClose), DesignDiff.normalizeForDiff(wrapped));
  }

  @Test
  void normalizeStripsConflictActionAndWebOnClick() {
    String withConflict = "<page conflictaction='mergenoconflicts' name='R'>x</page>";
    String noConflict = "<page name='R'>x</page>";
    assertEquals(
        DesignDiff.normalizeForDiff(withConflict), DesignDiff.normalizeForDiff(noConflict));

    String withWebClick =
        "<button><code event='onClick' for='web'><javascript>launchForm('x');"
            + "</javascript></code><font name='Arial'/>View</button>";
    String noWebClick = "<button><font name='Arial'/>View</button>";
    assertEquals(
        DesignDiff.normalizeForDiff(withWebClick), DesignDiff.normalizeForDiff(noWebClick));
  }

  @Test
  void normalizeStripsDatetimeformatTag() {
    String with =
        "<field type='datetime'><datetimeformat date='yearmonthday' show='date'"
            + " time='hourminutesecond' zone='never'/><code event='defaultvalue'>"
            + "<formula>@Now</formula></code></field>";
    String without =
        "<field type='datetime'><code event='defaultvalue'><formula>@Now</formula>"
            + "</code></field>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeStripsEmptyGlobalsAndLanguageItem() {
    String withGlobals =
        "<view name='V'><globals/><code event='selection'><formula>SELECT @All</formula>"
            + "</code></view>";
    String noGlobals =
        "<view name='V'><code event='selection'><formula>SELECT @All</formula></code></view>";
    assertEquals(DesignDiff.normalizeForDiff(withGlobals), DesignDiff.normalizeForDiff(noGlobals));

    String withLang =
        "<note class='form'><item name='$LANGUAGE'><text>en</text></item>"
            + "<item name='$Flags'><text>~C4gP</text></item>"
            + "<item name='$TITLE'><text>.classpath</text></item></note>";
    String noLang =
        "<note class='form'><item name='$Flags'><text>~C4g</text></item>"
            + "<item name='$TITLE'><text>.classpath</text></item></note>";
    assertEquals(DesignDiff.normalizeForDiff(withLang), DesignDiff.normalizeForDiff(noLang));
  }

  @Test
  void normalizeDropsGotoTargetColonAndMidnightEndtime() {
    String withColon =
        "<agent name='A'><code event='initialize'><lotusscript>"
            + "GoTo ErrorOccurred:\nErrorOccurred:\n"
            + "</lotusscript></code></agent>";
    String withoutColon =
        "<agent name='A'><code event='initialize'><lotusscript>"
            + "GoTo ErrorOccurred\nErrorOccurred:\n"
            + "</lotusscript></code></agent>";
    assertEquals(DesignDiff.normalizeForDiff(withColon), DesignDiff.normalizeForDiff(withoutColon));

    String noEnd =
        "<agent name='O'><trigger><schedule type='byminutes'>"
            + "<starttime><datetime>T040000,00</datetime></starttime>"
            + "</schedule></trigger></agent>";
    String midEnd =
        "<agent name='O'><trigger><schedule type='byminutes'>"
            + "<starttime><datetime>T040000,00</datetime></starttime>"
            + "<endtime><datetime>T000000,00</datetime></endtime>"
            + "</schedule></trigger></agent>";
    assertEquals(DesignDiff.normalizeForDiff(noEnd), DesignDiff.normalizeForDiff(midEnd));
  }

  @Test
  void normalizeStripsExtattrsAndHtmltitle() {
    String with =
        "<action extattrs='[Hoveractions-dynamicmenu]' title='X'/>"
            + "<urllink htmltitle='URL' showborder='false'>y</urllink>";
    String without = "<action title='X'/><urllink showborder='false'>y</urllink>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
  }

  @Test
  void normalizeLotusScriptPipeStringsDoNotStartBraceMode() {
    String tabs =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "replacements.content(|{{meetingid}}|) = meetingid$\n"
            + "Select Case Me.MeetingService:\n\t\tCase DOMI_SERVICE_TEAMS:\n"
            + "</lotusscript></code></scriptlibrary>";
    String lines =
        "<scriptlibrary name='X'><code event='options'><lotusscript>"
            + "replacements.content(|{{meetingid}}|) = meetingid$\n"
            + "Select Case Me.MeetingService\n\t\tCase DOMI_SERVICE_TEAMS:\n"
            + "</lotusscript></code></scriptlibrary>";
    assertEquals(DesignDiff.normalizeForDiff(tabs), DesignDiff.normalizeForDiff(lines));
  }

  @Test
  void normalizeStripsBorderFormRepIdJavaResourceAndKeywordsColumns() {
    String withBorder =
        "<form><pardef id='1'/><border outsidewidth='0px 0px 10px'/>"
            + "<subformref name='Orientation'/></form>";
    String noBorder = "<form><pardef id='1'/><subformref name='Orientation'/></form>";
    assertEquals(DesignDiff.normalizeForDiff(withBorder), DesignDiff.normalizeForDiff(noBorder));

    String withRep =
        "<form><item name='$Form_RepId'><datetimelist><datetime>19981218T003459,58-05"
            + "</datetime></datetimelist></item><body/></form>";
    String noRep = "<form><body/></form>";
    assertEquals(DesignDiff.normalizeForDiff(withRep), DesignDiff.normalizeForDiff(noRep));

    String jarMany =
        "<agent name='MsgExt'><javaresource name='a.jar'>AAAA</javaresource>"
            + "<javaresource name='b.jar'>BBBB</javaresource><javaresource/></agent>";
    String jarOne = "<agent name='MsgExt'><javaresource name='c.jar'>CCCC</javaresource></agent>";
    assertEquals(DesignDiff.normalizeForDiff(jarMany), DesignDiff.normalizeForDiff(jarOne));

    String withCols =
        "<field name='Goal' type='number'><keywords allownew='true' columns='1'"
            + " ui='dialoglist'/></field>";
    String noCols =
        "<field name='Goal' type='number'><keywords allownew='true' ui='dialoglist'/></field>";
    assertEquals(DesignDiff.normalizeForDiff(withCols), DesignDiff.normalizeForDiff(noCols));
  }

  @Test
  void normalizeStripsTableChromeSectiontitlePardefAndDoclinkWrapper() {
    String colsA =
        "<subform><table><tablecolumn width='14%'/><tablecolumn width='2in'/>"
            + "<tablerow><par def='6'><border/></par></tablerow></table></subform>";
    String colsB =
        "<subform><table><tablecolumn width='11%'/><tablecolumn width='2in'/>"
            + "<tablecolumn width='16%'/><tablerow><tablecell>"
            + "<pardef id='7' keeptogether='true' keepwithnext='true'/>"
            + "<par def='6'><border/></par></tablecell></tablerow></table></subform>";
    assertEquals(DesignDiff.normalizeForDiff(colsA), DesignDiff.normalizeForDiff(colsB));

    String stA =
        "<form><sectiontitle color='teal' pardef='172'><text>Administration</text>"
            + "</sectiontitle></form>";
    String stB =
        "<form><sectiontitle color='teal' pardef='177'><text>Administration</text>"
            + "</sectiontitle></form>";
    assertEquals(DesignDiff.normalizeForDiff(stA), DesignDiff.normalizeForDiff(stB));

    String link =
        "<par><doclink document='ABC' server='X'><run>After you've completed</run></doclink></par>";
    String plain = "<par><run>After you've completed</run></par>";
    assertEquals(DesignDiff.normalizeForDiff(link), DesignDiff.normalizeForDiff(plain));
  }

  @Test
  void volatileModeKeepsFlagsAndReadersDifferences() {
    String withFlags = "<view name='V'><item name='$Flags'><text>~C4gP</text></item></view>";
    String noProhibit = "<view name='V'><item name='$Flags'><text>~C4g</text></item></view>";
    // Round-trip strip collapses both; public /diff must not.
    assertEquals(DesignDiff.normalizeForDiff(withFlags), DesignDiff.normalizeForDiff(noProhibit));
    assertNotEquals(
        DesignDiff.normalizeVolatile(withFlags), DesignDiff.normalizeVolatile(noProhibit));

    String withReaders =
        "<view name='V'><item name='$Readers'><text>[Admin]</text></item><column"
            + " itemname='a'/></view>";
    String noReaders = "<view name='V'><column itemname='a'/></view>";
    assertEquals(DesignDiff.normalizeForDiff(withReaders), DesignDiff.normalizeForDiff(noReaders));
    assertNotEquals(
        DesignDiff.normalizeVolatile(withReaders), DesignDiff.normalizeVolatile(noReaders));

    JsonObject api =
        DesignDiff.compare(
            new DesignDiff.Side("view", "V", withFlags, "note"),
            new DesignDiff.Side("view", "V", noProhibit, "dxl"));
    assertEquals("VOLATILE", api.getString("normalizeMode"));
    assertFalse(api.getBoolean("identical"));
  }

  @Test
  void normalizeUnwrapsInjectedRtlReadingOrderRuns() {
    String src = "<form name='UltraliteStylesheet' language='ar'><par def='1'>}</par></form>";
    String after =
        "<form name='UltraliteStylesheet' language='ar'><par def='1'>"
            + "<run readingorder='righttoleft'>}</run></par></form>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(after));
    String withFont =
        "<form name='UltraliteStylesheet' language='ar'><par def='1'>"
            + "<run readingorder='righttoleft'><font name='Courier New'/>}</run></par></form>";
    assertTrue(!DesignDiff.normalizeForDiff(src).equals(DesignDiff.normalizeForDiff(withFont)));
  }

  @Test
  void knownDominoLossIncludesReadingOrder() {
    assertTrue(DesignDiff.KNOWN_DOMINO_LOSS.contains("readingorder"));
  }

  @Test
  void normalizeStripsInjectedQuotedAttributes() {
    String with =
        "<form name='F'><actionbuttonstyle bgcolor='system'/><font size='9pt' name='Arial'/>"
            + "<outlineentry type='outline'/><keywords columns='1'/></form>";
    String without =
        "<form name='F'><actionbuttonstyle/><font name='Arial'/>"
            + "<outlineentry/><keywords/></form>";
    assertEquals(DesignDiff.normalizeForDiff(with), DesignDiff.normalizeForDiff(without));
    String prefix = "<fontfoo size='9pt'/><form name='F'/>";
    assertTrue(DesignDiff.normalizeForDiff(prefix).contains("size='9pt'"));
    String unclosed = "<form name='F'><font size='9pt'";
    assertTrue(DesignDiff.normalizeForDiff(unclosed).contains("size='9pt'"));
    String signed = "<form name='F' flags='sign compress extra'/>";
    String unsigned = "<form name='F' flags='compress extra'/>";
    assertEquals(DesignDiff.normalizeForDiff(signed), DesignDiff.normalizeForDiff(unsigned));
    String onlySign = "<form name='F' flags='sign'/>";
    String noFlags = "<form name='F'/>";
    assertEquals(DesignDiff.normalizeForDiff(onlySign), DesignDiff.normalizeForDiff(noFlags));
    String mismatch = "<font size='10pt' name='Arial'/>";
    assertTrue(DesignDiff.normalizeForDiff(mismatch).contains("size='10pt'"));
    String unquoted = "<font size=9pt name='Arial'/>";
    assertTrue(DesignDiff.normalizeForDiff(unquoted).contains("size=9pt"));
    String falseNeedle = "<font mysize='9pt' name='Arial'/>";
    assertTrue(DesignDiff.normalizeForDiff(falseNeedle).contains("mysize='9pt'"));
    String unquotedHide = "<form name='F' hide=web/>";
    assertTrue(DesignDiff.normalizeForDiff(unquotedHide).contains("hide=web"));
    String nestedHide = "<form name='F'xhide='v3'/>";
    assertTrue(DesignDiff.normalizeForDiff(nestedHide).contains("xhide='v3'"));
    String spaced = "<form name='B' alias='A'  >";
    assertFalse(DesignDiff.normalizeForDiff(spaced).contains("alias="));
    DesignDiff.normalizeForDiff("<form name='F' hide=");
    DesignDiff.normalizeForDiff("<form name='F' hide='v3");
    DesignDiff.normalizeForDiff("<font size=");
    DesignDiff.normalizeForDiff("<font size='9pt");
    DesignDiff.normalizeForDiff("<font size='9pt>");
    DesignDiff.normalizeForDiff("<form/name='F'>");
    DesignDiff.normalizeForDiff("<>");
    DesignDiff.normalizeForDiff("<form name='A' alias='B' />");
    DesignDiff.normalizeForDiff("<form name = 'A' alias= 'B'/>");
    DesignDiff.normalizeForDiff("<form name alias='A' other='B'/>");
    DesignDiff.normalizeForDiff("<form name='A alias='B'/>");
  }
}
