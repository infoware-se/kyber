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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compare two design DXL documents into structured changes (fields/columns) plus line hunks. Used
 * by {@code GET|POST /diff}.
 */
final class DesignDiff {

  private static final int MAX_LINES = 2000;
  private static final int HUNK_CONTEXT = 2;
  /**
   * Strip list aligned with OpenNTF Swiper {@code DXLClean.xsl} + HCL CompareDBs export options
   * (sign bit, fromtemplate, signatures/UNIDs). Keep in sync with {@code tools/Normalize-Dxl.ps1}.
   */
  private static final Pattern VOLATILE_ATTR =
      Pattern.compile(
          "(?i)\\s+(?:noteid|unid|replicaid|sequence|updatedby|wassignedby|lastmodified|"
              + "lastaccessed|created|modified|revision|designerversion|fromtemplate|"
              + "templatemodifiedtime|database|adminserver|noquery|path|formatnoteid|codepath|"
              + "maintenanceversion|version|sign|summary|prevtype|nexttype|afterparcount|"
              + "aftercontainercount|afterbegincount|rightmargin|repeat|controlbgcolor|"
              + "headerbgcolor|marginbgcolor|dbid|percentused|numberofdocuments|diskspace|"
              + "odsversion)=(['\"])[^'\"]*\\1");
  /** Domino injects {@code leftmargin='0'} on tables when source omitted it. */
  private static final Pattern LEFTMARGIN_ZERO =
      Pattern.compile("(?i)\\s+leftmargin=(['\"])0(?:\\.0+)?(?:in|px)?\\1");
  /**
   * Domino injects default {@code false}/zero view(folder) chrome attrs when source omitted
   * them.
   */
  private static final Pattern VIEW_DEFAULT_FALSE =
      Pattern.compile(
          "(?i)\\s+(?:allowcustomizations|allownewdocuments|boldunreadrows|evaluateactions|"
              + "hidemarginborder)=(['\"])false\\1");
  private static final Pattern MARGINWIDTH_ZERO =
      Pattern.compile("(?i)\\s+marginwidth=(['\"])0(?:\\.0+)?(?:px|in)?\\1");
  /** Domino injects {@code bgcolor='system'} on empty {@code <actionbuttonstyle/>}. */
  private static final Pattern ACTIONBUTTONSTYLE_BGCOLOR_SYSTEM =
      Pattern.compile(
          "(?i)(<actionbuttonstyle\\b[^>]*?)\\s+bgcolor=(['\"])system\\2");
  /** Domino injects Notes v3/v4-strict hide on sharedactions (and similar) roots. */
  private static final Pattern HIDE_V3_V4STRICT =
      Pattern.compile("(?i)\\s+hide=(['\"])v3\\s+v4strict\\1");
  private static final Pattern EMPTY_JAVASCRIPT_CODE =
      Pattern.compile("(?is)<code\\b[^>]*>\\s*<javascript\\b[^>]*>\\s*</javascript>\\s*</code>");
  private static final Pattern EMPTY_JAVASCRIPT =
      Pattern.compile("(?is)<javascript\\b[^>]*>\\s*</javascript>");
  /**
   * Domino drops web {@code <javascript>} that is actually Java (e.g. Check Syntax button on
   * {@code ($Replication)}). Not round-trippable — strip for identity.
   */
  private static final Pattern WEB_JAVA_IN_JAVASCRIPT =
      Pattern.compile(
          "(?is)<code\\b[^>]*\\bfor=(['\"])web\\1[^>]*>\\s*<javascript\\b[^>]*>"
              + "\\s*import\\s+java\\b.*?</javascript>\\s*</code>");
  /** Domino may inject an extra empty {@code <compositedata/>} after import. */
  private static final Pattern CONSECUTIVE_EMPTY_COMPOSITEDATA =
      Pattern.compile("(?:<compositedata\\s*/>){2,}", Pattern.CASE_INSENSITIVE);
  private static final Pattern ANY_ALIAS_ATTR =
      Pattern.compile("\\s+alias=(['\"])[^'\"]*\\1", Pattern.CASE_INSENSITIVE);
  private static final Pattern DOCTYPE =
      Pattern.compile("<!DOCTYPE[^>]*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern OPEN_TAG =
      Pattern.compile("(?is)<([a-z0-9]+)\\b([^>]*?)>");
  private static final Pattern ALIAS_ATTR =
      Pattern.compile("(?i)\\balias=(['\"])([^'\"]*)\\1");
  private static final Pattern NAME_ATTR =
      Pattern.compile("(?i)\\bname=(['\"])([^'\"]*)\\1");
  private static final Pattern NAME_ALIAS_TRIM =
      Pattern.compile("(?i)\\b(name|alias)=(['\"])\\s*(.*?)\\s*\\2");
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
  private static final Pattern VOLATILE_ITEM =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])(?:\\$DesignerBuild|\\$\\$ScriptName|\\$UpdatedBy|"
              + "\\$Revisions|\\$DesignerVersion|\\$TemplateServerName|\\$ScriptLib_error|"
              + "\\$FileModDT|\\$EditFilePath)\\1[^>]*(?:/>|>.*?</item>)");
  /** Swiper: {@code $Field_O} script-object items (not source). */
  private static final Pattern SCRIPT_OBJECT_ITEM =
      Pattern.compile("(?is)<item\\s+name=(['\"])\\$[^'\"]*_O\\1[^>]*(?:/>|>.*?</item>)");
  private static final Pattern EMPTY_PAR_SELF =
      Pattern.compile("(?is)<par\\b[^>]*/\\s*>");
  private static final Pattern EMPTY_PAR =
      Pattern.compile("(?is)<par\\b[^>]*>\\s*(?:<run\\b[^>]*>\\s*</run>)?\\s*</par>");
  private static final Pattern EMPTY_RUN = Pattern.compile("(?is)<run\\b[^>]*>\\s*</run>");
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
  private static final Pattern ANY_TAG = Pattern.compile("<[^<>]+>");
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
  private static final Pattern FONT_SIZE_9PT =
      Pattern.compile("(?i)(<font\\b[^>]*?)\\s+size=(['\"])9pt\\2");
  private static final Pattern EMPTY_FONT = Pattern.compile("(?is)<font\\s*/>");
  private static final Pattern BACKGROUND_ANY =
      Pattern.compile("(?is)<background\\b[^>]*/\\s*>");
  private static final Pattern CELL_BACKGROUND =
      Pattern.compile("(?is)<cellbackground\\b[^>]*(?:/>|>\\s*</cellbackground>)");
  private static final Pattern OUTLINE_TYPE =
      Pattern.compile("(?i)(<outlineentry\\b[^>]*?)\\s+type=(['\"])[^'\"]*\\2");
  /**
   * Domino drops {@code REM \{DNT Begin/End\};} from formulas. Must not use {@code [^\\n]*} after
   * whitespace collapse — that would eat the rest of a single-line DXL document.
   */
  private static final Pattern FORMULA_DNT_REM =
      Pattern.compile("(?i)REM\\s*\\{DNT\\s+(?:Begin|End)\\}\\s*;\\s*");
  /** Leading REM-only lines inside formulas (requires newline — safe after collapse). */
  private static final Pattern FORMULA_LEADING_REM_LINES =
      Pattern.compile("(?is)(?<=<formula>)(?:[ \\t]*REM\\b[^\\n]*\\n)+");
  private static final Pattern FORMULA_LEADING_WS =
      Pattern.compile("(?is)(<formula\\b[^>]*>)\\s+");
  private static final Pattern FORMULA_TRAILING_WS =
      Pattern.compile("(?is)\\s+(</formula>)");
  private static final Pattern EMPTY_FRAMESET =
      Pattern.compile("(?is)<frameset(\\b[^>]*)>\\s*</frameset>");
  private static final Pattern COLOR_GRAY =
      Pattern.compile("color=(['\"])(?:gray|#80807[fF])\\1");
  /** Domino remaps designer pale-cyan button text {@code #d0fff7} → {@code #e0ffff}. */
  private static final Pattern COLOR_PALE_CYAN =
      Pattern.compile("(?i)color=(['\"])#d0fff7\\1");
  private static final Pattern EMPTY_LOTUSSCRIPT_CODE =
      Pattern.compile(
          "(?is)<code\\b[^>]*>\\s*<lotusscript\\b[^>]*(?:/>|>\\s*</lotusscript>)\\s*</code>");
  private static final Pattern EMPTY_LOTUSSCRIPT =
      Pattern.compile("(?is)<lotusscript\\b[^>]*(?:/>|>\\s*</lotusscript>)");
  private static final Pattern EMPTY_POPUPTEXT =
      Pattern.compile("(?is)<popuptext\\s*/>");
  private static final Pattern AUTO_ITEMNAME =
      Pattern.compile("\\s+itemname=(['\"])\\$\\d+\\1");
  private static final Pattern EMPTY_FORMULA_TV =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$FormulaTV\\1[^>]*(?:/>|>\\s*(?:<text\\s*/>|<text>\\s*</text>)?\\s*</item>)");
  private static final Pattern ALIAS_VERSION =
      Pattern.compile("alias=(['\"])(?:\\d+\\.\\d+\\|)+");
  private static final Pattern KIND_EDITABLE =
      Pattern.compile("\\s+kind=(['\"])editable\\1");
  private static final Pattern DATETIME_EXPAND =
      Pattern.compile(
          "(?i)\\s+(?:dateformat|dateseparator1|dateseparator2|dateseparator3|timeseparator|"
              + "fourdigityearfor21stcentury|calendar|dayformat|monthformat|yearformat|"
              + "weekdayformat|preference)=(['\"])[^'\"]*\\1");
  private static final String[] OPAQUE_TAGS = {"compositedata", "rawitemdata"};
  private static final Pattern TAG_PARSE =
      Pattern.compile("^<([^\\s/>]+)(\\s+.*?)?(/?)>$");
  private static final Pattern ATTR_PARSE =
      Pattern.compile("([\\w:.-]+)\\s*=\\s*(['\"])(.*?)\\2");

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
  static JsonObject diffNamed(
      Database db, String type, String name, String toType, String toName) throws Exception {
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

  /** Package-visible for unit tests. */
  static JsonObject compare(Side left, Side right) {
    String leftNorm = normalizeForDiff(left.dxl);
    String rightNorm = normalizeForDiff(right.dxl);
    JsonObject out =
        new JsonObject()
            .put("identical", leftNorm.equals(rightNorm))
            .put("left", sideMeta(left))
            .put("right", sideMeta(right));
    JsonArray changes = new JsonArray();

    String leftType = left.type == null ? "" : DesignBulkTypes.normalize(left.type);
    String rightType = right.type == null ? "" : DesignBulkTypes.normalize(right.type);
    if (leftType.equals(rightType)
        && ("form".equals(leftType) || "subform".equals(leftType))) {
      appendMapChanges(
          changes,
          "fields",
          "name",
          indexBy(DesignStructure.fieldsFromDxl(left.dxl), "name"),
          indexBy(DesignStructure.fieldsFromDxl(right.dxl), "name"));
    }
    if (leftType.equals(rightType)
        && ("view".equals(leftType) || "folder".equals(leftType))) {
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
   * Strip Domino rewrite noise so export→import→export compares design payload, not identity /
   * timestamps / signer metadata. Keep in sync with {@code tools/Normalize-Dxl.ps1}. HCL JNX has no
   * normalize-for-diff API — strip list is Kyber's, informed by Swiper + CompareDBs.
   */
  static String normalizeForDiff(String dxl) {
    if (dxl == null) {
      return "";
    }
    String s = XML_DECL.matcher(dxl).replaceAll("");
    s = DOCTYPE.matcher(s).replaceAll("");
    s = VOLATILE_ATTR.matcher(s).replaceAll("");
    s = LEFTMARGIN_ZERO.matcher(s).replaceAll("");
    s = VIEW_DEFAULT_FALSE.matcher(s).replaceAll("");
    s = MARGINWIDTH_ZERO.matcher(s).replaceAll("");
    s = ACTIONBUTTONSTYLE_BGCOLOR_SYSTEM.matcher(s).replaceAll("$1");
    s = HIDE_V3_V4STRICT.matcher(s).replaceAll("");
    for (String tag : VOLATILE_TAGS) {
      s =
          Pattern.compile("(?is)<" + tag + "\\b[^>]*>.*?</" + tag + ">")
              .matcher(s)
              .replaceAll("");
      s = Pattern.compile("(?is)<" + tag + "\\b[^>]*/\\s*>").matcher(s).replaceAll("");
    }
    s = VOLATILE_ITEM.matcher(s).replaceAll("");
    s = SCRIPT_OBJECT_ITEM.matcher(s).replaceAll("");
    s = normalizeTagWhitespace(s);
    s = GT_WS_LT.matcher(s).replaceAll("><");
    s = WS_BEFORE_CLOSE.matcher(s).replaceAll("$1");
    s =
        BINARY_PAYLOAD
            .matcher(s)
            .replaceAll(
                mr -> mr.group(1) + mr.group(2).replaceAll("\\s+", "") + mr.group(3));
    s = collapseEmptyPardefs(s);
    s = remapParIds(s);
    s = FONT_SIZE_9PT.matcher(s).replaceAll("$1");
    s = EMPTY_FONT.matcher(s).replaceAll("");
    s = BACKGROUND_ANY.matcher(s).replaceAll("");
    s = CELL_BACKGROUND.matcher(s).replaceAll("");
    s = OUTLINE_TYPE.matcher(s).replaceAll("$1");
    s = FORMULA_DNT_REM.matcher(s).replaceAll("");
    s = FORMULA_LEADING_REM_LINES.matcher(s).replaceAll("");
    s = FORMULA_LEADING_WS.matcher(s).replaceAll("$1");
    s = FORMULA_TRAILING_WS.matcher(s).replaceAll("$1");
    s = EMPTY_FRAMESET.matcher(s).replaceAll("<frameset$1/>");
    s = COLOR_GRAY.matcher(s).replaceAll("color=$1gray$1");
    s = COLOR_PALE_CYAN.matcher(s).replaceAll("color=$1#e0ffff$1");
    s = AUTO_ITEMNAME.matcher(s).replaceAll("");
    s = EMPTY_FORMULA_TV.matcher(s).replaceAll("");
    s = ALIAS_VERSION.matcher(s).replaceAll("alias=$1");
    s = KIND_EDITABLE.matcher(s).replaceAll("");
    s = DATETIME_EXPAND.matcher(s).replaceAll("");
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
    s = CONSECUTIVE_EMPTY_COMPOSITEDATA.matcher(s).replaceAll("<compositedata/>");
    s = EMPTY_PAR_SELF.matcher(s).replaceAll("");
    s = EMPTY_PAR.matcher(s).replaceAll("");
    s = EMPTY_RUN.matcher(s).replaceAll("");
    s = EMPTY_RAWITEM_ITEM.matcher(s).replaceAll("");
    s = EMPTY_JAVASCRIPT_CODE.matcher(s).replaceAll("");
    s = EMPTY_JAVASCRIPT.matcher(s).replaceAll("");
    s = EMPTY_LOTUSSCRIPT_CODE.matcher(s).replaceAll("");
    s = EMPTY_LOTUSSCRIPT.matcher(s).replaceAll("");
    s = EMPTY_POPUPTEXT.matcher(s).replaceAll("");
    s = WEB_JAVA_IN_JAVASCRIPT.matcher(s).replaceAll("");
    // Soft-identity RT rewrites aliases — drop for identity (AliasCollisionFix / HideVariantFix).
    s = ANY_ALIAS_ATTR.matcher(s).replaceAll("");
    s =
        NAME_ALIAS_TRIM
            .matcher(s)
            .replaceAll(
                mr ->
                    Matcher.quoteReplacement(
                        mr.group(1) + "=" + mr.group(2) + mr.group(3).trim() + mr.group(2)));
    s = s.replace("\r\n", "\n").replace('\r', '\n');
    return s.trim();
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

  /**
   * Drop alias tokens equal to {@code name}; remove the attr when nothing remains (HideVariantFix /
   * AliasCollisionFix rewrite aliases on RT).
   */
  private static String stripRedundantAliasEqName(String dxl) {
    java.util.regex.Matcher m = OPEN_TAG.matcher(dxl);
    StringBuilder out = new StringBuilder(dxl.length());
    int pos = 0;
    while (m.find()) {
      out.append(dxl, pos, m.start());
      String tag = m.group(1);
      String attrs = m.group(2);
      java.util.regex.Matcher am = ALIAS_ATTR.matcher(attrs);
      java.util.regex.Matcher nm = NAME_ATTR.matcher(attrs);
      if (am.find() && nm.find()) {
        String q = am.group(1);
        String name = nm.group(2).trim();
        String nameLower = name.toLowerCase(Locale.ROOT);
        List<String> kept = new ArrayList<>();
        for (String token : am.group(2).split("\\|")) {
          String t = token.trim();
          if (!t.isEmpty() && !t.toLowerCase(Locale.ROOT).equals(nameLower)) {
            kept.add(t);
          }
        }
        if (kept.isEmpty()) {
          attrs = attrs.replaceAll("(?i)\\s+alias=(['\"])[^'\"]*\\1", "");
        } else {
          String joined = String.join("|", kept);
          attrs =
              ALIAS_ATTR
                  .matcher(attrs)
                  .replaceFirst("alias=" + q + Matcher.quoteReplacement(joined) + q);
        }
        out.append('<').append(tag).append(attrs).append('>');
        pos = m.end();
        continue;
      }
      out.append(m.group());
      pos = m.end();
    }
    out.append(dxl, pos, dxl.length());
    return out.toString();
  }

  private static String normalizeTagWhitespace(String dxl) {
    StringBuilder out = new StringBuilder(dxl.length());
    java.util.regex.Matcher m = ANY_TAG.matcher(dxl);
    int pos = 0;
    while (m.find()) {
      out.append(dxl, pos, m.start());
      String tag = m.group().replaceAll("[\\t\\r\\n]+", " ").replaceAll(" {2,}", " ");
      tag = SELF_CLOSE_SPACE.matcher(tag).replaceAll("/>");
      tag = tag.replaceAll("\\s+>", ">");
      out.append(sortTagAttributes(tag));
      pos = m.end();
    }
    out.append(dxl, pos, dxl.length());
    return out.toString();
  }

  private static String sortTagAttributes(String tag) {
    if (tag.startsWith("</") || tag.startsWith("<?") || tag.startsWith("<!")) {
      return tag;
    }
    java.util.regex.Matcher tm = TAG_PARSE.matcher(tag);
    if (!tm.matches()) {
      return tag;
    }
    String name = tm.group(1);
    String attrBlob = tm.group(2);
    String slash = tm.group(3) == null ? "" : tm.group(3);
    if (attrBlob == null || attrBlob.isBlank()) {
      return tag;
    }
    List<String> attrs = new ArrayList<>();
    java.util.regex.Matcher am = ATTR_PARSE.matcher(attrBlob);
    while (am.find()) {
      attrs.add(am.group(1) + "=" + am.group(2) + am.group(3) + am.group(2));
    }
    if (attrs.size() < 2) {
      return tag;
    }
    attrs.sort(String::compareTo);
    return "<" + name + " " + String.join(" ", attrs) + slash + ">";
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

  private static String remapAttrValues(
      String text, Pattern pattern, Map<String, String> idMap) {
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
        lines.add(new JsonObject().put("op", ops.get(k).trim().isEmpty() ? " " : ops.get(k)).put("text", texts.get(k)));
      }
      hunks.add(
          new JsonObject()
              .put("start", from + 1)
              .put("end", to)
              .put("lines", lines));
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
            .orElseThrow(
                () ->
                    new KeepExceptionNotFound(
                        DesignElementLookup.typeLabel(t) + " not found: " + n));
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
}
