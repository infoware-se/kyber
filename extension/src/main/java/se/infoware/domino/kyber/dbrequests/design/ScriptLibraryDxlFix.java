package se.infoware.domino.kyber.dbrequests.design;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Designer stores LotusScript classes in the {@code declarations} event. A class written as its
 * own {@code <code event>} named after the first method stays outside {@code declarations}.
 * Opening the note in Designer then moves the class, and a class left outside {@code
 * declarations} can fail Designer compile. Move those class blocks into {@code declarations}
 * before DXL import.
 *
 * <p>Designer also rewrites a note whose user events are Functions followed by Subs: it stores
 * the Subs first, then the Functions, keeping relative order inside each group. Interleaved
 * Designer-saved notes stay as written. Built-in form and agent events stay in place.
 *
 * <p>The same layout is used by script libraries, agents, forms, subforms, pages, views, folders,
 * and database script.
 */
final class ScriptLibraryDxlFix {

  private static final Pattern CODE_BLOCK =
      Pattern.compile("(?is)<code\\b([^>]*)>(.*?)</code\\s*>");
  private static final Pattern EVENT_ATTR =
      Pattern.compile("(?is)\\bevent\\s*=\\s*(['\"])(.*?)\\1");
  private static final Pattern LOTUSSCRIPT =
      Pattern.compile("(?is)(<lotusscript\\b[^>]*>)(.*?)(</lotusscript\\s*>)");
  private static final Pattern CLASS_START =
      Pattern.compile("(?i)^\\s*(?:(?:Public|Private)\\s+)?Class\\s+[A-Za-z_][A-Za-z0-9_]*\\b");
  private static final Pattern END_CLASS = Pattern.compile("(?i)^\\s*End\\s+Class\\b");
  private static final Pattern ROUTINE_SUB =
      Pattern.compile("(?i)^(?:(?:Public|Private)\\s+)?Sub\\s+[A-Za-z_]");
  private static final Pattern ROUTINE_FUNCTION =
      Pattern.compile("(?i)^(?:(?:Public|Private)\\s+)?Function\\s+[A-Za-z_]");
  private static final Pattern REM_START = Pattern.compile("(?i)^\\s*%REM\\b");
  private static final Pattern REM_END = Pattern.compile("(?i)^\\s*%END\\s+REM\\b");
  private static final Pattern ROOT_OPEN =
      Pattern.compile(
          "(?is)<(scriptlibrary|agent|form|subform|page|view|folder|databasescript)\\b[^>]*>");
  private static final Set<String> RESERVED_EVENTS =
      Set.of(
          "options",
          "declarations",
          "initialize",
          "terminate",
          "queryopen",
          "postopen",
          "querymodechange",
          "postmodechange",
          "queryrecalc",
          "postrecalc",
          "querysave",
          "postsave",
          "queryclose",
          "querypaste",
          "postpaste",
          "querydragdrop",
          "postdragdrop",
          "queryaddtofolder",
          "queryentryresize",
          "postentryresize",
          "webqueryopen",
          "webquerysave",
          "queryopendocument",
          "postopendocument",
          "regiondoubleclick",
          "inviewedit",
          "onblur",
          "onfocus",
          "onselect");

  private ScriptLibraryDxlFix() {}

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String lower = dxl.toLowerCase(Locale.ROOT);
    if (!lower.contains("<lotusscript") || !lower.contains("<code")) {
      return dxl;
    }
    return reorderFunctionsThenSubs(moveClassesIntoDeclarations(dxl));
  }

  private static String moveClassesIntoDeclarations(String dxl) {
    if (!dxl.toLowerCase(Locale.ROOT).contains("class")) {
      return dxl;
    }

    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    if (blocks.isEmpty()) {
      return dxl;
    }

    List<String> moved = new ArrayList<>();
    boolean changed = false;
    for (CodeBlock block : blocks) {
      if (block.lotusScript == null || "declarations".equalsIgnoreCase(block.event)) {
        continue;
      }
      Extracted extracted = extractClasses(block.lotusScript);
      if (extracted.classes.isEmpty()) {
        continue;
      }
      changed = true;
      moved.addAll(extracted.classes);
      block.lotusScript = extracted.remainder;
      block.drop = isBlankLotusScript(extracted.remainder);
    }
    if (!changed) {
      return dxl;
    }

    String declarationsBody = joinClasses(moved);
    boolean wroteDeclarations = false;
    StringBuilder out = new StringBuilder(dxl.length() + declarationsBody.length());
    int cursor = 0;
    for (CodeBlock block : blocks) {
      out.append(dxl, cursor, block.start);
      if (block.drop) {
        cursor = block.end;
        continue;
      }
      if ("declarations".equalsIgnoreCase(block.event) && block.lotusOpen != null) {
        wroteDeclarations = true;
        out.append(rewriteLotusScript(block, appendDeclarations(block.lotusScript, declarationsBody)));
      } else if (block.lotusOpen != null && block.lotusScript != null) {
        out.append(rewriteLotusScript(block, block.lotusScript));
      } else {
        out.append(dxl, block.start, block.end);
      }
      cursor = block.end;
    }
    out.append(dxl, cursor, dxl.length());
    String rewritten = out.toString();
    if (!wroteDeclarations) {
      rewritten = insertDeclarations(rewritten, declarationsBody);
    }
    return rewritten;
  }

  /**
   * When every user Function event comes before every user Sub event, store Subs first and keep
   * relative order inside each group. That is the layout Designer wrote for {@code ProbeSubs}.
   * Interleaved Sub/Function libraries stay unchanged.
   */
  private static String reorderFunctionsThenSubs(String dxl) {
    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    if (blocks.isEmpty()) {
      return dxl;
    }
    List<Integer> userSlots = new ArrayList<>();
    List<CodeBlock> functions = new ArrayList<>();
    List<CodeBlock> subs = new ArrayList<>();
    boolean seenSub = false;
    boolean seenFunction = false;
    boolean functionsThenSubs = false;
    for (int i = 0; i < blocks.size(); i++) {
      CodeBlock block = blocks.get(i);
      String kind = userRoutineKind(block);
      if (kind == null) {
        continue;
      }
      userSlots.add(i);
      if ("function".equals(kind)) {
        if (seenSub) {
          return dxl;
        }
        seenFunction = true;
        functions.add(block);
      } else {
        if (seenFunction) {
          functionsThenSubs = true;
        }
        seenSub = true;
        subs.add(block);
      }
    }
    if (!functionsThenSubs || functions.isEmpty() || subs.isEmpty()) {
      return dxl;
    }
    List<CodeBlock> reordered = new ArrayList<>(subs.size() + functions.size());
    reordered.addAll(subs);
    reordered.addAll(functions);
    StringBuilder out = new StringBuilder(dxl.length());
    int cursor = 0;
    int user = 0;
    for (int i = 0; i < blocks.size(); i++) {
      CodeBlock block = blocks.get(i);
      out.append(dxl, cursor, block.start);
      if (user < userSlots.size() && userSlots.get(user) == i) {
        CodeBlock next = reordered.get(user);
        out.append(dxl, next.start, next.end);
        user++;
      } else {
        out.append(dxl, block.start, block.end);
      }
      cursor = block.end;
    }
    out.append(dxl, cursor, dxl.length());
    return out.toString();
  }

  /** {@code sub} / {@code function} for a user routine event; otherwise {@code null}. */
  private static String userRoutineKind(CodeBlock block) {
    if (block.lotusScript == null || isReservedEvent(block.event)) {
      return null;
    }
    String[] lines = splitKeepEnds(block.lotusScript);
    boolean[] inRem = remMask(lines);
    for (int i = 0; i < lines.length; i++) {
      if (inRem[i]) {
        continue;
      }
      String stmt = statementText(lines[i]);
      if (stmt == null) {
        continue;
      }
      String trimmed = stmt.trim();
      if (ROUTINE_SUB.matcher(trimmed).find()) {
        return "sub";
      }
      if (ROUTINE_FUNCTION.matcher(trimmed).find()) {
        return "function";
      }
      return null;
    }
    return null;
  }

  private static boolean isReservedEvent(String event) {
    if (event == null) {
      return false;
    }
    return RESERVED_EVENTS.contains(event.toLowerCase(Locale.ROOT));
  }

  private static List<CodeBlock> parseCodeBlocks(String dxl) {
    List<CodeBlock> blocks = new ArrayList<>();
    Matcher m = CODE_BLOCK.matcher(dxl);
    while (m.find()) {
      CodeBlock block = new CodeBlock();
      block.start = m.start();
      block.end = m.end();
      block.attrs = m.group(1);
      block.body = m.group(2);
      Matcher event = EVENT_ATTR.matcher(block.attrs);
      block.event = event.find() ? event.group(2) : "";
      Matcher ls = LOTUSSCRIPT.matcher(block.body);
      if (ls.find()) {
        block.lotusOpen = ls.group(1);
        block.lotusScript = unescapeXml(ls.group(2));
      }
      blocks.add(block);
    }
    return blocks;
  }

  private static Extracted extractClasses(String source) {
    Extracted extracted = new Extracted();
    if (source == null || source.isEmpty()) {
      extracted.remainder = source == null ? "" : source;
      return extracted;
    }
    String[] lines = splitKeepEnds(source);
    boolean[] drop = new boolean[lines.length];
    boolean[] inRem = remMask(lines);
    int i = 0;
    while (i < lines.length) {
      if (inRem[i] || !isClassStart(lines, i)) {
        i++;
        continue;
      }
      int classStart = i;
      int from = includeLeadingRem(lines, drop, classStart);
      int end = findEndClass(lines, inRem, classStart);
      if (end < 0) {
        i++;
        continue;
      }
      StringBuilder cls = new StringBuilder();
      for (int n = from; n <= end; n++) {
        drop[n] = true;
        cls.append(lines[n]);
      }
      extracted.classes.add(trimClassBlock(cls.toString()));
      i = end + 1;
    }
    StringBuilder remainder = new StringBuilder();
    for (int n = 0; n < lines.length; n++) {
      if (!drop[n]) {
        remainder.append(lines[n]);
      }
    }
    extracted.remainder = remainder.toString();
    return extracted;
  }

  private static boolean isClassStart(String[] lines, int index) {
    String stmt = statementText(lines[index]);
    return stmt != null && CLASS_START.matcher(stmt).find();
  }

  private static int findEndClass(String[] lines, boolean[] inRem, int classStart) {
    for (int i = classStart + 1; i < lines.length; i++) {
      if (inRem[i]) {
        continue;
      }
      String stmt = statementText(lines[i]);
      if (stmt != null && END_CLASS.matcher(stmt).find()) {
        return i;
      }
    }
    return -1;
  }

  private static boolean[] remMask(String[] lines) {
    boolean[] inRem = new boolean[lines.length];
    boolean rem = false;
    for (int i = 0; i < lines.length; i++) {
      String trimmed = stripNewline(lines[i]).trim();
      if (!rem && REM_START.matcher(trimmed).find()) {
        rem = true;
        inRem[i] = true;
        continue;
      }
      if (rem) {
        inRem[i] = true;
        if (REM_END.matcher(trimmed).find()) {
          rem = false;
        }
      }
    }
    return inRem;
  }

  private static int includeLeadingRem(String[] lines, boolean[] drop, int classStart) {
    int i = classStart - 1;
    while (i >= 0 && isBlankLine(lines[i])) {
      i--;
    }
    if (i < 0 || drop[i] || !REM_END.matcher(stripNewline(lines[i])).find()) {
      return classStart;
    }
    int remEnd = i;
    i--;
    while (i >= 0 && !REM_START.matcher(stripNewline(lines[i])).find()) {
      i--;
    }
    if (i < 0 || drop[i]) {
      return classStart;
    }
    return i;
  }

  private static String statementText(String line) {
    String raw = stripNewline(line);
    String trimmed = raw.trim();
    if (trimmed.isEmpty() || trimmed.startsWith("'") || REM_START.matcher(trimmed).find()) {
      return null;
    }
    if (trimmed.regionMatches(true, 0, "REM ", 0, 4) || trimmed.equalsIgnoreCase("REM")) {
      return null;
    }
    return raw;
  }

  private static String[] splitKeepEnds(String source) {
    List<String> lines = new ArrayList<>();
    int start = 0;
    for (int i = 0; i < source.length(); i++) {
      char c = source.charAt(i);
      if (c == '\n') {
        lines.add(source.substring(start, i + 1));
        start = i + 1;
      } else if (c == '\r') {
        int end = i + 1;
        if (end < source.length() && source.charAt(end) == '\n') {
          end++;
        }
        lines.add(source.substring(start, end));
        start = end;
        i = end - 1;
      }
    }
    if (start < source.length()) {
      lines.add(source.substring(start));
    }
    return lines.toArray(String[]::new);
  }

  private static boolean isBlankLotusScript(String text) {
    return text == null || text.trim().isEmpty();
  }

  private static boolean isBlankLine(String line) {
    return stripNewline(line).trim().isEmpty();
  }

  private static String stripNewline(String line) {
    int end = line.length();
    while (end > 0) {
      char c = line.charAt(end - 1);
      if (c != '\n' && c != '\r') {
        break;
      }
      end--;
    }
    return line.substring(0, end);
  }

  private static String trimClassBlock(String block) {
    String trimmed = block;
    while (trimmed.startsWith("\r") || trimmed.startsWith("\n")) {
      trimmed = trimmed.substring(1);
    }
    if (!trimmed.endsWith("\n")) {
      trimmed = trimmed + "\n";
    }
    return trimmed;
  }

  private static String joinClasses(List<String> classes) {
    StringBuilder out = new StringBuilder();
    for (String cls : classes) {
      if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
        out.append('\n');
      }
      out.append(cls);
    }
    return out.toString();
  }

  private static String appendDeclarations(String existing, String classes) {
    String base = existing == null ? "" : existing;
    if (!base.isEmpty() && !base.endsWith("\n") && !base.endsWith("\r")) {
      base = base + "\n";
    }
    return base + classes;
  }

  private static String rewriteLotusScript(CodeBlock block, String lotusScript) {
    String body = block.body;
    int openRel = body.indexOf(block.lotusOpen);
    if (openRel < 0) {
      return "<code" + block.attrs + ">" + block.body + "</code>";
    }
    Matcher ls = LOTUSSCRIPT.matcher(body);
    if (!ls.find()) {
      return "<code" + block.attrs + ">" + block.body + "</code>";
    }
    String newBody =
        body.substring(0, ls.start(2)) + escapeXml(lotusScript) + body.substring(ls.end(2));
    return "<code" + block.attrs + ">" + newBody + "</code>";
  }

  private static String insertDeclarations(String dxl, String classes) {
    String block =
        "<code event='declarations'><lotusscript>" + escapeXml(classes) + "</lotusscript></code>";
    Matcher options =
        Pattern.compile("(?is)<code\\b[^>]*\\bevent\\s*=\\s*(['\"])options\\1[^>]*>.*?</code\\s*>")
            .matcher(dxl);
    if (options.find()) {
      return dxl.substring(0, options.end()) + block + dxl.substring(options.end());
    }
    Matcher root = ROOT_OPEN.matcher(dxl);
    if (root.find()) {
      return dxl.substring(0, root.end()) + block + dxl.substring(root.end());
    }
    return dxl;
  }

  private static String unescapeXml(String text) {
    return text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  private static String escapeXml(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private static final class CodeBlock {
    int start;
    int end;
    String attrs;
    String body;
    String event;
    String lotusOpen;
    String lotusScript;
    boolean drop;
  }

  private static final class Extracted {
    final List<String> classes = new ArrayList<>();
    String remainder = "";
  }
}
