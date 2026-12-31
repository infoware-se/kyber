package se.infoware.domino.kyber.dbrequests.design;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Designer stores LotusScript classes in the {@code declarations} event. A class written as its own
 * {@code <code event>} named after the first method stays outside {@code declarations}. Opening the
 * note in Designer then moves the class, and a class left outside {@code declarations} can fail
 * Designer compile. Move those class blocks into {@code declarations} before DXL import.
 *
 * <p>Designer also rewrites a note whose user events are Functions followed by Subs: it stores the
 * Subs first, then the Functions, keeping relative order inside each group. Interleaved
 * Designer-saved notes stay as written. Built-in form and agent events stay in place.
 *
 * <p>The same layout is used by script libraries, agents, forms, subforms, pages, views, folders,
 * database script, shared fields, shared actions, About, Using, and navigators. Action-bar {@code
 * click} events stay on the action. Sub/Function reorder runs inside one action or among note-level
 * events, not across those scopes.
 *
 * <p>Designer keeps {@code Option}, {@code Use}, and {@code UseLSX} in {@code options}. A {@code
 * Const}, {@code Dim}, {@code Type}, {@code Class}, or {@code Declare} left in {@code options} is
 * marked to move into {@code declarations}. A {@code Sub}, {@code Function}, or {@code Property}
 * left in {@code options} is marked to move into its own event. Those Designer warnings draw the
 * yellow underlines on imported LotusScript even after {@code compileLotusScript} succeeds.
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
  private static final Pattern ROUTINE_PROPERTY =
      Pattern.compile("(?i)^(?:(?:Public|Private)\\s+)?Property\\s+(?:Get|Set|Let)\\s+[A-Za-z_]");
  private static final Pattern ROUTINE_NAME =
      Pattern.compile(
          "(?i)^(?:(?:Public|Private)\\s+)?(?:Sub|Function|Property\\s+(?:Get|Set|Let))\\s+"
              + "([A-Za-z_][A-Za-z0-9_]*)");
  private static final Pattern END_SUB = Pattern.compile("(?i)^\\s*End\\s+Sub\\b");
  private static final Pattern END_FUNCTION = Pattern.compile("(?i)^\\s*End\\s+Function\\b");
  private static final Pattern END_PROPERTY = Pattern.compile("(?i)^\\s*End\\s+Property\\b");
  private static final Pattern TYPE_START =
      Pattern.compile("(?i)^\\s*(?:(?:Public|Private)\\s+)?Type\\s+[A-Za-z_]");
  private static final Pattern END_TYPE = Pattern.compile("(?i)^\\s*End\\s+Type\\b");
  private static final Pattern DECL_STMT =
      Pattern.compile("(?i)^\\s*(?:(?:Public|Private)\\s+)?(?:Const|Dim|Declare)\\b");
  private static final Pattern REM_START = Pattern.compile("(?i)^\\s*%REM\\b");
  private static final Pattern REM_END = Pattern.compile("(?i)^\\s*%END\\s+REM\\b");
  private static final Pattern ROOT_OPEN =
      Pattern.compile(
          "(?is)<(scriptlibrary|agent|form|subform|page|view|folder|databasescript|sharedfield|sharedactions|helpaboutdocument|helpusingdocument|navigator|note)\\b[^>]*>");
  private static final Pattern ACTION_BLOCK =
      Pattern.compile("(?is)<action\\b[^>]*>.*?</action\\s*>");
  private static final Pattern ACTION_OPEN = Pattern.compile("(?is)<action\\b[^>]*>");
  private static final Pattern FIELD_OPEN = Pattern.compile("(?is)<field\\b[^>]*>");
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
          "onselect",
          "onchange");

  private ScriptLibraryDxlFix() {}

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String lower = dxl.toLowerCase(Locale.ROOT);
    if (!lower.contains("<lotusscript") || !lower.contains("<code")) {
      return dxl;
    }
    return reorderFunctionsThenSubs(moveClassesIntoDeclarations(splitOptionsSections(dxl)));
  }

  /**
   * Move Designer declaration statements out of {@code options} and give each method its own event.
   * Already-split Designer notes stay unchanged.
   */
  private static String splitOptionsSections(String dxl) {
    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    if (blocks.isEmpty()) {
      return dxl;
    }
    List<int[]> ranges = actionRanges(dxl);
    Map<Integer, String> declsByScope = new LinkedHashMap<>();
    Map<Integer, List<ExtractedMethod>> methodsByScope = new LinkedHashMap<>();
    Map<Integer, Set<String>> eventsByScope = eventsByScope(blocks, ranges);
    boolean changed = false;
    for (CodeBlock block : blocks) {
      if (block.lotusScript == null || !"options".equalsIgnoreCase(block.event)) {
        continue;
      }
      int scope = scopeOf(block.start, ranges);
      OptionsSplit split =
          splitOptions(block.lotusScript, eventsByScope.getOrDefault(scope, Set.of()));
      if (!split.changed) {
        continue;
      }
      changed = true;
      block.lotusScript = split.options;
      if (!split.declarations.isBlank()) {
        declsByScope.merge(scope, split.declarations, ScriptLibraryDxlFix::joinDeclarations);
      }
      if (!split.methods.isEmpty()) {
        methodsByScope.computeIfAbsent(scope, key -> new ArrayList<>()).addAll(split.methods);
      }
    }
    if (!changed) {
      return dxl;
    }
    String rewritten = rewriteBlocks(dxl, blocks);
    List<Integer> declScopes = new ArrayList<>(declsByScope.keySet());
    declScopes.sort((a, b) -> Integer.compare(b, a));
    for (int scope : declScopes) {
      rewritten = placeClasses(rewritten, scope, declsByScope.get(scope));
    }
    List<Integer> methodScopes = new ArrayList<>(methodsByScope.keySet());
    methodScopes.sort((a, b) -> Integer.compare(b, a));
    for (int scope : methodScopes) {
      rewritten = insertMethods(rewritten, scope, methodsByScope.get(scope));
    }
    return rewritten;
  }

  private static String moveClassesIntoDeclarations(String dxl) {
    if (!dxl.toLowerCase(Locale.ROOT).contains("class")) {
      return dxl;
    }

    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    if (blocks.isEmpty()) {
      return dxl;
    }

    List<int[]> ranges = actionRanges(dxl);
    Map<Integer, List<String>> movedByScope = new LinkedHashMap<>();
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
      int scope = scopeOf(block.start, ranges);
      movedByScope.computeIfAbsent(scope, key -> new ArrayList<>()).addAll(extracted.classes);
      block.lotusScript = extracted.remainder;
      block.drop = isBlankLotusScript(extracted.remainder);
    }
    if (!changed) {
      return dxl;
    }

    StringBuilder out = new StringBuilder(dxl.length() + 128);
    int cursor = 0;
    for (CodeBlock block : blocks) {
      out.append(dxl, cursor, block.start);
      if (block.drop) {
        cursor = block.end;
        continue;
      }
      if (block.lotusOpen != null && block.lotusScript != null) {
        out.append(rewriteLotusScript(block, block.lotusScript));
      } else {
        out.append(dxl, block.start, block.end);
      }
      cursor = block.end;
    }
    out.append(dxl, cursor, dxl.length());
    String rewritten = out.toString();
    List<Integer> scopes = new ArrayList<>(movedByScope.keySet());
    scopes.sort((a, b) -> Integer.compare(b, a));
    for (int scope : scopes) {
      rewritten = placeClasses(rewritten, scope, joinClasses(movedByScope.get(scope)));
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
    List<int[]> ranges = actionRanges(dxl);
    Map<Integer, List<Integer>> slotsByScope = new LinkedHashMap<>();
    Map<Integer, List<CodeBlock>> functionsByScope = new LinkedHashMap<>();
    Map<Integer, List<CodeBlock>> subsByScope = new LinkedHashMap<>();
    Map<Integer, Boolean> seenSub = new LinkedHashMap<>();
    Map<Integer, Boolean> seenFunction = new LinkedHashMap<>();
    Map<Integer, Boolean> functionsThenSubs = new LinkedHashMap<>();
    Map<Integer, Boolean> interleaved = new LinkedHashMap<>();
    for (int i = 0; i < blocks.size(); i++) {
      CodeBlock block = blocks.get(i);
      String kind = userRoutineKind(block);
      if (kind == null) {
        continue;
      }
      int scope = scopeOf(block.start, ranges);
      slotsByScope.computeIfAbsent(scope, key -> new ArrayList<>()).add(i);
      if ("function".equals(kind)) {
        if (Boolean.TRUE.equals(seenSub.get(scope))) {
          interleaved.put(scope, true);
        }
        seenFunction.put(scope, true);
        functionsByScope.computeIfAbsent(scope, key -> new ArrayList<>()).add(block);
      } else {
        if (Boolean.TRUE.equals(seenFunction.get(scope))) {
          functionsThenSubs.put(scope, true);
        }
        seenSub.put(scope, true);
        subsByScope.computeIfAbsent(scope, key -> new ArrayList<>()).add(block);
      }
    }
    Map<Integer, CodeBlock> replacement = new LinkedHashMap<>();
    for (Map.Entry<Integer, List<Integer>> entry : slotsByScope.entrySet()) {
      int scope = entry.getKey();
      List<CodeBlock> functions = functionsByScope.getOrDefault(scope, List.of());
      List<CodeBlock> subs = subsByScope.getOrDefault(scope, List.of());
      if (Boolean.TRUE.equals(interleaved.get(scope))
          || !Boolean.TRUE.equals(functionsThenSubs.get(scope))
          || functions.isEmpty()
          || subs.isEmpty()) {
        continue;
      }
      List<CodeBlock> reordered = new ArrayList<>(subs.size() + functions.size());
      reordered.addAll(subs);
      reordered.addAll(functions);
      List<Integer> slots = entry.getValue();
      for (int n = 0; n < slots.size(); n++) {
        replacement.put(slots.get(n), reordered.get(n));
      }
    }
    if (replacement.isEmpty()) {
      return dxl;
    }
    StringBuilder out = new StringBuilder(dxl.length());
    int cursor = 0;
    for (int i = 0; i < blocks.size(); i++) {
      CodeBlock block = blocks.get(i);
      out.append(dxl, cursor, block.start);
      CodeBlock next = replacement.get(i);
      if (next != null) {
        out.append(dxl, next.start, next.end);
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

  private static Map<Integer, Set<String>> eventsByScope(
      List<CodeBlock> blocks, List<int[]> ranges) {
    Map<Integer, Set<String>> events = new LinkedHashMap<>();
    for (CodeBlock block : blocks) {
      if (block.event == null || block.event.isBlank()) {
        continue;
      }
      int scope = scopeOf(block.start, ranges);
      events
          .computeIfAbsent(scope, key -> new LinkedHashSet<>())
          .add(block.event.toLowerCase(Locale.ROOT));
    }
    return events;
  }

  private static String rewriteBlocks(String dxl, List<CodeBlock> blocks) {
    StringBuilder out = new StringBuilder(dxl.length() + 128);
    int cursor = 0;
    for (CodeBlock block : blocks) {
      out.append(dxl, cursor, block.start);
      if (block.lotusOpen != null && block.lotusScript != null) {
        out.append(rewriteLotusScript(block, block.lotusScript));
      } else {
        out.append(dxl, block.start, block.end);
      }
      cursor = block.end;
    }
    out.append(dxl, cursor, dxl.length());
    return out.toString();
  }

  private static OptionsSplit splitOptions(String source, Set<String> existingEvents) {
    OptionsSplit split = new OptionsSplit();
    if (source == null || source.isEmpty()) {
      split.options = source == null ? "" : source;
      return split;
    }
    String[] lines = splitKeepEnds(source);
    boolean[] drop = new boolean[lines.length];
    boolean[] inRem = remMask(lines);
    int i = 0;
    while (i < lines.length) {
      if (inRem[i] || drop[i]) {
        i++;
        continue;
      }
      String stmt = statementText(lines[i]);
      if (stmt == null) {
        i++;
        continue;
      }
      String trimmed = stmt.trim();
      if (isClassStart(lines, i) || TYPE_START.matcher(trimmed).find()) {
        int end =
            isClassStart(lines, i)
                ? findEndClass(lines, inRem, i)
                : findEnd(lines, inRem, i, END_TYPE);
        if (end < 0) {
          i++;
          continue;
        }
        int from = includeLeadingRem(lines, drop, i);
        split.declarations = joinDeclarations(split.declarations, slice(lines, from, end));
        markDrop(drop, from, end);
        split.changed = true;
        i = end + 1;
        continue;
      }
      if (DECL_STMT.matcher(trimmed).find()) {
        int end = continuedEnd(lines, i);
        int from = includeLeadingRem(lines, drop, i);
        split.declarations = joinDeclarations(split.declarations, slice(lines, from, end));
        markDrop(drop, from, end);
        split.changed = true;
        i = end + 1;
        continue;
      }
      Matcher method = ROUTINE_NAME.matcher(trimmed);
      if (method.find() && isMethodStart(trimmed)) {
        String name = method.group(1);
        String event = methodEvent(name);
        int end = findEnd(lines, inRem, i, methodEnd(trimmed));
        if (end < 0) {
          i++;
          continue;
        }
        if (existingEvents.contains(event.toLowerCase(Locale.ROOT))) {
          i = end + 1;
          continue;
        }
        int from = includeLeadingRem(lines, drop, i);
        ExtractedMethod extracted = new ExtractedMethod();
        extracted.event = event;
        extracted.body = slice(lines, from, end);
        split.methods.add(extracted);
        markDrop(drop, from, end);
        split.changed = true;
        i = end + 1;
        continue;
      }
      i++;
    }
    StringBuilder options = new StringBuilder();
    for (int n = 0; n < lines.length; n++) {
      if (!drop[n]) {
        options.append(lines[n]);
      }
    }
    split.options = options.toString();
    return split;
  }

  private static boolean isMethodStart(String trimmed) {
    return ROUTINE_SUB.matcher(trimmed).find()
        || ROUTINE_FUNCTION.matcher(trimmed).find()
        || ROUTINE_PROPERTY.matcher(trimmed).find();
  }

  private static Pattern methodEnd(String trimmed) {
    if (ROUTINE_FUNCTION.matcher(trimmed).find()) {
      return END_FUNCTION;
    }
    if (ROUTINE_PROPERTY.matcher(trimmed).find()) {
      return END_PROPERTY;
    }
    return END_SUB;
  }

  private static String methodEvent(String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    return RESERVED_EVENTS.contains(lower) ? lower : name;
  }

  private static int findEnd(String[] lines, boolean[] inRem, int start, Pattern endPattern) {
    for (int i = start + 1; i < lines.length; i++) {
      if (inRem[i]) {
        continue;
      }
      String stmt = statementText(lines[i]);
      if (stmt != null && endPattern.matcher(stmt).find()) {
        return i;
      }
    }
    return -1;
  }

  private static int continuedEnd(String[] lines, int start) {
    int i = start;
    while (i < lines.length - 1 && stripNewline(lines[i]).trim().endsWith("_")) {
      i++;
    }
    return i;
  }

  private static String slice(String[] lines, int from, int end) {
    StringBuilder out = new StringBuilder();
    for (int i = from; i <= end; i++) {
      out.append(lines[i]);
    }
    return trimClassBlock(out.toString());
  }

  private static void markDrop(boolean[] drop, int from, int end) {
    for (int i = from; i <= end; i++) {
      drop[i] = true;
    }
  }

  private static String joinDeclarations(String left, String right) {
    return appendDeclarations(left, right);
  }

  private static String insertMethods(String dxl, int scope, List<ExtractedMethod> methods) {
    if (methods == null || methods.isEmpty()) {
      return dxl;
    }
    List<int[]> ranges = actionRanges(dxl);
    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    Set<String> existing = eventsByScope(blocks, ranges).getOrDefault(scope, Set.of());
    StringBuilder insert = new StringBuilder();
    for (ExtractedMethod method : methods) {
      if (existing.contains(method.event.toLowerCase(Locale.ROOT))) {
        continue;
      }
      insert
          .append("<code event='")
          .append(escapeXmlAttr(method.event))
          .append("'><lotusscript>")
          .append(escapeXml(method.body))
          .append("</lotusscript></code>");
    }
    if (insert.length() == 0) {
      return dxl;
    }
    int at = insertAfterReserved(blocks, ranges, scope, dxl.length());
    return dxl.substring(0, at) + insert + dxl.substring(at);
  }

  private static int insertAfterReserved(
      List<CodeBlock> blocks, List<int[]> ranges, int scope, int fallback) {
    int at = -1;
    for (CodeBlock block : blocks) {
      if (scopeOf(block.start, ranges) != scope) {
        continue;
      }
      if (isReservedEvent(block.event) || "options".equalsIgnoreCase(block.event)) {
        at = block.end;
      }
    }
    if (at >= 0) {
      return at;
    }
    if (scope >= 0 && scope < ranges.size()) {
      return ranges.get(scope)[1];
    }
    return fallback;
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

  private static String placeClasses(String dxl, int scope, String classes) {
    List<int[]> ranges = actionRanges(dxl);
    List<CodeBlock> blocks = parseCodeBlocks(dxl);
    for (CodeBlock block : blocks) {
      if (!"declarations".equalsIgnoreCase(block.event) || block.lotusOpen == null) {
        continue;
      }
      if (scopeOf(block.start, ranges) != scope) {
        continue;
      }
      return dxl.substring(0, block.start)
          + rewriteLotusScript(block, appendDeclarations(block.lotusScript, classes))
          + dxl.substring(block.end);
    }
    return insertDeclarations(dxl, classes, scope, ranges);
  }

  private static String insertDeclarations(
      String dxl, String classes, int scope, List<int[]> ranges) {
    String block =
        "<code event='declarations'><lotusscript>" + escapeXml(classes) + "</lotusscript></code>";
    int from = 0;
    int to = dxl.length();
    if (scope >= 0 && scope < ranges.size()) {
      from = ranges.get(scope)[0];
      to = ranges.get(scope)[1];
    }
    Matcher options =
        Pattern.compile("(?is)<code\\b[^>]*\\bevent\\s*=\\s*(['\"])options\\1[^>]*>.*?</code\\s*>")
            .matcher(dxl);
    while (options.find()) {
      if (options.start() >= from
          && options.end() <= to
          && scopeOf(options.start(), ranges) == scope) {
        return dxl.substring(0, options.end()) + block + dxl.substring(options.end());
      }
    }
    if (scope >= 0 && scope < ranges.size()) {
      Matcher action = ACTION_OPEN.matcher(dxl);
      if (action.find(from) && action.start() == from) {
        return dxl.substring(0, action.end()) + block + dxl.substring(action.end());
      }
    }
    if (dxl.toLowerCase(Locale.ROOT).contains("<sharedfield")) {
      Matcher field = FIELD_OPEN.matcher(dxl);
      if (field.find()) {
        return dxl.substring(0, field.end()) + block + dxl.substring(field.end());
      }
    }
    String lower = dxl.toLowerCase(Locale.ROOT);
    if (lower.contains("<helpaboutdocument") || lower.contains("<helpusingdocument")) {
      Matcher bodyClose = Pattern.compile("(?is)</body\\s*>").matcher(dxl);
      if (bodyClose.find()) {
        return dxl.substring(0, bodyClose.end()) + block + dxl.substring(bodyClose.end());
      }
    }
    Matcher root = ROOT_OPEN.matcher(dxl);
    if (root.find()) {
      return dxl.substring(0, root.end()) + block + dxl.substring(root.end());
    }
    return dxl;
  }

  private static List<int[]> actionRanges(String dxl) {
    List<int[]> ranges = new ArrayList<>();
    Matcher m = ACTION_BLOCK.matcher(dxl);
    while (m.find()) {
      ranges.add(new int[] {m.start(), m.end()});
    }
    return ranges;
  }

  private static int scopeOf(int pos, List<int[]> ranges) {
    for (int i = 0; i < ranges.size(); i++) {
      if (pos >= ranges.get(i)[0] && pos < ranges.get(i)[1]) {
        return i;
      }
    }
    return -1;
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

  private static String escapeXmlAttr(String text) {
    return escapeXml(text).replace("'", "&apos;").replace("\"", "&quot;");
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

  private static final class OptionsSplit {
    String options = "";
    String declarations = "";
    final List<ExtractedMethod> methods = new ArrayList<>();
    boolean changed;
  }

  private static final class ExtractedMethod {
    String event;
    String body;
  }
}
