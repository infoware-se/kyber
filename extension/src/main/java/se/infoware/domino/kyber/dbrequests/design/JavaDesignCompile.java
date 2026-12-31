package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Attachment;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import se.infoware.domino.kyber.KyberLog;

/**
 * Compile Java agents and Java script libraries so {@code %%object%%.jar} holds class files.
 *
 * <p>Domino DXL import stores Java source and writes an empty {@code %%object%%.jar}. HTTP {@code
 * OpenAgent} then reports success while {@code AgentLoader} fails because the class never loads.
 * GET also omits both jars, so a later PUT of exported DXL would drop compiled classes again.
 */
final class JavaDesignCompile {

  private static final Logger LOG = KyberLog.of(JavaDesignCompile.class);

  static final String OBJECT_JAR = "%%object%%.jar";
  static final String SOURCE_JAR = "%%source%%.jar";

  private static final Pattern JAVA_SOURCE =
      Pattern.compile("(?is)<java\\s+name=(['\"])([^'\"]+)\\1\\s*>(.*?)</java>");
  private static final Pattern LIBRARY_REF =
      Pattern.compile("(?is)<sharedlibraryref\\s+name=(['\"])([^'\"]+)\\1");
  private static final Pattern SAFE_LIBRARY_NAME = Pattern.compile("[A-Za-z0-9_$./\\\\ -]+");
  private static final Pattern FILE_NAME =
      Pattern.compile("(?is)<file\\b[^>]*\\bname=(['\"])([^'\"]+)\\1");

  private JavaDesignCompile() {}

  static String applyAfterImport(Database db, String type, String name, String dxl) {
    if (db == null || name == null || name.isBlank() || dxl == null || dxl.isBlank()) {
      return null;
    }
    if (!isJavaDesign(type, dxl)) {
      return null;
    }
    try {
      Optional<Document> live = findDocument(db, type, name);
      if (live.isEmpty()) {
        return "Java compile: " + type + " " + name + " missing after import";
      }
      Document doc = live.get();
      stampLibraryList(doc, type, dxl);
      List<JavaSource> sources = sourcesFromDxl(dxl);
      byte[] incomingObject = jarBytesFromDxl(dxl, OBJECT_JAR);
      byte[] incomingSource = jarBytesFromDxl(dxl, SOURCE_JAR);
      if (hasCompiledClasses(incomingObject) && sourcesMatchJar(sources, incomingSource)) {
        writeJar(doc, OBJECT_JAR, incomingObject);
        if (incomingSource != null && incomingSource.length > 0) {
          writeJar(doc, SOURCE_JAR, incomingSource);
        }
        sign(doc);
        if (!hasCompiledClasses(readAttachment(doc, OBJECT_JAR))) {
          return "Java compile failed for " + name + ": %%object%%.jar has no class files";
        }
        return null;
      }
      if (!hasCompiledClasses(incomingObject)
          && hasCompiledClasses(readAttachment(doc, OBJECT_JAR))
          && sourcesMatchJar(sources, readAttachment(doc, SOURCE_JAR))) {
        sign(doc);
        return null;
      }
      compileAndAttach(db, type, name, dxl, doc);
      sign(doc);
      if (!hasCompiledClasses(readAttachment(doc, OBJECT_JAR))) {
        return "Java compile failed for " + name + ": %%object%%.jar has no class files";
      }
      return null;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      KyberLog.warn(LOG, "Java compile failed type=" + type + " name=" + name + " " + message);
      return "Java compile failed for " + name + ": " + message;
    }
  }

  static String restoreExportedDxl(Database db, String type, String name, String dxl) {
    if (db == null || dxl == null || dxl.isBlank() || name == null || name.isBlank()) {
      return dxl;
    }
    if (!"agent".equals(type) && !"scriptlibrary".equals(type)) {
      return dxl;
    }
    if (dxl.contains(OBJECT_JAR) && dxl.contains(SOURCE_JAR)) {
      return dxl;
    }
    try {
      Optional<Document> live = findDocument(db, type, name);
      if (live.isEmpty()) {
        return dxl;
      }
      Document doc = live.get();
      byte[] source = readAttachment(doc, SOURCE_JAR);
      byte[] object = readAttachment(doc, OBJECT_JAR);
      return spliceJarItems(dxl, source, object);
    } catch (Exception e) {
      KyberLog.warn(LOG, "Java jar export repair skipped name=" + name);
      return dxl;
    }
  }

  static boolean isJavaDesign(String type, String dxl) {
    if (dxl == null) {
      return false;
    }
    String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
    if (!"agent".equals(t) && !"scriptlibrary".equals(t)) {
      return false;
    }
    return dxl.toLowerCase(Locale.ROOT).contains("<javaproject");
  }

  static List<JavaSource> sourcesFromDxl(String dxl) {
    List<JavaSource> out = new ArrayList<>();
    if (dxl == null || dxl.isBlank()) {
      return out;
    }
    Matcher matcher = JAVA_SOURCE.matcher(dxl);
    while (matcher.find()) {
      String fileName = matcher.group(2).trim();
      String body = unescapeXml(matcher.group(3));
      if (!fileName.isBlank() && !body.isBlank()) {
        out.add(new JavaSource(fileName, body));
      }
    }
    return out;
  }

  static List<String> libraryRefs(String dxl) {
    List<String> out = new ArrayList<>();
    if (dxl == null) {
      return out;
    }
    Matcher matcher = LIBRARY_REF.matcher(dxl);
    while (matcher.find()) {
      addLibraryName(out, matcher.group(2));
    }
    String listBody = sharedLibraryListBody(dxl);
    if (listBody != null) {
      boolean any = false;
      int from = 0;
      while (true) {
        int textOpen = nextTextTag(listBody, from);
        if (textOpen < 0) {
          break;
        }
        int textStart = listBody.indexOf('>', textOpen);
        if (textStart < 0) {
          break;
        }
        int textEnd = indexOfIgnoreCase(listBody, "</text>", textStart);
        if (textEnd < 0) {
          break;
        }
        any = true;
        addLibraryName(out, listBody.substring(textStart + 1, textEnd));
        from = textEnd + "</text>".length();
      }
      if (!any) {
        addLibraryName(out, stripTags(listBody));
      }
    }
    return out;
  }

  private static int nextTextTag(String text, int from) {
    int at = from;
    while (true) {
      int found = indexOfIgnoreCase(text, "<text", at);
      if (found < 0) {
        return -1;
      }
      int after = found + "<text".length();
      if (after >= text.length()) {
        return -1;
      }
      char next = text.charAt(after);
      if (next == '>' || Character.isWhitespace(next)) {
        return found;
      }
      at = after;
    }
  }

  private static String sharedLibraryListBody(String dxl) {
    int nameAt = indexOfIgnoreCase(dxl, "$SharedLibraryList", 0);
    if (nameAt < 0) {
      return null;
    }
    int itemStart = lastIndexOfIgnoreCase(dxl, "<item", nameAt);
    int bodyStart = dxl.indexOf('>', nameAt);
    int itemEnd = indexOfIgnoreCase(dxl, "</item>", nameAt);
    if (itemStart < 0 || bodyStart < 0 || itemEnd < 0 || bodyStart > itemEnd) {
      return null;
    }
    return dxl.substring(bodyStart + 1, itemEnd);
  }

  private static String stripTags(String text) {
    if (text == null || text.isBlank()) {
      return "";
    }
    StringBuilder out = new StringBuilder(text.length());
    boolean inTag = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '<') {
        inTag = true;
      } else if (c == '>') {
        inTag = false;
        out.append(' ');
      } else if (!inTag) {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static void addLibraryName(List<String> out, String raw) {
    if (raw == null) {
      return;
    }
    String name = raw.trim();
    if (!name.isBlank() && SAFE_LIBRARY_NAME.matcher(name).matches() && !out.contains(name)) {
      out.add(name);
    }
  }

  static boolean sourcesMatchJar(List<JavaSource> sources, byte[] sourceJar) {
    if (sources == null || sources.isEmpty()) {
      return sourceJar == null || sourceJar.length == 0;
    }
    if (sourceJar == null || sourceJar.length == 0) {
      return false;
    }
    try {
      Map<String, String> jarSources = new LinkedHashMap<>();
      for (Map.Entry<String, byte[]> entry : readJar(sourceJar).entrySet()) {
        if (entry.getKey().toLowerCase(Locale.ROOT).endsWith(".java")) {
          jarSources.put(
              safeFileName(entry.getKey()),
              normalizeSource(new String(entry.getValue(), StandardCharsets.UTF_8)));
        }
      }
      if (jarSources.size() != sources.size()) {
        return false;
      }
      for (JavaSource source : sources) {
        String jarBody = jarSources.get(safeFileName(source.fileName()));
        if (jarBody == null || !jarBody.equals(normalizeSource(source.body()))) {
          return false;
        }
      }
      return true;
    } catch (IOException ignored) {
      return false;
    }
  }

  static boolean hasCompiledClasses(byte[] jar) {
    if (jar == null || jar.length < 4) {
      return false;
    }
    try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(jar))) {
      JarEntry entry;
      while ((entry = in.getNextJarEntry()) != null) {
        String name = entry.getName();
        if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".class")) {
          return true;
        }
      }
    } catch (IOException ignored) {
      return false;
    }
    return false;
  }

  static byte[] packJar(Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (JarOutputStream jar = new JarOutputStream(bytes)) {
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        jar.putNextEntry(new ZipEntry(entry.getKey()));
        jar.write(entry.getValue());
        jar.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  static Map<String, byte[]> readJar(byte[] jar) throws IOException {
    Map<String, byte[]> out = new LinkedHashMap<>();
    if (jar == null || jar.length == 0) {
      return out;
    }
    try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(jar))) {
      JarEntry entry;
      while ((entry = in.getNextJarEntry()) != null) {
        if (entry.isDirectory()) {
          continue;
        }
        String safe = safeJarEntry(entry.getName());
        if (safe == null) {
          continue;
        }
        out.put(safe, in.readAllBytes());
      }
    }
    return out;
  }

  static byte[] jarBytesFromDxl(String dxl, String fileName) {
    if (dxl == null || fileName == null || fileName.isBlank()) {
      return null;
    }
    Matcher files = FILE_NAME.matcher(dxl);
    while (files.find()) {
      if (!fileName.equals(files.group(2))) {
        continue;
      }
      int dataOpen = indexOfIgnoreCase(dxl, "<filedata", files.end());
      if (dataOpen < 0) {
        return null;
      }
      int dataStart = dxl.indexOf('>', dataOpen);
      int dataEnd = indexOfIgnoreCase(dxl, "</filedata>", dataStart);
      if (dataStart < 0 || dataEnd < 0) {
        return null;
      }
      String b64 = dxl.substring(dataStart + 1, dataEnd).replaceAll("\\s+", "");
      if (b64.isBlank()) {
        return new byte[0];
      }
      return Base64.getMimeDecoder().decode(b64);
    }
    return null;
  }

  /**
   * Domino DXL import of a Java note that still carries {@code %%source%%.jar} keeps the jar source
   * and ignores a changed {@code <java>} body. Drop those jars before import; after-import compile
   * or restore writes them back.
   */
  static String dxlForImport(String type, String dxl) {
    if (!isJavaDesign(type, dxl)) {
      return dxl;
    }
    return withSharedLibraryList(withoutJarItems(dxl));
  }

  /**
   * Domino runs a Java agent library from {@code $SharedLibraryList}. DXL {@code sharedlibraryref}
   * alone can import without that item, and the agent then fails to load the library class.
   */
  static String withSharedLibraryList(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    List<String> refs = libraryRefs(dxl);
    if (refs.isEmpty() || dxl.contains("$SharedLibraryList")) {
      return dxl;
    }
    StringBuilder item = new StringBuilder("<item name='$SharedLibraryList'><textlist>");
    for (String ref : refs) {
      if (!SAFE_LIBRARY_NAME.matcher(ref).matches()) {
        continue;
      }
      item.append("<text>").append(xmlText(ref)).append("</text>");
    }
    item.append("</textlist></item>\n");
    return insertBeforeClose(dxl, item.toString());
  }

  private static void stampLibraryList(Document doc, String type, String dxl) throws Exception {
    if (doc == null || !"agent".equals(type)) {
      return;
    }
    List<String> refs = libraryRefs(dxl);
    if (refs.isEmpty()) {
      return;
    }
    if (refs.size() == 1) {
      doc.replaceItemValue("$SharedLibraryList", refs.get(0));
    } else {
      doc.replaceItemValue("$SharedLibraryList", refs);
    }
  }

  private static String xmlText(String value) {
    if (value == null) {
      return "";
    }
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  static String withoutJarItems(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String out = removeJarItem(dxl, SOURCE_JAR);
    return removeJarItem(out, OBJECT_JAR);
  }

  static String spliceJarItems(String dxl, byte[] sourceJar, byte[] objectJar) {
    if (dxl == null) {
      return null;
    }
    String out = dxl;
    if (sourceJar != null && sourceJar.length > 0 && !out.contains(SOURCE_JAR)) {
      out = insertBeforeClose(out, fileItem(SOURCE_JAR, sourceJar));
    }
    if (objectJar != null && objectJar.length > 0 && !out.contains(OBJECT_JAR)) {
      out = insertBeforeClose(out, fileItem(OBJECT_JAR, objectJar));
    }
    return out;
  }

  static Path findJavac() {
    List<Path> candidates = new ArrayList<>();
    String home = System.getenv("JAVA_HOME");
    if (home != null && !home.isBlank()) {
      candidates.add(Path.of(home, "bin", javacName()));
    }
    Path programFiles = Path.of("C:\\Program Files\\Microsoft");
    if (Files.isDirectory(programFiles)) {
      try (DirectoryStream<Path> dirs = Files.newDirectoryStream(programFiles, "jdk*")) {
        for (Path dir : dirs) {
          candidates.add(dir.resolve("bin").resolve(javacName()));
        }
      } catch (IOException ignored) {
        // Fall through to PATH.
      }
    }
    String path = System.getenv("PATH");
    if (path != null) {
      for (String part : path.split(Pattern.quote(System.getProperty("path.separator")))) {
        if (!part.isBlank()) {
          candidates.add(Path.of(part.trim(), javacName()));
        }
      }
    }
    for (Path candidate : candidates) {
      if (candidate != null && Files.isRegularFile(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  static Path findNotesJar() {
    List<Path> candidates = new ArrayList<>();
    String exec = System.getenv("Notes_ExecDirectory");
    if (exec != null && !exec.isBlank()) {
      candidates.add(Path.of(exec, "ndext", "Notes.jar"));
      candidates.add(Path.of(exec, "Notes.jar"));
    }
    candidates.add(Path.of("C:\\Domino\\ndext\\Notes.jar"));
    candidates.add(Path.of("C:\\Program Files\\HCL\\Notes\\ndext\\Notes.jar"));
    for (Path candidate : candidates) {
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  static Map<String, byte[]> compileSources(List<JavaSource> sources, Path notesJar)
      throws IOException, InterruptedException {
    return compileSources(sources, notesJar, List.of());
  }

  static Map<String, byte[]> compileSources(
      List<JavaSource> sources, Path notesJar, List<byte[]> libraryJars)
      throws IOException, InterruptedException {
    Path javac = findJavac();
    if (javac == null) {
      throw new IOException("javac is required to compile Java design");
    }
    Path work = JavaCompileWork.tempDirectory("kyber-java-");
    try {
      List<String> command = new ArrayList<>();
      command.add(javac.toString());
      command.add("-Xlint:-options");
      command.add("--release");
      command.add("8");
      command.add("-d");
      command.add(work.toString());
      String cp = classpath(notesJar, work, libraryJars);
      if (cp != null) {
        command.add("-cp");
        command.add(cp);
      }
      for (JavaSource source : sources) {
        Path file = JavaCompileWork.inside(work, safeFileName(source.fileName()));
        JavaCompileWork.writeSource(file, source.body());
        command.add(file.toString());
      }
      JavaCompileWork.runJavac(work, command);
      Map<String, byte[]> classes = JavaCompileWork.classFiles(work);
      if (classes.isEmpty()) {
        throw new IOException("javac produced no class files");
      }
      return classes;
    } finally {
      JavaCompileWork.deleteTree(work);
    }
  }

  private static String classpath(Path notesJar, Path work, List<byte[]> libraryJars)
      throws IOException {
    List<String> parts = new ArrayList<>();
    if (notesJar != null) {
      parts.add(notesJar.toString());
    }
    parts.add(work.toString());
    if (libraryJars != null) {
      int i = 0;
      for (byte[] jar : libraryJars) {
        if (jar == null || jar.length == 0) {
          continue;
        }
        Path file = JavaCompileWork.inside(work, "lib-" + i + ".jar");
        JavaCompileWork.writeBytes(file, jar);
        parts.add(file.toString());
        i++;
      }
    }
    return parts.isEmpty() ? null : String.join(System.getProperty("path.separator"), parts);
  }

  private static void compileAndAttach(
      Database db, String type, String name, String dxl, Document doc) throws Exception {
    List<JavaSource> sources = new ArrayList<>(sourcesFromDxl(dxl));
    if (sources.isEmpty()) {
      sources.addAll(sourcesFromJar(readAttachment(doc, SOURCE_JAR)));
    }
    if (sources.isEmpty()) {
      throw new IOException("Java source is missing");
    }
    Set<String> ownFiles = new LinkedHashSet<>();
    for (JavaSource source : sources) {
      ownFiles.add(safeFileName(source.fileName()).replace(".java", ".class"));
    }
    List<byte[]> libraryJars = new ArrayList<>();
    if ("agent".equals(type)) {
      DxlExporter exporter = DxlExportOptions.create(db);
      for (String libName : libraryRefs(dxl)) {
        Optional<com.hcl.domino.design.ScriptLibrary> lib =
            DesignElementLookup.scriptLibrary(db, libName);
        if (lib.isEmpty()) {
          throw new IOException("Java script library " + libName + " is missing");
        }
        Document libDoc = lib.get().getDocument();
        byte[] libObject = readAttachment(libDoc, OBJECT_JAR);
        if (hasCompiledClasses(libObject)) {
          libraryJars.add(libObject);
          continue;
        }
        String libDxl = exporter.exportDocument(libDoc);
        List<JavaSource> libSources = sourcesFromDxl(libDxl);
        if (libSources.isEmpty()) {
          libSources = sourcesFromJar(readAttachment(libDoc, SOURCE_JAR));
        }
        if (libSources.isEmpty()) {
          throw new IOException("Java script library " + libName + " has no compiled classes");
        }
        sources.addAll(libSources);
      }
    }
    boolean needsNotes =
        sources.stream().anyMatch(source -> source.body().contains("lotus.domino"));
    Path notesJar = needsNotes ? findNotesJar() : null;
    if (needsNotes && notesJar == null) {
      throw new IOException("Notes.jar is required to compile a Java agent");
    }
    Map<String, byte[]> classes = compileSources(sources, notesJar, libraryJars);
    Map<String, byte[]> sourceEntries = new LinkedHashMap<>();
    List<JavaSource> ownSources = sourcesFromDxl(dxl);
    if (ownSources.isEmpty()) {
      ownSources = sources;
    }
    for (JavaSource source : ownSources) {
      sourceEntries.put(
          safeFileName(source.fileName()), source.body().getBytes(StandardCharsets.UTF_8));
    }
    Map<String, byte[]> objectEntries = new LinkedHashMap<>();
    for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
      String simple = Path.of(entry.getKey()).getFileName().toString();
      if (ownFiles.contains(simple)) {
        objectEntries.put(entry.getKey(), entry.getValue());
      }
    }
    if (objectEntries.isEmpty()) {
      objectEntries = classes;
    }
    writeJar(doc, SOURCE_JAR, packJar(sourceEntries));
    writeJar(doc, OBJECT_JAR, packJar(objectEntries));
    KyberLog.info(LOG, "compiled Java " + type + " name=" + name + " nsf=" + KyberLog.nsf(db));
  }

  private static List<JavaSource> sourcesFromJar(byte[] jar) throws IOException {
    List<JavaSource> out = new ArrayList<>();
    for (Map.Entry<String, byte[]> entry : readJar(jar).entrySet()) {
      if (entry.getKey().toLowerCase(Locale.ROOT).endsWith(".java")) {
        out.add(
            new JavaSource(entry.getKey(), new String(entry.getValue(), StandardCharsets.UTF_8)));
      }
    }
    return out;
  }

  private static Optional<Document> findDocument(Database db, String type, String name)
      throws Exception {
    if ("agent".equals(type)) {
      return db.getDesign().getAgent(name).map(DesignElement::getDocument);
    }
    return DesignElementLookup.scriptLibrary(db, name).map(DesignElement::getDocument);
  }

  private static byte[] readAttachment(Document doc, String fileName) throws IOException {
    Optional<Attachment> attachment = doc.getAttachment(fileName);
    if (attachment.isEmpty()) {
      return null;
    }
    try (InputStream in = attachment.get().getInputStream()) {
      return in.readAllBytes();
    }
  }

  private static void writeJar(Document doc, String fileName, byte[] bytes) throws Exception {
    if (bytes == null) {
      return;
    }
    if (doc.getAttachment(fileName).isPresent()) {
      doc.removeAttachment(fileName);
    }
    Path temp = JavaCompileWork.tempFile("kyber-java-", ".jar");
    try {
      JavaCompileWork.writeBytes(temp, bytes);
      doc.attachFile(temp.toString(), fileName, Attachment.Compression.NONE);
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  private static void sign(Document doc) throws Exception {
    doc.sign();
    doc.save();
  }

  private static String fileItem(String fileName, byte[] bytes) {
    String b64 = Base64.getMimeEncoder(72, new byte[] {'\n'}).encodeToString(bytes);
    return "<item name='$FILE' summary='true' sign='true' seal='true'><object><file"
        + " hosttype='msdos' compression='none' flags='sign' encoding='none' name='"
        + fileName
        + "' size='"
        + bytes.length
        + "'>\n<created><datetime>20260101T000000,00+00</datetime></created>\n"
        + "<modified><datetime>20260101T000000,00+00</datetime></modified>\n<filedata\n>\n"
        + b64
        + "\n</filedata></file></object></item>\n";
  }

  private static String removeJarItem(String dxl, String fileName) {
    String out = dxl;
    while (true) {
      Matcher files = FILE_NAME.matcher(out);
      int nameAt = -1;
      while (files.find()) {
        if (fileName.equals(files.group(2))) {
          nameAt = files.start();
          break;
        }
      }
      if (nameAt < 0) {
        return out;
      }
      int itemStart = lastIndexOfIgnoreCase(out, "<item", nameAt);
      int itemEnd = indexOfIgnoreCase(out, "</item>", nameAt);
      if (itemStart < 0 || itemEnd < 0) {
        return out;
      }
      int after = itemEnd + "</item>".length();
      if (after < out.length() && out.charAt(after) == '\r') {
        after++;
      }
      if (after < out.length() && out.charAt(after) == '\n') {
        after++;
      }
      out = out.substring(0, itemStart) + out.substring(after);
    }
  }

  private static String insertBeforeClose(String dxl, String item) {
    String lower = dxl.toLowerCase(Locale.ROOT);
    int agent = lower.lastIndexOf("</agent>");
    int lib = lower.lastIndexOf("</scriptlibrary>");
    int at = Math.max(agent, lib);
    if (at < 0) {
      return dxl + item;
    }
    return dxl.substring(0, at) + item + dxl.substring(at);
  }

  private static String unescapeXml(String text) {
    if (text == null) {
      return "";
    }
    return text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  private static String normalizeSource(String body) {
    if (body == null) {
      return "";
    }
    return body.replace("\r\n", "\n").replace('\r', '\n').trim();
  }

  static String safeJarEntry(String fileName) {
    if (fileName == null || fileName.isBlank()) {
      return null;
    }
    String normalized = fileName.replace('\\', '/');
    if (normalized.startsWith("/")
        || normalized.contains(":")
        || normalized.contains("..")
        || normalized.contains("\0")) {
      return null;
    }
    Path relative = Path.of(normalized).normalize();
    if (relative.isAbsolute() || relative.startsWith("..")) {
      return null;
    }
    String safe = relative.toString().replace('\\', '/');
    return safe.isBlank() || safe.contains("..") ? null : safe;
  }

  private static String safeFileName(String fileName) {
    String safe = safeJarEntry(fileName);
    if (safe == null) {
      return "Source.java";
    }
    String name = Path.of(safe).getFileName().toString();
    if (name.isBlank() || name.contains("..")) {
      return "Source.java";
    }
    return name;
  }

  private static String javacName() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
        ? "javac.exe"
        : "javac";
  }

  private static int indexOfIgnoreCase(String text, String needle, int from) {
    return text.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT), from);
  }

  private static int lastIndexOfIgnoreCase(String text, String needle, int from) {
    return text.toLowerCase(Locale.ROOT).lastIndexOf(needle.toLowerCase(Locale.ROOT), from);
  }

  record JavaSource(String fileName, String body) {}
}
