package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.dxl.DxlImporter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import se.infoware.domino.kyber.KyberLog;

/**
 * Compile an XPage or custom control from {@code $FileData} when {@code $ClassData0} is missing.
 *
 * <p>Domino HTTP loads {@code xsp.Page} from those class items. A source-only write stores the XSP
 * markup and then 404s. Designer is the usual compiler; this rebuilds the same dispatcher and page
 * classes for {@code xp:view} markup and the core/extended {@code xp:} controls Designer stores on
 * a source-only page.
 */
final class XPagesCompile {

  private static final Logger LOG = KyberLog.of(XPagesCompile.class);

  /** Designer {@code xp:} tags and the component class each compiled page constructs. */
  private static final Map<String, String> CONTROLS =
      Map.ofEntries(
          Map.entry("panel", "com.ibm.xsp.component.UIPanelEx"),
          Map.entry("form", "com.ibm.xsp.component.xp.XspForm"),
          Map.entry("include", "com.ibm.xsp.component.UIInclude"),
          Map.entry("text", "com.ibm.xsp.component.xp.XspOutputText"),
          Map.entry("label", "com.ibm.xsp.component.xp.XspOutputLabel"),
          Map.entry("button", "com.ibm.xsp.component.xp.XspCommandButton"),
          Map.entry("inputText", "com.ibm.xsp.component.xp.XspInputText"),
          Map.entry("inputTextarea", "com.ibm.xsp.component.xp.XspInputTextarea"),
          Map.entry("inputHidden", "com.ibm.xsp.component.xp.XspInputHidden"),
          Map.entry("inputRichText", "com.ibm.xsp.component.xp.XspInputRichText"),
          Map.entry("checkBox", "com.ibm.xsp.component.xp.XspInputCheckbox"),
          Map.entry("radio", "com.ibm.xsp.component.xp.XspInputRadio"),
          Map.entry("comboBox", "com.ibm.xsp.component.xp.XspSelectOneMenu"),
          Map.entry("listBox", "com.ibm.xsp.component.xp.XspSelectManyListbox"),
          Map.entry("checkBoxGroup", "com.ibm.xsp.component.xp.XspSelectManyCheckbox"),
          Map.entry("radioGroup", "com.ibm.xsp.component.xp.XspSelectOneRadio"),
          Map.entry("link", "com.ibm.xsp.component.xp.XspOutputLink"),
          Map.entry("message", "com.ibm.xsp.component.xp.XspMessage"),
          Map.entry("messages", "com.ibm.xsp.component.xp.XspMessages"),
          Map.entry("div", "com.ibm.xsp.component.xp.XspDiv"),
          Map.entry("span", "com.ibm.xsp.component.xp.XspSpan"),
          Map.entry("br", "com.ibm.xsp.component.xp.XspLineBreak"),
          Map.entry("paragraph", "com.ibm.xsp.component.xp.XspParagraph"),
          Map.entry("image", "com.ibm.xsp.component.xp.XspGraphicImage"),
          Map.entry("section", "com.ibm.xsp.component.xp.XspSection"),
          Map.entry("table", "com.ibm.xsp.component.xp.XspTable"),
          Map.entry("tr", "com.ibm.xsp.component.xp.XspTableRow"),
          Map.entry("td", "com.ibm.xsp.component.xp.XspTableCell"),
          Map.entry("tabbedPanel", "com.ibm.xsp.component.xp.XspTabbedPanel"),
          Map.entry("tabPanel", "com.ibm.xsp.component.xp.XspTabPanel"),
          Map.entry("viewPanel", "com.ibm.xsp.component.xp.XspViewPanel"),
          Map.entry("viewColumn", "com.ibm.xsp.component.xp.XspViewColumn"),
          Map.entry("viewColumnHeader", "com.ibm.xsp.component.xp.XspViewColumnHeader"),
          Map.entry("viewTitle", "com.ibm.xsp.component.xp.XspViewTitle"),
          Map.entry("dataTable", "com.ibm.xsp.component.xp.XspDataTableEx"),
          Map.entry("column", "com.ibm.xsp.component.xp.XspColumn"),
          Map.entry("repeat", "com.ibm.xsp.component.xp.XspDataIterator"),
          Map.entry("pager", "com.ibm.xsp.component.xp.XspPager"),
          Map.entry("viewPager", "com.ibm.xsp.component.UIViewPager"),
          Map.entry("pagerControl", "com.ibm.xsp.component.xp.XspPagerControl"),
          Map.entry("callback", "com.ibm.xsp.component.xp.XspCallback"),
          Map.entry("scriptBlock", "com.ibm.xsp.component.xp.XspOutputScript"),
          Map.entry("eventHandler", "com.ibm.xsp.component.xp.XspEventHandler"),
          Map.entry("fileUpload", "com.ibm.xsp.component.xp.XspFileUpload"),
          Map.entry("fileDownload", "com.ibm.xsp.component.xp.XspFileDownload"),
          Map.entry("dateTimeHelper", "com.ibm.xsp.component.xp.XspDateTimeHelper"),
          Map.entry("platformEvent", "com.ibm.xsp.component.xp.XspPlatformEvent"),
          Map.entry("typeAhead", "com.ibm.xsp.component.xp.XspTypeAhead"),
          Map.entry("selectItem", "com.ibm.xsp.component.UISelectItemEx"),
          Map.entry("selectItems", "com.ibm.xsp.component.UISelectItemsEx"));

  private static final Set<String> VALUE_TAGS =
      Set.of(
          "text",
          "label",
          "button",
          "inputText",
          "inputTextarea",
          "inputHidden",
          "inputRichText",
          "checkBox",
          "radio",
          "comboBox",
          "listBox",
          "checkBoxGroup",
          "radioGroup",
          "link");
  private static final int CD_HEADER = 42;
  private static final byte[] CLASS_HEADER = {
    97, 0, 24, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 96, 0, 0, 0, 0, 0, 0,
    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
  };

  private XPagesCompile() {}

  static String applyAfterImport(DxlImporter importer, Database db, String type, String name) {
    if (importer == null || db == null || name == null || name.isBlank()) {
      return null;
    }
    if (!XPagesCompiled.isXspType(type)) {
      return null;
    }
    try {
      Optional<Document> live = findDocument(db, type, name);
      if (live.isEmpty()) {
        return null;
      }
      Document doc = live.get();
      if (doc.hasItem("$ClassData0")) {
        return null;
      }
      String dxl = DxlExportOptions.create(db).exportDocument(doc);
      String compiled = withCompiledClasses(dxl, "customcontrol".equals(type));
      if (compiled.equals(dxl) || !XPagesCompiled.hasClassData(compiled)) {
        KyberLog.warn(LOG, "XPage compile skipped type=" + type + " name=" + name);
        return null;
      }
      DxlDesignPatch.importDesign(importer, compiled, db, DxlDesignPatch.Mode.REPLACE);
      KyberLog.info(LOG, "compiled XPages " + type + " name=" + name + " nsf=" + KyberLog.nsf(db));
      return null;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      KyberLog.warn(LOG, "XPage compile failed type=" + type + " name=" + name + " " + message);
      return null;
    }
  }

  static String withCompiledClasses(String dxl, boolean customControl) throws Exception {
    if (dxl == null || dxl.isBlank() || XPagesCompiled.hasClassData(dxl)) {
      return dxl;
    }
    String fileName = XPagesCompiled.fileName(dxl);
    String simple = XPagesCompiled.javaSimpleName(fileName);
    if (simple.isEmpty()) {
      return dxl;
    }
    String xml = fileDataXml(dxl);
    if (xml == null || xml.isBlank()) {
      return dxl;
    }
    String source = generateJava(simple, xml, customControl);
    Map<String, byte[]> classes = compileJava(simple, source);
    return spliceClasses(dxl, simple, classes, customControl);
  }

  static String generateJava(String simple, String xml, boolean customControl) throws Exception {
    PageModel page = PageModel.parse(xml);
    StringBuilder src = new StringBuilder();
    src.append("package xsp;\n\n");
    src.append("public class ").append(simple);
    src.append(" extends com.ibm.xsp.page.compiled.AbstractCompiledPageDispatcher {\n");
    src.append("  public ").append(simple).append("() { super(\"3.0\"); }\n");
    src.append(
        "  protected com.ibm.xsp.page.compiled.AbstractCompiledPage createPage(int pageIndex) {\n");
    src.append("    return new ").append(simple).append("Page();\n");
    src.append("  }\n");
    if (customControl) {
      src.append("  protected boolean isCustomControl() { return true; }\n");
    }
    src.append("  public static class ").append(simple).append("Page");
    src.append(" extends com.ibm.xsp.page.compiled.AbstractCompiledPage {\n");
    src.append(
        "    private static final com.ibm.xsp.page.compiled.AbstractCompiledPage.ComponentInfo[]"
            + " s_infos;\n");
    src.append("    static {\n");
    src.append(
        "      s_infos = new com.ibm.xsp.page.compiled.AbstractCompiledPage.ComponentInfo[] {\n");
    for (int i = 0; i < page.nodes.size(); i++) {
      src.append("        ").append(page.nodes.get(i).infoLiteral());
      src.append(i + 1 == page.nodes.size() ? "\n" : ",\n");
    }
    src.append("      };\n");
    src.append("    }\n");
    src.append("    public ").append(simple).append("Page() { super(0, s_infos); }\n");
    src.append("    public int getComponentForId(String id)");
    src.append(" throws com.ibm.xsp.page.compiled.NoSuchComponentException {\n");
    for (NodeModel node : page.nodes) {
      if (node.controlId != null) {
        src.append("      if (\"")
            .append(escapeJava(node.controlId))
            .append("\".equals(id)) return ");
        src.append(node.index).append(";\n");
      }
    }
    src.append("      return -1;\n");
    src.append("    }\n");
    src.append("    public javax.faces.component.UIComponent createComponent(int id,");
    src.append(" javax.faces.context.FacesContext context,");
    src.append(" javax.faces.component.UIComponent parent,");
    src.append(" com.ibm.xsp.page.compiled.PageExpressionEvaluator evaluator)");
    src.append(" throws com.ibm.xsp.page.compiled.NoSuchComponentException {\n");
    src.append("      switch (id) {\n");
    for (NodeModel node : page.nodes) {
      src.append("        case ").append(node.index).append(": return ").append(node.createMethod);
      src.append("(context, parent, evaluator);\n");
    }
    src.append(
        "        default: throw new com.ibm.xsp.page.compiled.NoSuchComponentException(id);\n");
    src.append("      }\n");
    src.append("    }\n");
    for (NodeModel node : page.nodes) {
      src.append(node.createSource());
    }
    src.append("  }\n");
    src.append("}\n");
    return src.toString();
  }

  static String fileDataXml(String dxl) {
    String raw = rawItem(dxl, "$FileData");
    if (raw == null || raw.isBlank()) {
      return null;
    }
    byte[] decoded;
    try {
      decoded = Base64.getMimeDecoder().decode(raw.replaceAll("\\s", ""));
    } catch (IllegalArgumentException ex) {
      return null;
    }
    int start = indexOf(decoded, "<?xml".getBytes(StandardCharsets.US_ASCII));
    if (start < 0) {
      start = indexOf(decoded, "<xp:".getBytes(StandardCharsets.US_ASCII));
    }
    if (start < 0) {
      return null;
    }
    int end = decoded.length;
    for (int i = start; i < decoded.length; i++) {
      if (decoded[i] == 0) {
        end = i;
        break;
      }
    }
    return new String(decoded, start, end - start, StandardCharsets.UTF_8).trim();
  }

  private static Map<String, byte[]> compileJava(String simple, String source)
      throws IOException, InterruptedException {
    Path javac = JavaDesignCompile.findJavac();
    if (javac == null) {
      throw new IOException("javac is required to compile an XPage");
    }
    List<Path> classpath = xpagesClasspath();
    if (classpath.isEmpty()) {
      throw new IOException("XPages compiler jars are missing");
    }
    Path work = Files.createTempDirectory("kyber-xpage-");
    try {
      Path srcDir = work.resolve("xsp");
      Files.createDirectories(srcDir);
      Path file = srcDir.resolve(simple + ".java");
      Files.writeString(file, source, StandardCharsets.UTF_8);
      List<String> command = new ArrayList<>();
      command.add(javac.toString());
      command.add("-Xlint:-options");
      command.add("--release");
      command.add("17");
      command.add("-cp");
      command.add(joinClasspath(classpath));
      command.add("-d");
      command.add(work.toString());
      command.add(file.toString());
      Process process = new ProcessBuilder(command).directory(work.toFile()).start();
      String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
      if (!process.waitFor(60, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new IOException("javac timed out");
      }
      if (process.exitValue() != 0) {
        throw new IOException("javac failed: " + stderr.trim());
      }
      Map<String, byte[]> classes = new LinkedHashMap<>();
      try (var stream = Files.walk(work)) {
        for (Path path :
            stream.filter(p -> p.getFileName().toString().endsWith(".class")).toList()) {
          classes.put(
              work.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
        }
      }
      if (classes.isEmpty()) {
        throw new IOException("javac produced no XPage class files");
      }
      return classes;
    } finally {
      deleteTree(work);
    }
  }

  private static String spliceClasses(
      String dxl, String simple, Map<String, byte[]> classes, boolean customControl) {
    String page = "xsp/" + simple + "$" + simple + "Page.class";
    String dispatcher = "xsp/" + simple + ".class";
    byte[] pageBytes = classes.get(page);
    byte[] dispatcherBytes = classes.get(dispatcher);
    if (pageBytes == null || dispatcherBytes == null) {
      return dxl;
    }
    StringBuilder items = new StringBuilder();
    if (customControl) {
      items.append(classItems(0, dispatcherBytes));
      items.append(classItems(1, pageBytes));
      items.append(classIndex(simple, true));
    } else {
      items.append(classItems(0, pageBytes));
      items.append(classItems(1, dispatcherBytes));
      items.append(classIndex(simple, false));
    }
    return insertBeforeRootClose(dropClassItems(dxl), items.toString());
  }

  private static String classItems(int index, byte[] classFile) {
    byte[] stored = wrapClass(classFile);
    String encoded =
        Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(stored);
    return "<item name='$ClassSize"
        + index
        + "' sign='true'><number>"
        + classFile.length
        + "</number></item>\n<item name='$ClassData"
        + index
        + "' sign='true'>\n<rawitemdata type='1'>\n"
        + encoded
        + "\n</rawitemdata></item>\n";
  }

  private static String classIndex(String simple, boolean customControl) {
    String page = "WEB-INF/classes/xsp/" + simple + "$" + simple + "Page.class";
    String dispatcher = "WEB-INF/classes/xsp/" + simple + ".class";
    String first = customControl ? dispatcher : page;
    String second = customControl ? page : dispatcher;
    return "<item name='$ClassIndexItem'><textlist><text>"
        + first
        + "</text><text>"
        + second
        + "</text></textlist></item>\n";
  }

  static byte[] wrapClass(byte[] classFile) {
    byte[] out = new byte[CD_HEADER + classFile.length];
    System.arraycopy(CLASS_HEADER, 0, out, 0, CD_HEADER);
    System.arraycopy(classFile, 0, out, CD_HEADER, classFile.length);
    writeU32(out, 8, classFile.length);
    writeU32(out, 26, classFile.length + 18);
    writeU16(out, 30, classFile.length);
    writeU16(out, 32, classFile.length);
    return out;
  }

  private static List<Path> xpagesClasspath() throws IOException {
    List<Path> found = new ArrayList<>();
    addJar(found, findPluginJar("com.ibm.xsp.core_", "lwpd.xsp.core.jar"));
    addJar(found, findPluginJar("com.ibm.xsp.extsn_", "lwpd.xsp.extsn.jar"));
    addJar(found, findPluginJar("com.ibm.xsp.domino_", "lwpd.xsp.domino.jar"));
    addJar(found, findJsfJar());
    return found;
  }

  private static void addJar(List<Path> found, Path jar) {
    if (jar != null && Files.isRegularFile(jar)) {
      found.add(jar);
    }
  }

  private static Path findJsfJar() throws IOException {
    Path plugin = findPluginDir("com.ibm.designer.lib.jsf_");
    if (plugin == null) {
      return null;
    }
    Path jar = plugin.resolve("lib").resolve("jsf.jar");
    return Files.isRegularFile(jar) ? jar : null;
  }

  private static Path findPluginJar(String prefix, String jarName) throws IOException {
    Path plugin = findPluginDir(prefix);
    if (plugin == null) {
      return null;
    }
    Path jar = plugin.resolve(jarName);
    return Files.isRegularFile(jar) ? jar : null;
  }

  private static Path findPluginDir(String prefix) throws IOException {
    for (Path root : pluginRoots()) {
      if (!Files.isDirectory(root)) {
        continue;
      }
      try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root, prefix + "*")) {
        for (Path dir : dirs) {
          if (Files.isDirectory(dir)) {
            return dir;
          }
        }
      }
    }
    return null;
  }

  private static List<Path> pluginRoots() {
    List<Path> roots = new ArrayList<>();
    String exec = System.getenv("Notes_ExecDirectory");
    if (exec != null && !exec.isBlank()) {
      roots.add(Path.of(exec, "osgi", "shared", "eclipse", "plugins"));
    }
    roots.add(Path.of("C:\\Domino\\osgi\\shared\\eclipse\\plugins"));
    roots.add(Path.of("C:\\Program Files\\HCL\\Notes\\osgi\\shared\\eclipse\\plugins"));
    roots.add(Path.of("C:\\Program Files\\HCL\\Notes\\framework\\shared\\eclipse\\plugins"));
    return roots;
  }

  private static String joinClasspath(List<Path> jars) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < jars.size(); i++) {
      if (i > 0) {
        out.append(System.getProperty("path.separator"));
      }
      out.append(jars.get(i));
    }
    return out.toString();
  }

  private static Optional<Document> findDocument(Database db, String type, String name)
      throws Exception {
    if ("customcontrol".equals(type)) {
      return CustomControls.find(db, name).map(CustomControls.Entry::document);
    }
    return db.getDesign().getXPage(name).map(page -> page.getDocument());
  }

  private static String dropClassItems(String dxl) {
    return XPagesCompiled.dropClasses(dxl);
  }

  private static String insertBeforeRootClose(String dxl, String extra) {
    Matcher close = Pattern.compile("(?s)</([A-Za-z][\\w:.-]*)>\\s*$").matcher(dxl);
    if (!close.find()) {
      return dxl + extra;
    }
    return dxl.substring(0, close.start()) + extra + dxl.substring(close.start());
  }

  private static String rawItem(String dxl, String name) {
    Matcher item =
        Pattern.compile(
                "(?is)<item\\s+name=(['\"])"
                    + Pattern.quote(name)
                    + "\\1[^>]*>\\s*<rawitemdata\\b[^>]*>(.*?)</rawitemdata>")
            .matcher(dxl);
    return item.find() ? item.group(2) : null;
  }

  private static int indexOf(byte[] bytes, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= bytes.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (bytes[i + j] != needle[j]) {
          continue outer;
        }
      }
      return i;
    }
    return -1;
  }

  private static void writeU16(byte[] bytes, int offset, int value) {
    bytes[offset] = (byte) (value & 0xFF);
    bytes[offset + 1] = (byte) ((value >> 8) & 0xFF);
  }

  private static void writeU32(byte[] bytes, int offset, int value) {
    bytes[offset] = (byte) (value & 0xFF);
    bytes[offset + 1] = (byte) ((value >> 8) & 0xFF);
    bytes[offset + 2] = (byte) ((value >> 16) & 0xFF);
    bytes[offset + 3] = (byte) ((value >> 24) & 0xFF);
  }

  private static String escapeJava(String value) {
    return value.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static void deleteTree(Path root) throws IOException {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (var stream = Files.walk(root)) {
      List<Path> paths = stream.sorted((a, b) -> b.compareTo(a)).toList();
      for (Path path : paths) {
        Files.deleteIfExists(path);
      }
    }
  }

  private static final class PageModel {
    final List<NodeModel> nodes = new ArrayList<>();

    static PageModel parse(String xml) throws Exception {
      var doc = DxlXml.parse(xml);
      Element root = doc.getDocumentElement();
      if (root == null) {
        throw new IOException("XPage source has no root");
      }
      PageModel page = new PageModel();
      NodeModel view = NodeModel.view(0);
      page.nodes.add(view);
      walk(root, view, page);
      return page;
    }

    private static void walk(Node parent, NodeModel owner, PageModel page) throws IOException {
      NodeList children = parent.getChildNodes();
      for (int i = 0; i < children.getLength(); i++) {
        Node child = children.item(i);
        if (child.getNodeType() == Node.TEXT_NODE
            || child.getNodeType() == Node.CDATA_SECTION_NODE) {
          String text = child.getTextContent();
          if (text == null || text.isBlank()) {
            continue;
          }
          NodeModel node = NodeModel.markup(page.nodes.size(), text.trim());
          owner.children.add(node.index);
          page.nodes.add(node);
          continue;
        }
        if (child.getNodeType() != Node.ELEMENT_NODE) {
          continue;
        }
        Element el = (Element) child;
        String tag = local(el);
        if (tag.startsWith("this.")) {
          continue;
        }
        String className = CONTROLS.get(tag);
        if (className == null) {
          throw new IOException("XPage compile does not support <" + tag + ">");
        }
        NodeModel node =
            NodeModel.control(
                page.nodes.size(),
                tag,
                className,
                controlValue(el),
                attr(el, "id"),
                attr(el, "itemLabel"),
                attr(el, "itemValue"));
        owner.children.add(node.index);
        page.nodes.add(node);
        walk(el, node, page);
      }
    }
  }

  private static final class NodeModel {
    final int index;
    final String createMethod;
    final String kind;
    final String className;
    final String value;
    final String controlId;
    final String itemLabel;
    final String itemValue;
    final List<Integer> children = new ArrayList<>();

    private NodeModel(
        int index,
        String createMethod,
        String kind,
        String className,
        String value,
        String controlId,
        String itemLabel,
        String itemValue) {
      this.index = index;
      this.createMethod = createMethod;
      this.kind = kind;
      this.className = className;
      this.value = value;
      this.controlId = controlId;
      this.itemLabel = blankToNull(itemLabel);
      this.itemValue = blankToNull(itemValue);
    }

    static NodeModel view(int index) {
      return new NodeModel(index, "createView", "view", null, null, null, null, null);
    }

    static NodeModel markup(int index, String value) {
      return new NodeModel(index, "createMarkup" + index, "markup", null, value, null, null, null);
    }

    static NodeModel control(
        int index,
        String kind,
        String className,
        String value,
        String id,
        String itemLabel,
        String itemValue) {
      return new NodeModel(
          index,
          "createControl" + index,
          kind,
          className,
          value,
          blankToNull(id),
          itemLabel,
          itemValue);
    }

    String infoLiteral() {
      if ("markup".equals(kind)) {
        return "com.ibm.xsp.page.compiled.AbstractCompiledPage.ComponentInfo.EMPTY_MARKUP";
      }
      if (children.isEmpty()) {
        return "com.ibm.xsp.page.compiled.AbstractCompiledPage.ComponentInfo.EMPTY_NORMAL";
      }
      StringBuilder ids = new StringBuilder("new int[] {");
      for (int i = 0; i < children.size(); i++) {
        if (i > 0) {
          ids.append(", ");
        }
        ids.append(children.get(i));
      }
      ids.append("}");
      return "new com.ibm.xsp.page.compiled.AbstractCompiledPage.ComponentInfo(false, " + ids + ")";
    }

    String createSource() {
      StringBuilder src = new StringBuilder();
      src.append("    private javax.faces.component.UIComponent ").append(createMethod);
      src.append("(javax.faces.context.FacesContext context,");
      src.append(" javax.faces.component.UIComponent parent,");
      src.append(" com.ibm.xsp.page.compiled.PageExpressionEvaluator evaluator) {\n");
      if ("view".equals(kind)) {
        src.append("      com.ibm.xsp.component.UIViewRootEx2 result =");
        src.append(" new com.ibm.xsp.component.UIViewRootEx2();\n");
        src.append("      initViewRoot(result);\n");
        src.append("      return result;\n");
      } else if ("markup".equals(kind)) {
        src.append(
            "      javax.faces.component.UIOutput result = new"
                + " javax.faces.component.UIOutput();\n");
        src.append("      result.setValue(\"").append(escapeJava(value)).append("\");\n");
        src.append("      return result;\n");
      } else {
        src.append("      ").append(className).append(" result = new ").append(className);
        src.append("();\n");
        if (controlId != null) {
          src.append("      result.setId(\"").append(escapeJava(controlId)).append("\");\n");
        }
        if (value != null && VALUE_TAGS.contains(kind)) {
          src.append("      result.setValue(\"").append(escapeJava(value)).append("\");\n");
        }
        if ("selectItem".equals(kind)) {
          if (itemLabel != null) {
            src.append("      result.setItemLabel(\"")
                .append(escapeJava(itemLabel))
                .append("\");\n");
          }
          if (itemValue != null) {
            src.append("      result.setItemValue(\"")
                .append(escapeJava(itemValue))
                .append("\");\n");
          }
        }
        src.append("      return result;\n");
      }
      src.append("    }\n");
      return src.toString();
    }
  }

  private static String local(Element el) {
    String name = el.getLocalName() != null ? el.getLocalName() : el.getTagName();
    int colon = name.indexOf(':');
    return colon >= 0 ? name.substring(colon + 1) : name;
  }

  private static String attr(Element el, String name) {
    if (el.hasAttribute(name)) {
      return el.getAttribute(name);
    }
    return null;
  }

  private static String controlValue(Element el) {
    String value = attr(el, "value");
    if (value != null && !value.isBlank()) {
      return value;
    }
    NodeList children = el.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child.getNodeType() != Node.ELEMENT_NODE) {
        continue;
      }
      if ("this.value".equals(local((Element) child))) {
        String text = child.getTextContent();
        return text == null || text.isBlank() ? null : text.trim();
      }
    }
    return value;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
