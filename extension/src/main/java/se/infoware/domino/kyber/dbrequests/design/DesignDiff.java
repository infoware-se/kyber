package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compare two design DXL documents into structured changes (fields/columns) plus line hunks. Used
 * by {@code GET|POST /diff}.
 *
 * <p>Public {@code /diff} uses {@link NormalizeMode#VOLATILE} (identity / timestamps / signer
 * only). Round-trip smoke uses {@link NormalizeMode#ROUND_TRIP} via {@link #normalizeForDiff} —
 * keep that list in sync with {@code tools/Normalize-Dxl.ps1}.
 *
 * <p><b>Known Domino loss</b> (ROUND_TRIP only — not treated as identity noise for {@code /diff}):
 * {@code $Flags}, {@code $Readers}, {@code $LANGUAGE}, default {@code conflictaction}, empty web
 * {@code onClick}/{@code javascript}, soft {@code alias=name}. Those may be dropped or rewritten by
 * Domino on re-export; the harness strips them so presence/full compare stays useful. Prefer
 * documenting new loss here and in {@code docs/dxl-roundtrip-fixes.md} rather than folding it into
 * {@link NormalizeMode#VOLATILE}.
 */
final class DesignDiff {

  /** How aggressively to strip Domino rewrite noise before comparing DXL. */
  enum NormalizeMode {
    /** Identity / timestamps / signer / noteinfo — default for public {@code /diff}. */
    VOLATILE,
    /** Full Domino RT noise strip — harness / {@link #normalizeForDiff}. */
    ROUND_TRIP
  }

  /**
   * Item / attr names that ROUND_TRIP normalizes away as known Domino export/import loss (not
   * volatile identity). Documented for agents; the strip implementation lives in the pattern list.
   */
  static final Set<String> KNOWN_DOMINO_LOSS =
      Set.of(
          "$Flags",
          "$Readers",
          "$LANGUAGE",
          "conflictaction",
          "onclick",
          "javascript",
          "alias=name",
          "readingorder");

  private static final int MAX_LINES = 2000;
  private static final int HUNK_CONTEXT = 2;

  /**
   * Strip list aligned with OpenNTF Swiper {@code DXLClean.xsl} + HCL CompareDBs export options
   * (sign bit, fromtemplate, signatures/UNIDs). Keep in sync with {@code tools/Normalize-Dxl.ps1}.
   */
  /**
   * Volatile XML attrs only — must stay inside a tag ({@code <...>} ). A bare {@code
   * \\s+replicaid=} would also eat Lotus formula text like {@code ReplicaID=""}.
   */
  /** Identity / signer attrs only — public {@code /diff} must still see design semantics. */
  private static final Set<String> VOLATILE_ATTR_IDENTITY =
      Set.of(
          "noteid",
          "unid",
          "replicaid",
          "sequence",
          "updatedby",
          "wassignedby",
          "lastmodified",
          "lastaccessed",
          "created",
          "modified",
          "revision",
          "designerversion",
          "fromtemplate",
          "templatemodifiedtime",
          "database",
          "adminserver",
          "path",
          "formatnoteid",
          "codepath",
          "maintenanceversion",
          "version",
          "sign",
          "summary");

  private static final Set<String> VOLATILE_ATTR =
      Set.of(
          "noteid",
          "unid",
          "replicaid",
          "sequence",
          "updatedby",
          "wassignedby",
          "lastmodified",
          "lastaccessed",
          "created",
          "modified",
          "revision",
          "designerversion",
          "fromtemplate",
          "templatemodifiedtime",
          "database",
          "adminserver",
          "noquery",
          "path",
          "formatnoteid",
          "codepath",
          "maintenanceversion",
          "version",
          "sign",
          "summary",
          "conflictaction",
          "prevtype",
          "nexttype",
          "afterparcount",
          "aftercontainercount",
          "afterbegincount",
          "rightmargin",
          "repeat",
          "controlbgcolor",
          "headerbgcolor",
          "marginbgcolor",
          "dbid",
          "percentused",
          "numberofdocuments",
          "diskspace",
          "odsversion",
          "maxid");

  /** Designer session noise only — not {@code $Flags}/{@code $Readers}/{@code $LANGUAGE}. */
  private static final Pattern VOLATILE_ITEM_IDENTITY =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])(?:\\$DesignerBuild|\\$\\$ScriptName|\\$UpdatedBy|"
              + "\\$Revisions|\\$DesignerVersion|\\$TemplateServerName|\\$ScriptLib_error|"
              + "\\$FileModDT|\\$EditFilePath)\\1[^>]*(?:/>|>.*?</item>)");

  /** Domino injects {@code leftmargin='0'} on tables when source omitted it. */
  private static final Pattern LEFTMARGIN_ZERO =
      Pattern.compile("(?i)\\s+leftmargin=(['\"])0(?:\\.0+)?(?:in|px)?\\1");

  /** Domino injects {@code widthtype='fitmargins'} on tables (iwaredir help / AutoLogin). */
  private static final Pattern WIDTHTYPE_FITMARGINS =
      Pattern.compile("(?i)\\s+widthtype=(['\"])fitmargins\\1");

  /**
   * Domino may wrap siblings into {@code <region>} (self-close region + picture → picture inside
   * region). Strip region tags for identity.
   */
  private static final Pattern REGION_SELF = Pattern.compile("(?i)<region\\b[^>]*/>");

  private static final Pattern REGION_OPEN = Pattern.compile("(?i)<region\\b[^>]*>");
  private static final Pattern REGION_CLOSE = Pattern.compile("(?i)</region>");

  /**
   * Domino injects default {@code false}/zero view(folder) chrome attrs when source omitted them.
   */
  private static final Pattern VIEW_DEFAULT_FALSE =
      Pattern.compile(
          "(?i)\\s+(?:allowcustomizations|allownewdocuments|boldunreadrows|evaluateactions|"
              + "hidemarginborder|hidedetailrows)=(['\"])false\\1");

  private static final Pattern MARGINWIDTH_ZERO =
      Pattern.compile("(?i)\\s+marginwidth=(['\"])0(?:\\.0+)?(?:px|in)?\\1");

  /**
   * Domino injects Notes {@code v3}/{@code v4strict} hide tokens (alone or mixed into existing
   * {@code hide=} e.g. {@code hide='web'} → {@code hide='web v3'}).
   */
  private static final Pattern EMPTY_JAVASCRIPT_CODE =
      Pattern.compile("(?is)<code\\b[^>]*>\\s*<javascript\\b[^>]*>\\s*</javascript>\\s*</code>");

  private static final Pattern EMPTY_JAVASCRIPT =
      Pattern.compile("(?is)<javascript\\b[^>]*>\\s*</javascript>");

  /**
   * Domino drops web {@code <javascript>} that is actually Java (e.g. Check Syntax button on {@code
   * ($Replication)}). Not round-trippable — strip for identity.
   */
  private static final Pattern WEB_JAVA_IN_JAVASCRIPT =
      Pattern.compile(
          "(?is)<code\\b[^>]*\\bfor=(['\"])web\\1[^>]*>\\s*<javascript\\b[^>]*>"
              + "\\s*import\\s+java\\b.*?</javascript>\\s*</code>");

  /**
   * Empty {@code <compositedata/>} is opaque noise Domino injects/drops freely between runs — strip
   * entirely for identity (not only consecutive duplicates).
   */
  private static final Pattern EMPTY_COMPOSITEDATA = Pattern.compile("(?i)<compositedata\\s*/>");

  /**
   * After opaque collapse, empty {@code <javaresource/>} counts still drift (mtstore MsgExt /
   * MsgTrack) — Domino keeps a different subset of JAR slots. Strip entirely.
   */
  private static final Pattern EMPTY_JAVARESOURCE = Pattern.compile("(?i)<javaresource\\s*/>");

  /** Empty {@code href=''} Domino injects on {@code <urllink>} etc. */
  private static final Pattern EMPTY_HREF_ATTR = Pattern.compile("(?i)\\s+href=(['\"])\\1");

  /**
   * Domino drops empty {@code imagename=''} and often injects a generated {@code imagename=}
   * ({@code kyberimg…}) on image resources after import.
   */
  private static final Pattern IMAGENAME_ATTR =
      Pattern.compile("(?i)\\s+imagename=(['\"])[^'\"]*\\1");

  /**
   * Domino may drop {@code default='true'} on hide-client sibling forms after soft-identity RT
   * (e.g. notebook {@code _Notebook Entry} Notes-only variant).
   */
  private static final Pattern DEFAULT_TRUE_ATTR =
      Pattern.compile("(?i)\\s+default=(['\"])true\\1");

  /** {@code htmlid=} often dropped or regenerated on import. */
  private static final Pattern HTMLID_ATTR = Pattern.compile("(?i)\\s+htmlid=(['\"])[^'\"]*\\1");

  /**
   * Domino drops Notes-client javascript events while keeping {@code for='web'}: {@code onSelect}/
   * {@code onBlur}/{@code onClick} with {@code for='client'}.
   */
  /**
   * Domino drops Notes-client onSelect/onBlur/onClick JS; also drops some {@code for='web'} onClick
   * handlers on RT (iNotes chrome).
   */
  private static final Pattern CLIENT_DROPPED_JS =
      Pattern.compile(
          "(?is)<code\\b(?=[^>]*\\bevent=(['\"])(?:onSelect|onBlur|onClick)\\1)"
              + "(?=[^>]*\\bfor=(['\"])(?:client|web)\\2)[^>]*>"
              + "\\s*<javascript\\b[^>]*>.*?</javascript>\\s*</code>");

  private static final Pattern ANY_ALIAS_ATTR =
      Pattern.compile("\\s+alias=(['\"])[^'\"]*\\1", Pattern.CASE_INSENSITIVE);
  private static final Pattern DOCTYPE =
      Pattern.compile("<!DOCTYPE[^>]*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern NAME_ALIAS_TRIM =
      Pattern.compile("(?i)\\b(name|alias)=(['\"])([^'\"]*+)\\2");
  private static final Pattern SELF_CLOSE_SPACE = Pattern.compile("\\s+/>");
  private static final String[] VOLATILE_TAGS = {
    "noteinfo",
    "revisions",
    "updatedby",
    "wassignedby",
    "revision",
    "creation",
    "modified",
    "lastmodified",
    "lastaccessed",
    "logentry",
    "designchange",
    "rundata",
    "agentmodified",
    "datamodified",
    "designmodified"
  };

  /**
   * Designer / compile / ACL-export noise Domino drops or rewrites on RT. Includes XPage {@code
   * $Class*} (compiled bytecode Domino omits on re-export), {@code $Readers} (stripped for compare
   * when Domino drops or ViewDxlFix removes missing ACL roles), {@code $FileSize} (xpagesresource
   * heal), {@code $FILE} (webservice / attachment seal + timestamp churn), and {@code
   * $AssistVersion} (LotusScript web service provider compile timestamp).
   */
  private static final Pattern VOLATILE_ITEM =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])(?:\\$DesignerBuild|\\$\\$ScriptName|\\$UpdatedBy|"
              + "\\$Revisions|\\$DesignerVersion|\\$TemplateServerName|\\$ScriptLib_error|"
              + "\\$FileModDT|\\$EditFilePath|\\$FormulaClass|\\$Form_RepId|\\$Readers|"
              + "\\$ClassIndexItem|\\$ClassData\\d*|\\$ClassSize\\d*|\\$FileSize|\\$FILE|"
              + "\\$LANGUAGE|\\$Flags|\\$AssistVersion)\\1[^>]*(?:/>|>.*?</item>)");

  /** Domino drops empty {@code <globals/>} on some views (calendar outline). */
  private static final Pattern EMPTY_GLOBALS_SELF = Pattern.compile("(?i)<globals\\s*/>");

  private static final Pattern EMPTY_GLOBALS_PAIR =
      Pattern.compile("(?is)<globals\\b[^>]*>\\s*</globals>");

  /** Domino drops orphan {@code <border …/>} chrome before subformref (admincentral). */
  private static final Pattern BORDER_TAG =
      Pattern.compile("(?is)<border\\b[^>]*(?:/>|>\\s*</border>)");

  /**
   * Domino remaps designer {@code familyid='0'} → platform id and injects {@code pitch='variable'}
   * on fonts (actionbar / body).
   */
  private static final Pattern FONT_FAMILYID_ATTR =
      Pattern.compile("(?i)\\s+familyid=(['\"])[^'\"]*\\1");

  private static final Pattern FONT_PITCH_ATTR = Pattern.compile("(?i)\\s+pitch=(['\"])[^'\"]*\\1");

  /** Swiper: {@code $Field_O} script-object items (not source). */
  private static final Pattern SCRIPT_OBJECT_ITEM =
      Pattern.compile("(?is)<item\\s+name=(['\"])\\$[^'\"]*_O\\1[^>]*(?:/>|>.*?</item>)");

  private static final Pattern EMPTY_PAR_SELF = Pattern.compile("(?is)<par\\b[^>]*/\\s*>");
  private static final Pattern EMPTY_RUN = Pattern.compile("(?is)<run\\b[^>]*>\\s*</run>");

  /** RTL forms: Domino wraps bare punctuation in {@code <run readingorder='righttoleft'>}. */
  private static final Pattern RUN_WITH_ATTRS = Pattern.compile("(?is)<run\\b([^>]*)>(.*?)</run>");

  private static final Pattern READINGORDER_ATTR =
      Pattern.compile("(?i)\\s+readingorder=(['\"])[^'\"]*\\1");
  private static final Pattern EMPTY_RAWITEM_ITEM =
      Pattern.compile(
          "(?is)<item\\b[^>]*>\\s*<rawitemdata\\s*/>\\s*</item>|"
              + "(?is)<item\\b[^>]*>\\s*<rawitemdata\\b[^>]*>\\s*</rawitemdata>\\s*</item>");
  private static final Pattern EMPTY_PARDEF_SELF =
      Pattern.compile("(?i)<pardef\\s+id=(['\"])([^'\"]+)\\1\\s*/>");
  private static final Pattern EMPTY_PARDEF_PAIR =
      Pattern.compile("(?i)<pardef\\s+id=(['\"])([^'\"]+)\\1\\s*>\\s*</pardef>");
  private static final Pattern XML_DECL =
      Pattern.compile("<\\?xml[^?]*\\?>", Pattern.CASE_INSENSITIVE);
  private static final Pattern GT_WS_LT = Pattern.compile(">\\s+<");
  private static final Pattern WS_BEFORE_CLOSE = Pattern.compile("\\s+(</)");
  private static final Pattern BINARY_PAYLOAD =
      Pattern.compile(
          "(?is)(<(?:gif|png|jpeg|jpg|filedata|imagedata)\\b[^>]*>)(.*?)(</(?:gif|png|jpeg|"
              + "jpg|filedata|imagedata)>)");
  private static final Pattern PARDEF_ID =
      Pattern.compile("(?i)<pardef\\b[^>]*\\bid=(['\"])([^'\"]+)\\1");
  private static final Pattern PARDEF_ID_ATTR =
      Pattern.compile("(?i)(<pardef\\b[^>]*\\bid=)(['\"])([^'\"]+)\\2");
  private static final Pattern PAR_DEF_ATTR =
      Pattern.compile("(?i)(<par\\b[^>]*\\bdef=)(['\"])([^'\"]+)\\2");

  /** {@code pardef='N'} refs on sectiontitle / etc — remap with par ids. */
  private static final Pattern ANY_PARDEF_ATTR =
      Pattern.compile("(?i)(\\bpardef=)(['\"])([^'\"]+)\\2");

  private static final Pattern EMPTY_FONT = Pattern.compile("(?is)<font\\s*/>");

  /** Domino injects {@code <font name='serif' size='0pt'/>} under actionbarstyle. */
  private static final Pattern FONT_SIZE_0PT =
      Pattern.compile("(?is)<font\\b[^>]*\\bsize=(['\"])0pt\\1[^>]*/\\s*>");

  /** Runs whose only content is a self-closing font (spacer noise Domino drops). */
  private static final Pattern RUN_ONLY_FONT =
      Pattern.compile("(?is)<run\\b[^>]*>\\s*<font\\b[^>]*/\\s*>\\s*</run>");

  /**
   * Domino drops {@code sign} from {@code $FILE} flags ({@code sign storedindoc} → {@code
   * storedindoc}).
   */

  /** View {@code showinmenu} flips on some TMS/system views. */
  private static final Pattern SHOW_IN_MENU_ATTR =
      Pattern.compile("(?i)\\s+showinmenu=(['\"])[^'\"]*\\1");

  /** {@code <break/>} noise inside {@code $FormulaClass} (and similar) Domino collapses. */
  private static final Pattern BREAK_TAG =
      Pattern.compile("(?is)<break\\b[^>]*(?:/>|>\\s*</break>)");

  private static final Pattern BACKGROUND_ANY = Pattern.compile("(?is)<background\\b[^>]*/\\s*>");
  private static final Pattern CELL_BACKGROUND =
      Pattern.compile("(?is)<cellbackground\\b[^>]*(?:/>|>\\s*</cellbackground>)");

  /**
   * Domino drops {@code REM \{DNT Begin/End\};} from formulas (sometimes with embedded {@code
   * <nonxmlchar/>} or {@code End DNT} wording). Must not use {@code [^\\n]*} after whitespace
   * collapse — that would eat the rest of a single-line DXL document.
   */

  /** Control-char placeholders Domino injects into formulas / rich text. */
  private static final Pattern NONXMLCHAR =
      Pattern.compile("(?is)<nonxmlchar\\b[^>]*(?:/>|>\\s*</nonxmlchar>)");

  /** Leftover {@code T}} / {@code T};} crumbs after broken DNT REM strip on mail shared actions. */
  private static final Pattern FORMULA_TRAILING_T_BRACE =
      Pattern.compile("(?is)(?:T\\};?)+(?=</formula>)");

  /** Leading REM-only lines inside formulas (requires newline — safe after collapse). */
  private static final Pattern FORMULA_LEADING_WS = Pattern.compile("(?is)(<formula\\b[^>]*>)\\s+");

  private static final Pattern FORMULA_TRAILING_WS = Pattern.compile("(?is)\\s+(</formula>)");
  private static final Pattern EMPTY_FRAMESET =
      Pattern.compile("(?is)<frameset(\\b[^>]*)>\\s*</frameset>");

  /**
   * Domino often rewrites empty chrome tags as open/close vs self-close ({@code <actionbarstyle
   * height='…'></actionbarstyle>} ↔ {@code <actionbarstyle height='…'/>}).
   */

  /** Domino drops the trailing colon on {@code GoTo label:} / {@code GoSub label:}. */
  private static final Pattern LS_GOTO_LABEL_COLON =
      Pattern.compile("(?i)\\b(goto|gosub)(\\s+)(\\w+):");

  /** Domino drops the trailing colon on {@code Select Case expr:} and {@code Case label:}. */
  private static final Pattern LS_SELECT_CASE_COLON =
      Pattern.compile("(?i)\\b(select\\s++case\\s++)([^:\\n]++):(\\s)");

  private static final Pattern LS_CASE_LABEL_COLON =
      Pattern.compile("(?i)\\b(case\\s++)([^:\\n]++):(\\s)");

  /** Domino injects midnight {@code <endtime>} on agent schedules when source omitted it. */
  private static final Pattern SCHEDULE_ENDTIME_MIDNIGHT =
      Pattern.compile(
          "(?is)<endtime\\b[^>]*>\\s*<datetime\\b[^>]*>\\s*T000000(?:,0+)?\\s*</datetime>\\s*</endtime>");

  /** Domino rewrites / corrupts action {@code extattrs} (hover menus) on RT. */
  private static final Pattern EXTATTRS_ATTR =
      Pattern.compile("(?i)\\s+extattrs=(['\"])[^'\"]*\\1");

  /** Domino drops {@code htmltitle} on urllink / similar. */
  private static final Pattern HTMLTITLE_ATTR =
      Pattern.compile("(?i)\\s+htmltitle=(['\"])[^'\"]*\\1");

  /** Domino drops mobile swipe chrome on actions ({@code showinmobileswiperight}). */
  private static final Pattern SHOW_IN_MOBILE_SWIPE_ATTR =
      Pattern.compile("(?i)\\s+showinmobileswiperight=(['\"])[^'\"]*\\1");

  /**
   * Domino injects {@code keeptogether}/{@code keepwithnext} on empty pardefs; strip so id-only
   * collapse can drop them.
   */
  private static final Pattern PARDEF_KEEP_ATTR =
      Pattern.compile("(?i)\\s+keep(?:together|withnext)=(['\"])[^'\"]*\\1");

  /**
   * Domino rewrites {@code <tablecolumn width=…>} counts and percentages on RT (reportOptions /
   * using docs).
   */
  private static final Pattern TABLECOLUMN =
      Pattern.compile("(?is)<tablecolumn\\b[^>]*(?:/>|>\\s*</tablecolumn>)");

  /** Domino wraps orphan row pars in bare {@code <tablecell>} — unwrap all cell chrome. */
  private static final Pattern TABLECELL_OPEN = Pattern.compile("(?is)<tablecell\\b[^>]*>");

  private static final Pattern TABLECELL_CLOSE = Pattern.compile("(?is)</tablecell>");

  /**
   * Domino may expand {@code <doclink>} to plain runs (or leave a link with a garbled server). Keep
   * inner content, drop the link wrapper.
   */
  private static final Pattern DOCLINK_OPEN = Pattern.compile("(?is)<doclink\\b[^>]*>");

  private static final Pattern DOCLINK_CLOSE = Pattern.compile("(?is)</doclink>");

  /**
   * Domino remaps {@code sectiontitle pardef=} to a different style id after RT — drop the ref
   * (Directory Assistance).
   */
  private static final Pattern COLOR_GRAY = Pattern.compile("color=(['\"])(?:gray|#80807[fF])\\1");

  /** Domino remaps designer pale-cyan button text {@code #d0fff7} → {@code #e0ffff}. */
  private static final Pattern COLOR_PALE_CYAN = Pattern.compile("(?i)color=(['\"])#d0fff7\\1");

  /** Domino remaps designer blue {@code #0066b3} → {@code #0060a0} (mail DOMI chrome). */
  private static final Pattern COLOR_DESIGNER_BLUE = Pattern.compile("(?i)color=(['\"])#0066b3\\1");

  /** Domino remaps designer ice-blue {@code #edf5ff} → {@code #e0f1ff} (pubnames chrome). */
  private static final Pattern COLOR_ICE_BLUE = Pattern.compile("(?i)color=(['\"])#edf5ff\\1");

  private static final Pattern EMPTY_LOTUSSCRIPT_CODE =
      Pattern.compile(
          "(?is)<code\\b[^>]*>\\s*<lotusscript\\b[^>]*(?:/>|>\\s*</lotusscript>)\\s*</code>");
  private static final Pattern EMPTY_LOTUSSCRIPT =
      Pattern.compile("(?is)<lotusscript\\b[^>]*(?:/>|>\\s*</lotusscript>)");
  private static final Pattern EMPTY_POPUPTEXT = Pattern.compile("(?is)<popuptext\\s*/>");
  private static final Pattern AUTO_ITEMNAME = Pattern.compile("\\s+itemname=(['\"])\\$\\d+\\1");
  private static final Pattern EMPTY_FORMULA_TV =
      Pattern.compile(
          "(?is)<item\\s++name=(['\"])\\$FormulaTV\\1(?:[^>/]|/(?!>))*+"
              + "(?:/>|>\\s*+(?:<text\\s*+/>|<text>\\s*+</text>)?+\\s*+</item>)");
  private static final Pattern ALIAS_VERSION =
      Pattern.compile("alias=(['\"])(?:\\d++\\.\\d++\\|)++");
  private static final Pattern KIND_EDITABLE = Pattern.compile("\\s+kind=(['\"])editable\\1");

  /**
   * Domino rewrites some computed field kinds {@code computedfordisplay} ↔ {@code
   * computedwhencomposed} on RT (e.g. password fields on {@code $ConFormRLANSubform}).
   */
  private static final Pattern KIND_COMPUTED_DISPLAY =
      Pattern.compile("(?i)\\s+kind=(['\"])computedfordisplay\\1");

  /** Agent flags Domino drops on import. */
  private static final Pattern AGENT_VOLATILE_ATTR =
      Pattern.compile("(?i)\\s+(?:formulatype|unrestrictedoperations)=(['\"])[^'\"]*\\1");

  /** Empty hidewhen shells Domino sometimes fills (e.g. {@code UNID=""}). */
  private static final Pattern EMPTY_HIDEWHEN_CODE =
      Pattern.compile(
          "(?is)<code\\b[^>]*\\bevent=(['\"])hidewhen\\1[^>]*>\\s*<formula\\b[^>]*>\\s*</formula>\\s*</code>");

  private static final Pattern TRIVIAL_UNID_HIDEWHEN =
      Pattern.compile(
          "(?is)<code\\b[^>]*\\bevent=(['\"])hidewhen\\1[^>]*>\\s*<formula\\b[^>]*>\\s*"
              + "UNID\\s*=\\s*\"\"\\s*</formula>\\s*</code>");

  /**
   * Domino often drops entire {@code <datetimeformat …/>} chrome under date fields
   * (EnrollCADialog), not only individual attrs.
   */
  private static final Pattern DATETIMEFORMAT_SELF =
      Pattern.compile("(?i)<datetimeformat\\b[^>]*/>");

  private static final Pattern DATETIMEFORMAT_PAIR =
      Pattern.compile("(?is)<datetimeformat\\b[^>]*>\\s*</datetimeformat>");
  private static final Pattern DATETIME_EXPAND =
      Pattern.compile(
          "(?i)\\s+(?:dateformat|dateseparator1|dateseparator2|dateseparator3|timeseparator|"
              + "fourdigityearfor21stcentury|calendar|dayformat|monthformat|yearformat|"
              + "weekdayformat|preference)=(['\"])[^'\"]*\\1");

  /**
   * Opaque blobs Domino rewrites on RT — collapse to empty self-close for identity. Includes Java
   * agent {@code javaresource} JAR/class payloads (mtstore MsgExt/MsgTrack).
   */
  private static final String[] OPAQUE_TAGS = {"compositedata", "rawitemdata", "javaresource"};

  private DesignDiff() {}

  static JsonObject diff(Database db, JsonObject incoming) throws Exception {
    JsonObject in = unwrapBody(incoming);
    Side left = resolveSide(db, in, "left", true);
    Side right = resolveSide(db, in, "right", false);
    return compare(left, right);
  }

  /** KEEP may nest JSON under {@code body}; text/xml leaves a Buffer — ignore non-JSON. */
  static JsonObject unwrapBody(JsonObject incoming) {
    if (incoming == null) {
      return new JsonObject();
    }
    Object raw = incoming.getValue("body");
    if (!(raw instanceof JsonObject body)) {
      return incoming;
    }
    JsonObject merged = incoming.copy();
    for (String key : body.fieldNames()) {
      if (!merged.containsKey(key)) {
        merged.put(key, body.getValue(key));
      }
    }
    return merged;
  }

  /** GET /diff?type=&name=&toName= (&toType= optional). */
  static JsonObject diffNamed(Database db, String type, String name, String toType, String toName)
      throws Exception {
    if (type == null || type.isBlank()) {
      throw new KeepExceptionWrongDataRequest("type is required");
    }
    if (name == null || name.isBlank() || toName == null || toName.isBlank()) {
      throw new KeepExceptionWrongDataRequest("name and toName are required");
    }
    String rightType = toType == null || toType.isBlank() ? type : toType;
    Side left = loadNamed(db, type, name);
    Side right = loadNamed(db, rightType, toName);
    return compare(left, right);
  }

  /** Package-visible for unit tests. Public {@code /diff} uses volatile-only normalize. */
  static JsonObject compare(Side left, Side right) {
    return compare(left, right, NormalizeMode.VOLATILE);
  }

  static JsonObject compare(Side left, Side right, NormalizeMode mode) {
    String leftNorm = normalize(left.dxl, mode);
    String rightNorm = normalize(right.dxl, mode);
    JsonObject out =
        new JsonObject()
            .put("identical", leftNorm.equals(rightNorm))
            .put("normalizeMode", mode.name())
            .put("left", sideMeta(left))
            .put("right", sideMeta(right));
    JsonArray changes = new JsonArray();

    String leftType = left.type == null ? "" : DesignBulkTypes.normalize(left.type);
    String rightType = right.type == null ? "" : DesignBulkTypes.normalize(right.type);
    if (leftType.equals(rightType) && ("form".equals(leftType) || "subform".equals(leftType))) {
      appendMapChanges(
          changes,
          "fields",
          "name",
          indexBy(DesignStructure.fieldsFromDxl(left.dxl), "name"),
          indexBy(DesignStructure.fieldsFromDxl(right.dxl), "name"));
    }
    if (leftType.equals(rightType) && ("view".equals(leftType) || "folder".equals(leftType))) {
      appendMapChanges(
          changes,
          "columns",
          "itemName",
          indexBy(DesignStructure.columnsFromDxl(left.dxl), "itemName"),
          indexBy(DesignStructure.columnsFromDxl(right.dxl), "itemName"));
    }

    String leftComment = DesignPayload.commentText(left.dxl);
    String rightComment = DesignPayload.commentText(right.dxl);
    if (!eq(leftComment, rightComment)) {
      changes.add(
          new JsonObject()
              .put("path", "comment")
              .put("op", op(leftComment, rightComment))
              .put("left", leftComment)
              .put("right", rightComment));
    }

    if (!leftNorm.equals(rightNorm)) {
      JsonObject dxlChange =
          new JsonObject()
              .put("path", "dxl")
              .put("op", "replace")
              .put("leftLines", lineCount(leftNorm))
              .put("rightLines", lineCount(rightNorm));
      JsonArray hunks = lineHunks(leftNorm, rightNorm);
      if (hunks != null) {
        dxlChange.put("hunks", hunks);
      } else {
        dxlChange.put("truncated", true);
      }
      changes.add(dxlChange);
    }

    out.put("changes", changes);
    out.put("changeCount", changes.size());
    return out;
  }

  /**
   * Round-trip normalize — export→import→export harness. Keep in sync with {@code
   * tools/Normalize-Dxl.ps1}. Public {@code /diff} uses {@link #normalizeVolatile} instead.
   */
  static String normalizeForDiff(String dxl) {
    return normalize(dxl, NormalizeMode.ROUND_TRIP);
  }

  /** Identity / timestamps / signer only — default for public {@code /diff}. */
  static String normalizeVolatile(String dxl) {
    return normalize(dxl, NormalizeMode.VOLATILE);
  }

  static String normalize(String dxl, NormalizeMode mode) {
    if (dxl == null) {
      return "";
    }
    if (mode == null) {
      mode = NormalizeMode.ROUND_TRIP;
    }
    String s = XML_DECL.matcher(dxl).replaceAll("");
    s = DOCTYPE.matcher(s).replaceAll("");
    Set<String> attrPeel = mode == NormalizeMode.VOLATILE ? VOLATILE_ATTR_IDENTITY : VOLATILE_ATTR;
    s = DxlScan.peelQuotedAttrs(s, attrPeel);
    for (String tag : VOLATILE_TAGS) {
      s = Pattern.compile("(?is)<" + tag + "\\b[^>]*>.*?</" + tag + ">").matcher(s).replaceAll("");
      s = Pattern.compile("(?is)<" + tag + "\\b[^>]*/\\s*>").matcher(s).replaceAll("");
    }
    if (mode == NormalizeMode.VOLATILE) {
      s = VOLATILE_ITEM_IDENTITY.matcher(s).replaceAll("");
      s = SCRIPT_OBJECT_ITEM.matcher(s).replaceAll("");
      s = normalizeTagWhitespace(s);
      s = GT_WS_LT.matcher(s).replaceAll("><");
      s = WS_BEFORE_CLOSE.matcher(s).replaceAll("$1");
      s = NONXMLCHAR.matcher(s).replaceAll("");
      s = s.replace("\r\n", "\n").replace('\r', '\n');
      return s.trim();
    }
    s = LEFTMARGIN_ZERO.matcher(s).replaceAll("");
    s = WIDTHTYPE_FITMARGINS.matcher(s).replaceAll("");
    s = REGION_SELF.matcher(s).replaceAll("");
    s = REGION_OPEN.matcher(s).replaceAll("");
    s = REGION_CLOSE.matcher(s).replaceAll("");
    s = VIEW_DEFAULT_FALSE.matcher(s).replaceAll("");
    s = MARGINWIDTH_ZERO.matcher(s).replaceAll("");
    s = stripQuotedTagAttr(s, "actionbuttonstyle", "bgcolor", "system");
    s = stripHideV3V4Tokens(s);
    s = VOLATILE_ITEM.matcher(s).replaceAll("");
    s = SCRIPT_OBJECT_ITEM.matcher(s).replaceAll("");
    s = normalizeTagWhitespace(s);
    s = GT_WS_LT.matcher(s).replaceAll("><");
    s = WS_BEFORE_CLOSE.matcher(s).replaceAll("$1");
    s =
        BINARY_PAYLOAD
            .matcher(s)
            .replaceAll(mr -> mr.group(1) + mr.group(2).replaceAll("\\s+", "") + mr.group(3));
    // Domino drops REM {DNT}; before formula body — strip first so trivial hidewhen
    // (e.g. REM+UNID="") matches the post-import UNID="" / empty shell.
    s = NONXMLCHAR.matcher(s).replaceAll("");
    s = stripFormulaDntRem(s);
    s = FORMULA_TRAILING_T_BRACE.matcher(s).replaceAll("");
    s = stripFormulaLeadingRemLines(s);
    s = FORMULA_LEADING_WS.matcher(s).replaceAll("$1");
    s = FORMULA_TRAILING_WS.matcher(s).replaceAll("$1");
    s = EMPTY_HIDEWHEN_CODE.matcher(s).replaceAll("");
    s = TRIVIAL_UNID_HIDEWHEN.matcher(s).replaceAll("");
    // Table / doclink / sectiontitle chrome before empty-pardef collapse + id remap.
    s = PARDEF_KEEP_ATTR.matcher(s).replaceAll("");
    s = TABLECOLUMN.matcher(s).replaceAll("");
    s = TABLECELL_OPEN.matcher(s).replaceAll("");
    s = TABLECELL_CLOSE.matcher(s).replaceAll("");
    s = DOCLINK_OPEN.matcher(s).replaceAll("");
    s = DOCLINK_CLOSE.matcher(s).replaceAll("");
    s = DxlScan.peelSectionTitlePardef(s);
    s = collapseEmptyPardefs(s);
    s = remapParIds(s);
    s = stripQuotedTagAttr(s, "font", "size", "9pt");
    s = FONT_SIZE_0PT.matcher(s).replaceAll("");
    s = FONT_FAMILYID_ATTR.matcher(s).replaceAll("");
    s = FONT_PITCH_ATTR.matcher(s).replaceAll("");
    s = EMPTY_FONT.matcher(s).replaceAll("");
    s = RUN_ONLY_FONT.matcher(s).replaceAll("");
    s = BACKGROUND_ANY.matcher(s).replaceAll("");
    s = CELL_BACKGROUND.matcher(s).replaceAll("");
    s = stripQuotedTagAttr(s, "outlineentry", "type", null);
    s = EMPTY_FRAMESET.matcher(s).replaceAll("<frameset$1/>");
    s = COLOR_GRAY.matcher(s).replaceAll("color=$1gray$1");
    s = COLOR_PALE_CYAN.matcher(s).replaceAll("color=$1#e0ffff$1");
    s = COLOR_DESIGNER_BLUE.matcher(s).replaceAll("color=$1#0060a0$1");
    s = COLOR_ICE_BLUE.matcher(s).replaceAll("color=$1#e0f1ff$1");
    s = AUTO_ITEMNAME.matcher(s).replaceAll("");
    s = EMPTY_FORMULA_TV.matcher(s).replaceAll("");
    s = ALIAS_VERSION.matcher(s).replaceAll("alias=$1");
    s = KIND_EDITABLE.matcher(s).replaceAll("");
    s = KIND_COMPUTED_DISPLAY.matcher(s).replaceAll(" kind=$1computedwhencomposed$1");
    s = AGENT_VOLATILE_ATTR.matcher(s).replaceAll("");
    s = DATETIME_EXPAND.matcher(s).replaceAll("");
    s = DATETIMEFORMAT_SELF.matcher(s).replaceAll("");
    s = DATETIMEFORMAT_PAIR.matcher(s).replaceAll("");
    for (String tag : OPAQUE_TAGS) {
      s =
          Pattern.compile("(?is)<" + tag + "\\b[^>]*>.*?</" + tag + ">")
              .matcher(s)
              .replaceAll("<" + tag + "/>");
      s =
          Pattern.compile("(?is)<" + tag + "\\b[^>]*/\\s*>")
              .matcher(s)
              .replaceAll("<" + tag + "/>");
    }
    s = EMPTY_COMPOSITEDATA.matcher(s).replaceAll("");
    s = EMPTY_JAVARESOURCE.matcher(s).replaceAll("");
    s = stripQuotedTagAttr(s, "keywords", "columns", "1");
    s = EMPTY_HREF_ATTR.matcher(s).replaceAll("");
    s = IMAGENAME_ATTR.matcher(s).replaceAll("");
    s = DEFAULT_TRUE_ATTR.matcher(s).replaceAll("");
    s = SHOW_IN_MENU_ATTR.matcher(s).replaceAll("");
    s = EXTATTRS_ATTR.matcher(s).replaceAll("");
    s = HTMLTITLE_ATTR.matcher(s).replaceAll("");
    s = SHOW_IN_MOBILE_SWIPE_ATTR.matcher(s).replaceAll("");
    s = BORDER_TAG.matcher(s).replaceAll("");
    s = stripSignFromFlags(s);
    s = HTMLID_ATTR.matcher(s).replaceAll("");
    s = CLIENT_DROPPED_JS.matcher(s).replaceAll("");
    s = BREAK_TAG.matcher(s).replaceAll("");
    s = unwrapReadingOrderOnlyRuns(s);
    s = EMPTY_PAR_SELF.matcher(s).replaceAll("");
    s = stripEmptyPars(s);
    s = EMPTY_RUN.matcher(s).replaceAll("");
    s = EMPTY_RAWITEM_ITEM.matcher(s).replaceAll("");
    s = EMPTY_JAVASCRIPT_CODE.matcher(s).replaceAll("");
    s = EMPTY_JAVASCRIPT.matcher(s).replaceAll("");
    s = EMPTY_LOTUSSCRIPT_CODE.matcher(s).replaceAll("");
    s = EMPTY_LOTUSSCRIPT.matcher(s).replaceAll("");
    s = EMPTY_POPUPTEXT.matcher(s).replaceAll("");
    s = WEB_JAVA_IN_JAVASCRIPT.matcher(s).replaceAll("");
    // After empty-body strippers: unify empty open/close vs self-close (actionbarstyle etc).
    s = DxlScan.collapseEmptyElementPairs(s);
    // Domino drops empty <globals/> once empty declarations lotusscript is gone.
    s = EMPTY_GLOBALS_SELF.matcher(s).replaceAll("");
    s = EMPTY_GLOBALS_PAIR.matcher(s).replaceAll("");
    s = SCHEDULE_ENDTIME_MIDNIGHT.matcher(s).replaceAll("");
    s = foldLotusScriptIdentifiers(s);
    // Soft-identity RT rewrites aliases — drop for identity (AliasCollisionFix / HideVariantFix).
    s = ANY_ALIAS_ATTR.matcher(s).replaceAll("");
    s =
        NAME_ALIAS_TRIM
            .matcher(s)
            .replaceAll(mr ->
                Matcher.quoteReplacement(
                    mr.group(1) + "=" + mr.group(2) + mr.group(3).trim() + mr.group(2)));
    // LocalDomainServers cannot be removed, so ACL re-add cannot restore source entry order.
    s = sortAclEntries(s);
    s = s.replace("\r\n", "\n").replace('\r', '\n');
    return s.trim();
  }

  private static final Pattern ACL_BLOCK = Pattern.compile("(?is)<acl\\b[^>]*>.*?</acl>");
  private static final Pattern ACL_ENTRY =
      Pattern.compile("(?is)<aclentry\\b[^>]*/>|<aclentry\\b[^>]*>.*?</aclentry>");
  private static final Pattern ACL_ENTRY_NAME =
      Pattern.compile("(?is)\\bname\\s*=\\s*(['\"])(.*?)\\1");

  /** ROUND_TRIP: ACL entries are a named set; Domino export order is not stable. */
  static String sortAclEntries(String dxl) {
    if (dxl == null || dxl.isBlank() || !dxl.toLowerCase(Locale.ROOT).contains("<acl")) {
      return dxl;
    }
    Matcher block = ACL_BLOCK.matcher(dxl);
    if (!block.find()) {
      return dxl;
    }
    String acl = block.group();
    Matcher entryMatcher = ACL_ENTRY.matcher(acl);
    List<String> entries = new ArrayList<>();
    int first = -1;
    int end = -1;
    while (entryMatcher.find()) {
      if (first < 0) {
        first = entryMatcher.start();
      }
      end = entryMatcher.end();
      entries.add(entryMatcher.group());
    }
    if (entries.size() < 2 || first < 0) {
      return dxl;
    }
    entries.sort((a, b) -> aclEntryName(a).compareToIgnoreCase(aclEntryName(b)));
    String rebuilt = acl.substring(0, first) + String.join("", entries) + acl.substring(end);
    return dxl.substring(0, block.start()) + rebuilt + dxl.substring(block.end());
  }

  private static String aclEntryName(String entry) {
    Matcher m = ACL_ENTRY_NAME.matcher(entry);
    return m.find() ? m.group(2) : "";
  }

  /** Drop {@code sign} token from {@code flags=} (file attachment seal noise). */
  private static String stripSignFromFlags(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    return rewriteQuotedAttr(
        dxl,
        "flags",
        (quote, value, attrOffset) -> {
          String[] raw = value.trim().split("\\s+");
          StringBuilder kept = new StringBuilder();
          for (String tok : raw) {
            if (tok.isEmpty() || "sign".equalsIgnoreCase(tok)) {
              continue;
            }
            if (kept.length() > 0) {
              kept.append(' ');
            }
            kept.append(tok);
          }
          return kept.length() == 0 ? "" : " flags=" + quote + kept + quote;
        });
  }

  /**
   * Unwrap {@code <run>} tags whose only attribute is {@code readingorder}. Arabic forms such as
   * iwaredir {@code UltraliteStylesheet} gain that wrap on export after import.
   */
  static String unwrapReadingOrderOnlyRuns(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    Matcher m = RUN_WITH_ATTRS.matcher(dxl);
    StringBuffer sb = new StringBuffer(dxl.length());
    while (m.find()) {
      String attrs = m.group(1) == null ? "" : m.group(1);
      if (attrs.toLowerCase(Locale.ROOT).contains("readingorder")) {
        String rest = READINGORDER_ATTR.matcher(attrs).replaceAll("").trim();
        if (rest.isEmpty()) {
          m.appendReplacement(sb, Matcher.quoteReplacement(m.group(2)));
          continue;
        }
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  /**
   * Drop injected {@code v3}/{@code v4}/{@code v4strict} tokens from every {@code hide=} value.
   * Domino also drops {@code mobile} on agents ({@code hide='web mobile'} → {@code hide='web'}).
   */
  private static String stripHideV3V4Tokens(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    return stripHideTokens(dxl, /*dropMobileOnAgents*/ true);
  }

  private static String stripHideTokens(String dxl, boolean dropMobileOnAgents) {
    return rewriteQuotedAttr(
        dxl,
        "hide",
        (quote, value, attrOffset) -> {
          boolean onAgent = dropMobileOnAgents && isInsideOpenTag(dxl, attrOffset, "agent");
          String[] raw = value.trim().split("\\s+");
          StringBuilder kept = new StringBuilder();
          for (String tok : raw) {
            if (tok.isEmpty()) {
              continue;
            }
            String lower = tok.toLowerCase(Locale.ROOT);
            if ("v3".equals(lower) || "v4".equals(lower) || "v4strict".equals(lower)) {
              continue;
            }
            if (onAgent && "mobile".equals(lower)) {
              continue;
            }
            if (kept.length() > 0) {
              kept.append(' ');
            }
            kept.append(tok);
          }
          return kept.length() == 0 ? "" : " hide=" + quote + kept + quote;
        });
  }

  /** True when {@code attrOffset} sits inside an open {@code <tagName ...>} (not a close tag). */
  private static boolean isInsideOpenTag(String dxl, int attrOffset, String tagName) {
    int lt = dxl.lastIndexOf('<', attrOffset);
    if (lt < 0 || lt + 1 >= dxl.length() || dxl.charAt(lt + 1) == '/') {
      return false;
    }
    int gt = dxl.indexOf('>', lt);
    if (gt < 0 || gt < attrOffset) {
      return false;
    }
    String open = dxl.substring(lt + 1, gt).trim();
    int end = open.length();
    for (int i = 0; i < open.length(); i++) {
      char c = open.charAt(i);
      if (c == ' ' || c == '\t' || c == '/' || c == '\n' || c == '\r') {
        end = i;
        break;
      }
    }
    return open.substring(0, end).equalsIgnoreCase(tagName);
  }

  /**
   * Domino rewrites LotusScript on import: identifier case, {@code stmt : stmt} ↔ newlines, and
   * incidental whitespace. Fold outside {@code "..."} (doubled {@code ""} escapes kept) so
   * Appendstyle ≡ AppendStyle while preserving string literal case.
   */
  private static String foldLotusScriptIdentifiers(String dxl) {
    return DxlScan.foldLotusScript(dxl, DesignDiff::normalizeLotusScriptBody);
  }

  private static String normalizeLotusScriptBody(String body) {
    StringBuilder out = new StringBuilder(body.length());
    boolean inQuote = false;
    boolean inBrace = false;
    boolean inPipe = false;
    boolean prevSpace = false;
    for (int i = 0; i < body.length(); i++) {
      char c = body.charAt(i);
      if (inQuote) {
        out.append(c);
        prevSpace = false;
        if (c == '"') {
          if (i + 1 < body.length() && body.charAt(i + 1) == '"') {
            out.append('"');
            i++;
          } else {
            inQuote = false;
          }
        }
      } else if (inPipe) {
        out.append(c);
        prevSpace = false;
        if (c == '|') {
          if (i + 1 < body.length() && body.charAt(i + 1) == '|') {
            out.append('|');
            i++;
          } else {
            inPipe = false;
          }
        }
      } else if (inBrace) {
        out.append(c);
        prevSpace = false;
        if (c == '}') {
          if (i + 1 < body.length() && body.charAt(i + 1) == '}') {
            out.append('}');
            i++;
          } else {
            inBrace = false;
          }
        }
      } else if (c == '"') {
        inQuote = true;
        out.append(c);
        prevSpace = false;
      } else if (c == '|') {
        // Vertical-bar strings (|…|) — may contain {{templates}} that are not brace-strings.
        inPipe = true;
        out.append(c);
        prevSpace = false;
      } else if (c == '{') {
        inBrace = true;
        out.append(c);
        prevSpace = false;
      } else if (c == '\'') {
        // Line comment — copy through EOL so quotes/braces inside do not hijack the scanner.
        out.append(c);
        while (i + 1 < body.length()) {
          i++;
          char c2 = body.charAt(i);
          out.append(c2);
          if (c2 == '\n' || c2 == '\r') {
            break;
          }
        }
        prevSpace = true;
      } else if (c == ':'
          && prevSpace
          && i + 1 < body.length()
          && Character.isWhitespace(body.charAt(i + 1))) {
        // Statement separator " : " ↔ newline — drop the colon; whitespace collapse handles the
        // rest.
        continue;
      } else if (Character.isWhitespace(c)) {
        if (!prevSpace) {
          out.append(' ');
          prevSpace = true;
        }
      } else {
        out.append(Character.toLowerCase(c));
        prevSpace = false;
      }
    }
    // Domino drops trailing colon on GoTo/GoSub targets, Select Case expr, and Case labels.
    String folded = LS_GOTO_LABEL_COLON.matcher(out.toString().trim()).replaceAll("$1$2$3");
    folded = LS_SELECT_CASE_COLON.matcher(folded).replaceAll("$1$2$3");
    return LS_CASE_LABEL_COLON.matcher(folded).replaceAll("$1$2$3");
  }

  /** Drop id-only {@code <pardef>} (Domino injects these) before id remap. */
  private static String collapseEmptyPardefs(String dxl) {
    java.util.LinkedHashSet<String> emptyIds = new java.util.LinkedHashSet<>();
    java.util.regex.Matcher m = EMPTY_PARDEF_SELF.matcher(dxl);
    while (m.find()) {
      emptyIds.add(m.group(2));
    }
    m = EMPTY_PARDEF_PAIR.matcher(dxl);
    while (m.find()) {
      emptyIds.add(m.group(2));
    }
    String s = dxl;
    for (String id : emptyIds) {
      String qid = Pattern.quote(id);
      s = s.replaceAll("(?i)<pardef\\s+id=(['\"])" + qid + "\\1\\s*/>", "");
      s = s.replaceAll("(?i)<pardef\\s+id=(['\"])" + qid + "\\1\\s*>\\s*</pardef>", "");
      s = s.replaceAll("(?i)(<par)\\s+def=(['\"])" + qid + "\\2", "$1");
    }
    return s;
  }

  private static String normalizeTagWhitespace(String dxl) {
    return DxlScan.normalizeTags(
        dxl,
        raw -> {
          String tag = raw.replaceAll("[\\t\\r\\n]+", " ").replaceAll(" {2,}", " ");
          tag = SELF_CLOSE_SPACE.matcher(tag).replaceAll("/>");
          tag = collapseSpaceBeforeGt(tag);
          return sortTagAttributes(tag);
        });
  }

  /**
   * Drop a quoted attribute from matching start tags. {@code requiredValue} null drops the
   * attribute for any value.
   */
  private static String stripQuotedTagAttr(
      String dxl, String tag, String attr, String requiredValue) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    String open = "<" + tag;
    StringBuilder out = new StringBuilder(dxl.length());
    int i = 0;
    while (i < dxl.length()) {
      int start = DxlScan.indexOfIgnoreCase(dxl, open, i);
      if (start < 0) {
        out.append(dxl, i, dxl.length());
        break;
      }
      int nameEnd = start + open.length();
      if (nameEnd < dxl.length()) {
        char next = dxl.charAt(nameEnd);
        if (!Character.isWhitespace(next) && next != '>' && next != '/') {
          out.append(dxl, i, nameEnd);
          i = nameEnd;
          continue;
        }
      }
      int end = dxl.indexOf('>', nameEnd);
      if (end < 0) {
        out.append(dxl, i, dxl.length());
        break;
      }
      out.append(dxl, i, start);
      out.append(dropQuotedAttr(dxl.substring(start, end + 1), attr, requiredValue));
      i = end + 1;
    }
    return out.toString();
  }

  private static String dropQuotedAttr(String tag, String attr, String requiredValue) {
    String needle = attr + "=";
    int from = 0;
    while (from < tag.length()) {
      int at = DxlScan.indexOfIgnoreCase(tag, needle, from);
      if (at < 1 || !Character.isWhitespace(tag.charAt(at - 1))) {
        if (at < 0) {
          return tag;
        }
        from = at + 1;
        continue;
      }
      int quoteAt = at + needle.length();
      if (quoteAt >= tag.length()) {
        return tag;
      }
      char quote = tag.charAt(quoteAt);
      if (quote != '\'' && quote != '"') {
        from = at + 1;
        continue;
      }
      int close = tag.indexOf(quote, quoteAt + 1);
      if (close < 0) {
        return tag;
      }
      String value = tag.substring(quoteAt + 1, close);
      if (requiredValue != null && !value.equalsIgnoreCase(requiredValue)) {
        from = close + 1;
        continue;
      }
      tag = tag.substring(0, at - 1) + tag.substring(close + 1);
      from = Math.max(0, at - 1);
    }
    return tag;
  }

  /** Drop whitespace that sits immediately before {@code >} without regex backtracking. */
  private static String collapseSpaceBeforeGt(String tag) {
    StringBuilder out = new StringBuilder(tag.length());
    int i = 0;
    while (i < tag.length()) {
      char c = tag.charAt(i);
      if (Character.isWhitespace(c)) {
        int j = i + 1;
        while (j < tag.length() && Character.isWhitespace(tag.charAt(j))) {
          j++;
        }
        if (j < tag.length() && tag.charAt(j) == '>') {
          out.append('>');
          i = j + 1;
          continue;
        }
      }
      out.append(c);
      i++;
    }
    return out.toString();
  }

  private static String sortTagAttributes(String tag) {
    if (tag.startsWith("</")
        || tag.startsWith("<?")
        || tag.startsWith("<!")
        || !tag.endsWith(">")) {
      return tag;
    }
    String inner = tag.substring(1, tag.length() - 1);
    String slash = "";
    if (inner.endsWith("/")) {
      slash = "/";
      inner = inner.substring(0, inner.length() - 1);
    }
    int i = 0;
    while (i < inner.length()) {
      char c = inner.charAt(i);
      if (Character.isWhitespace(c) || c == '/' || c == '>') {
        break;
      }
      i++;
    }
    if (i == 0) {
      return tag;
    }
    String name = inner.substring(0, i);
    String attrBlob = inner.substring(i);
    if (attrBlob.isBlank()) {
      return tag;
    }
    List<String> attrs = parseQuotedAttrs(attrBlob);
    if (attrs.size() < 2) {
      return tag;
    }
    attrs.sort(String::compareTo);
    return "<" + name + " " + String.join(" ", attrs) + slash + ">";
  }

  private static List<String> parseQuotedAttrs(String attrBlob) {
    List<String> attrs = new ArrayList<>();
    int i = 0;
    while (i < attrBlob.length()) {
      while (i < attrBlob.length() && Character.isWhitespace(attrBlob.charAt(i))) {
        i++;
      }
      if (i >= attrBlob.length()) {
        break;
      }
      int nameStart = i;
      while (i < attrBlob.length()) {
        char c = attrBlob.charAt(i);
        if (c == '=' || Character.isWhitespace(c)) {
          break;
        }
        i++;
      }
      String attrName = attrBlob.substring(nameStart, i);
      while (i < attrBlob.length() && Character.isWhitespace(attrBlob.charAt(i))) {
        i++;
      }
      if (i >= attrBlob.length() || attrBlob.charAt(i) != '=' || attrName.isEmpty()) {
        break;
      }
      i++;
      while (i < attrBlob.length() && Character.isWhitespace(attrBlob.charAt(i))) {
        i++;
      }
      if (i >= attrBlob.length()) {
        break;
      }
      char quote = attrBlob.charAt(i);
      if (quote != '\'' && quote != '"') {
        break;
      }
      int close = attrBlob.indexOf(quote, i + 1);
      if (close < 0) {
        break;
      }
      attrs.add(attrName + "=" + quote + attrBlob.substring(i + 1, close) + quote);
      i = close + 1;
    }
    return attrs;
  }

  @FunctionalInterface
  private interface QuotedAttrRewrite {
    String apply(char quote, String value, int attrOffset);
  }

  private static String rewriteQuotedAttr(String dxl, String attr, QuotedAttrRewrite rewrite) {
    String needle = attr + "=";
    StringBuilder out = new StringBuilder(dxl.length());
    int i = 0;
    while (i < dxl.length()) {
      int at = DxlScan.indexOfIgnoreCase(dxl, needle, i);
      if (at < 1 || !Character.isWhitespace(dxl.charAt(at - 1))) {
        if (at < 0) {
          out.append(dxl, i, dxl.length());
          break;
        }
        out.append(dxl, i, at + 1);
        i = at + 1;
        continue;
      }
      int quoteAt = at + needle.length();
      if (quoteAt >= dxl.length()) {
        out.append(dxl, i, dxl.length());
        break;
      }
      char quote = dxl.charAt(quoteAt);
      if (quote != '\'' && quote != '"') {
        out.append(dxl, i, at + 1);
        i = at + 1;
        continue;
      }
      int close = dxl.indexOf(quote, quoteAt + 1);
      if (close < 0) {
        out.append(dxl, i, dxl.length());
        break;
      }
      out.append(dxl, i, at - 1);
      out.append(rewrite.apply(quote, dxl.substring(quoteAt + 1, close), at));
      i = close + 1;
    }
    return out.toString();
  }

  private static String remapParIds(String dxl) {
    Map<String, String> idMap = new LinkedHashMap<>();
    int next = 1;
    java.util.regex.Matcher find = PARDEF_ID.matcher(dxl);
    while (find.find()) {
      String raw = find.group(2);
      if (!idMap.containsKey(raw)) {
        idMap.put(raw, Integer.toString(next++));
      }
    }
    if (idMap.isEmpty()) {
      return dxl;
    }
    String s = remapAttrValues(dxl, PARDEF_ID_ATTR, idMap);
    s = remapAttrValues(s, PAR_DEF_ATTR, idMap);
    return remapAttrValues(s, ANY_PARDEF_ATTR, idMap);
  }

  private static String remapAttrValues(String text, Pattern pattern, Map<String, String> idMap) {
    StringBuilder out = new StringBuilder(text.length());
    java.util.regex.Matcher m = pattern.matcher(text);
    int pos = 0;
    while (m.find()) {
      out.append(text, pos, m.start());
      String raw = m.group(3);
      String mapped = idMap.getOrDefault(raw, raw);
      out.append(m.group(1)).append(m.group(2)).append(mapped).append(m.group(2));
      pos = m.end();
    }
    out.append(text, pos, text.length());
    return out.toString();
  }

  /** Myers line diff hunks, or null when input is too large. */
  static JsonArray lineHunks(String left, String right) {
    List<String> a = lines(left);
    List<String> b = lines(right);
    if (a.size() > MAX_LINES || b.size() > MAX_LINES) {
      return null;
    }
    int[][] lcs = new int[a.size() + 1][b.size() + 1];
    for (int i = a.size() - 1; i >= 0; i--) {
      for (int j = b.size() - 1; j >= 0; j--) {
        if (a.get(i).equals(b.get(j))) {
          lcs[i][j] = lcs[i + 1][j + 1] + 1;
        } else {
          lcs[i][j] = Math.max(lcs[i + 1][j], lcs[i][j + 1]);
        }
      }
    }
    List<String> ops = new ArrayList<>();
    List<String> texts = new ArrayList<>();
    int i = 0;
    int j = 0;
    while (i < a.size() && j < b.size()) {
      if (a.get(i).equals(b.get(j))) {
        ops.add(" ");
        texts.add(a.get(i));
        i++;
        j++;
      } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
        ops.add("-");
        texts.add(a.get(i));
        i++;
      } else {
        ops.add("+");
        texts.add(b.get(j));
        j++;
      }
    }
    while (i < a.size()) {
      ops.add("-");
      texts.add(a.get(i++));
    }
    while (j < b.size()) {
      ops.add("+");
      texts.add(b.get(j++));
    }
    return packHunks(ops, texts);
  }

  private static JsonArray packHunks(List<String> ops, List<String> texts) {
    JsonArray hunks = new JsonArray();
    int n = ops.size();
    int idx = 0;
    while (idx < n) {
      while (idx < n && " ".equals(ops.get(idx))) {
        idx++;
      }
      if (idx >= n) {
        break;
      }
      int changeStart = idx;
      while (idx < n && !" ".equals(ops.get(idx))) {
        idx++;
      }
      int changeEnd = idx;
      int from = Math.max(0, changeStart - HUNK_CONTEXT);
      int to = Math.min(n, changeEnd + HUNK_CONTEXT);
      JsonArray lines = new JsonArray();
      for (int k = from; k < to; k++) {
        lines.add(
            new JsonObject()
                .put("op", ops.get(k).trim().isEmpty() ? " " : ops.get(k))
                .put("text", texts.get(k)));
      }
      hunks.add(new JsonObject().put("start", from + 1).put("end", to).put("lines", lines));
    }
    return hunks;
  }

  private static Side resolveSide(Database db, JsonObject incoming, String key, boolean required)
      throws Exception {
    JsonObject side = incoming.getJsonObject(key);
    if (side == null) {
      // Flat POST: left via type/name, right via dxl or toName
      if ("left".equals(key)) {
        String type = incoming.getString("type");
        String name = RequestParams.optionalName(incoming);
        if (type != null && name != null) {
          return loadNamed(db, type, name);
        }
      }
      if ("right".equals(key)) {
        String dxl = incoming.getString("dxl");
        if (dxl != null) {
          return sideFromDxl(dxl, incoming.getString("type"), null);
        }
        String toName = incoming.getString("toName");
        if (toName != null && !toName.isBlank()) {
          String type = incoming.getString("toType");
          if (type == null || type.isBlank()) {
            type = incoming.getString("type");
          }
          return loadNamed(db, type, toName);
        }
      }
      if (required) {
        throw new KeepExceptionWrongDataRequest(key + " is required");
      }
      throw new KeepExceptionWrongDataRequest(key + " is required");
    }
    String dxl = side.getString("dxl");
    if (dxl != null) {
      return sideFromDxl(dxl, side.getString("type"), side.getString("name"));
    }
    String type = side.getString("type");
    String name = side.getString("name");
    if (type == null || name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest(key + " needs type+name or dxl");
    }
    return loadNamed(db, type, name);
  }

  private static Side loadNamed(Database db, String type, String name) throws Exception {
    String t = DesignBulkTypes.normalize(type);
    if (!DesignBulkTypes.isKnown(t) || "acl".equals(t)) {
      throw new KeepExceptionWrongDataRequest("Unsupported type: " + type);
    }
    String n = name.trim();
    String dxl =
        DesignElementLookup.exportDxl(db, t, n)
            .orElseThrow(() ->
                new KeepExceptionNotFound(DesignElementLookup.typeLabel(t) + " not found: " + n));
    return new Side(t, n, dxl, "note");
  }

  private static Side sideFromDxl(String dxl, String typeHint, String nameHint) {
    String type = typeHint;
    if (type == null || type.isBlank()) {
      String root = DesignDxl.rootLocalName(dxl);
      type = root == null ? "designnote" : root.toLowerCase(Locale.ROOT);
      // map common roots
      type =
          switch (type) {
            case "imageresource" -> "image";
            case "scriptlibrary" -> "scriptlibrary";
            case "sharedfield" -> "sharedfield";
            case "sharedcolumn" -> "sharedcolumn";
            case "fileresource" -> "fileresource";
            case "appletresource" -> "applet";
            default -> type;
          };
    } else {
      type = DesignBulkTypes.normalize(type);
    }
    String name = nameHint;
    if (name == null || name.isBlank()) {
      name = DesignDxl.designName(dxl);
    }
    return new Side(type, name, dxl, "dxl");
  }

  private static JsonObject sideMeta(Side side) {
    JsonObject out = new JsonObject().put("source", side.source);
    if (side.type != null) {
      out.put("type", side.type);
    }
    if (side.name != null) {
      out.put("name", side.name);
    }
    return out;
  }

  private static Map<String, JsonObject> indexBy(JsonArray rows, String key) {
    Map<String, JsonObject> out = new LinkedHashMap<>();
    if (rows == null) {
      return out;
    }
    for (int i = 0; i < rows.size(); i++) {
      JsonObject row = rows.getJsonObject(i);
      String k = row.getString(key);
      if (k == null || k.isBlank()) {
        k = "#" + i;
      }
      out.put(k, row);
    }
    return out;
  }

  private static void appendMapChanges(
      JsonArray changes,
      String path,
      String keyName,
      Map<String, JsonObject> left,
      Map<String, JsonObject> right) {
    Map<String, Boolean> seen = new HashMap<>();
    for (Map.Entry<String, JsonObject> e : left.entrySet()) {
      seen.put(e.getKey(), true);
      JsonObject r = right.get(e.getKey());
      if (r == null) {
        changes.add(
            new JsonObject()
                .put("path", path)
                .put("op", "remove")
                .put(keyName, e.getKey())
                .put("left", e.getValue()));
      } else if (!e.getValue().encode().equals(r.encode())) {
        changes.add(
            new JsonObject()
                .put("path", path)
                .put("op", "replace")
                .put(keyName, e.getKey())
                .put("left", e.getValue())
                .put("right", r));
      }
    }
    for (Map.Entry<String, JsonObject> e : right.entrySet()) {
      if (seen.containsKey(e.getKey())) {
        continue;
      }
      changes.add(
          new JsonObject()
              .put("path", path)
              .put("op", "add")
              .put(keyName, e.getKey())
              .put("right", e.getValue()));
    }
  }

  private static String op(String left, String right) {
    if (left == null || left.isBlank()) {
      return "add";
    }
    if (right == null || right.isBlank()) {
      return "remove";
    }
    return "replace";
  }

  private static boolean eq(String a, String b) {
    if (a == null || a.isBlank()) {
      return b == null || b.isBlank();
    }
    return a.equals(b);
  }

  private static List<String> lines(String text) {
    if (text == null || text.isEmpty()) {
      return List.of();
    }
    String[] parts = text.split("\n", -1);
    List<String> out = new ArrayList<>(parts.length);
    for (String p : parts) {
      out.add(p);
    }
    return out;
  }

  private static int lineCount(String text) {
    if (text == null || text.isEmpty()) {
      return 0;
    }
    int n = 1;
    for (int i = 0; i < text.length(); i++) {
      if (text.charAt(i) == '\n') {
        n++;
      }
    }
    return n;
  }

  static final class Side {
    final String type;
    final String name;
    final String dxl;
    final String source;

    Side(String type, String name, String dxl, String source) {
      this.type = type;
      this.name = name;
      this.dxl = dxl == null ? "" : dxl;
      this.source = source;
    }
  }

  static String stripFormulaDntRem(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int rem = DxlScan.indexOfIgnoreCase(dxl, "REM", pos);
      if (rem < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      out.append(dxl, pos, rem);
      int i = DxlScan.skipWs(dxl, rem + 3);
      if (i >= dxl.length() || dxl.charAt(i) != '{') {
        out.append(dxl, rem, rem + 3);
        pos = rem + 3;
        continue;
      }
      int end = formulaDntEnd(dxl, i);
      if (end < 0) {
        out.append(dxl, rem, rem + 3);
        pos = rem + 3;
        continue;
      }
      pos = end;
    }
    return out.toString();
  }

  private static int formulaDntEnd(String dxl, int openBrace) {
    boolean sawDnt = false;
    int i = openBrace + 1;
    while (i < dxl.length()) {
      char c = dxl.charAt(i);
      if (c == '<') {
        int gt = DxlScan.tagEnd(dxl, i);
        if (gt < 0) {
          return -1;
        }
        i = gt + 1;
        continue;
      }
      if (c == '}') {
        int after = DxlScan.skipWs(dxl, i + 1);
        if (sawDnt && after < dxl.length() && dxl.charAt(after) == ';') {
          return DxlScan.skipWs(dxl, after + 1);
        }
        return -1;
      }
      if (!sawDnt && isDntWord(dxl, i)) {
        sawDnt = true;
        i += 3;
        continue;
      }
      i++;
    }
    return -1;
  }

  private static boolean isDntWord(String dxl, int i) {
    if (i + 3 > dxl.length() || !dxl.regionMatches(true, i, "DNT", 0, 3)) {
      return false;
    }
    if (i > 0 && isWordChar(dxl.charAt(i - 1))) {
      return false;
    }
    return i + 3 == dxl.length() || !isWordChar(dxl.charAt(i + 3));
  }

  private static boolean isWordChar(char c) {
    return Character.isLetterOrDigit(c) || c == '_';
  }

  static String stripFormulaLeadingRemLines(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int formula = DxlScan.indexOfIgnoreCase(dxl, "<formula>", pos);
      if (formula < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      int after = formula + "<formula>".length();
      out.append(dxl, pos, after);
      int i = after;
      while (i < dxl.length()) {
        int line = i;
        while (line < dxl.length() && (dxl.charAt(line) == ' ' || dxl.charAt(line) == '\t')) {
          line++;
        }
        if (line + 3 > dxl.length() || !dxl.regionMatches(true, line, "REM", 0, 3)) {
          break;
        }
        int afterRem = line + 3;
        if (afterRem < dxl.length() && isWordChar(dxl.charAt(afterRem))) {
          break;
        }
        int nl = dxl.indexOf('\n', afterRem);
        if (nl < 0) {
          break;
        }
        i = nl + 1;
      }
      pos = i;
    }
    return out.toString();
  }

  static String stripEmptyPars(String dxl) {
    if (dxl == null || dxl.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (pos < dxl.length()) {
      int lt = DxlScan.indexOfIgnoreCase(dxl, "<par", pos);
      if (lt < 0) {
        out.append(dxl, pos, dxl.length());
        break;
      }
      if (lt + 4 < dxl.length()) {
        char next = dxl.charAt(lt + 4);
        if (Character.isLetterOrDigit(next)) {
          out.append(dxl, pos, lt + 4);
          pos = lt + 4;
          continue;
        }
      }
      out.append(dxl, pos, lt);
      int gt = DxlScan.tagEnd(dxl, lt);
      if (gt < 0 || DxlScan.selfClosing(dxl.substring(lt, gt + 1))) {
        out.append(dxl, lt, gt < 0 ? dxl.length() : gt + 1);
        if (gt < 0) {
          break;
        }
        pos = gt + 1;
        continue;
      }
      int i = DxlScan.skipWs(dxl, gt + 1);
      if (i + 4 <= dxl.length()
          && dxl.regionMatches(true, i, "<run", 0, 4)
          && (i + 4 == dxl.length() || !Character.isLetterOrDigit(dxl.charAt(i + 4)))) {
        int runGt = DxlScan.tagEnd(dxl, i);
        if (runGt > 0 && !DxlScan.selfClosing(dxl.substring(i, runGt + 1))) {
          int afterRun = DxlScan.skipWs(dxl, runGt + 1);
          if (afterRun + 6 <= dxl.length() && dxl.regionMatches(true, afterRun, "</run>", 0, 6)) {
            i = DxlScan.skipWs(dxl, afterRun + 6);
          }
        }
      }
      if (i + 6 <= dxl.length() && dxl.regionMatches(true, i, "</par>", 0, 6)) {
        pos = i + 6;
        continue;
      }
      out.append(dxl, lt, gt + 1);
      pos = gt + 1;
    }
    return out.toString();
  }
}
