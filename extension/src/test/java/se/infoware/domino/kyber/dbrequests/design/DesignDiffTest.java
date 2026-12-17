package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

class DesignDiffTest {

  @Test
  void identicalAfterNormalize() {
    String left =
        "<form name='A' noteid='1' unid='U1' comment='Hi'><field name='S' type='text' kind='editable'/></form>";
    String right =
        "<form name='A' noteid='2' unid='U2' comment='Hi'><field name='S' type='text' kind='editable'/></form>";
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
        "<form name='A' comment='New'><field name='S' type='text' kind='editable'/><field name='T' type='text' kind='editable'/></form>";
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
            "<form name='A' noteid='1' unid='UU'><item name='$DesignerBuild'><text>x</text></item></form>");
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
  }

  @Test
  void normalizeRemapsPardefIdsAndCompositeCounters() {
    String left =
        "<form><compositedata afterparcount='7' prevtype='1'/><pardef id='4'/><par def='4'>X</par></form>";
    String right =
        "<form><compositedata afterparcount='6' prevtype='9'/><pardef id='9'/><par def='9'>X</par></form>";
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
  void normalizeCollapsesInjectedEmptyCompositedata() {
    String src = "<form><button/><compositedata/><button/></form>";
    String tgt = "<form><button/><compositedata/><compositedata/><button/></form>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(tgt));
  }

  @Test
  void normalizeDropsNonRoundtrippableWebJavaInJavascript() {
    String with =
        "<form><code event='jsheader' for='web'><javascript>var ok=1</javascript></code>"
            + "<button>Check Syntax<code event='onClick' for='web'><javascript>"
            + "import java.util.*;\nSession s = getSession();\n</javascript></code>"
            + "<code event='options'><lotusscript>Option Declare</lotusscript></code></button></form>";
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
    String src = "<form><body><richtext><par>A</par><pardef id='1' leftmargin='1in'/>"
        + "<par def='1'>B</par></richtext></body></form>";
    String tgt = "<form><body><richtext><pardef id='1'/><par def='1'>A</par>"
        + "<pardef id='2' leftmargin='1in'/><par def='2'>B</par></richtext></body></form>";
    assertEquals(DesignDiff.normalizeForDiff(src), DesignDiff.normalizeForDiff(tgt));
  }
}
