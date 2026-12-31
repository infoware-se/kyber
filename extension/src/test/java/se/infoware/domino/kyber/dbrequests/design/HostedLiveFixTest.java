package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Attachment;
import com.hcl.domino.data.CollectionColumn;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.DbDesign;
import com.hcl.domino.design.ImageResource;
import com.hcl.domino.design.SharedColumn;
import com.hcl.domino.design.View;
import com.hcl.domino.design.XPage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class HostedLiveFixTest {

  @Test
  void jarEntriesRejectZipSlipNames() throws Exception {
    assertNull(JavaDesignCompile.safeJarEntry("../Escape.java"));
    assertNull(JavaDesignCompile.safeJarEntry("/abs/Escape.java"));
    assertNull(JavaDesignCompile.safeJarEntry("C:\\Escape.java"));
    assertEquals("pkg/Keep.java", JavaDesignCompile.safeJarEntry("pkg/Keep.java"));
    byte[] slipped =
        JavaDesignCompile.packJar(
            Map.of("../Escape.java", "class Escape {}".getBytes(StandardCharsets.UTF_8)));
    assertTrue(JavaDesignCompile.readJar(slipped).isEmpty());
    byte[] kept =
        JavaDesignCompile.packJar(
            Map.of("Keep.java", "class Keep {}".getBytes(StandardCharsets.UTF_8)));
    assertEquals(1, JavaDesignCompile.readJar(kept).size());
  }

  @Test
  void compileWorkStaysInsideAnOwnerOnlyDirectory() throws Exception {
    Path dir = JavaCompileWork.tempDirectory("kyber-test-");
    Path file = JavaCompileWork.tempFile("kyber-test-", ".jar");
    try {
      assertTrue(Files.isDirectory(dir));
      assertTrue(Files.isRegularFile(file));
      assertEquals(dir.resolve("Keep.java"), JavaCompileWork.inside(dir, "Keep.java"));
      JavaCompileWork.writeSource(dir.resolve("Keep.java"), "class Keep {}");
      JavaCompileWork.writeBytes(file, new byte[] {1, 2, 3});
      JavaCompileWork.createDirectory(dir.resolve("xsp"));
      assertThrows(Exception.class, () -> JavaCompileWork.writeBytes(null, new byte[] {1}));
      assertThrows(Exception.class, () -> JavaCompileWork.inside(dir, "../Escape.java"));
      assertThrows(Exception.class, () -> JavaCompileWork.inside(null, "Keep.java"));
      assertThrows(Exception.class, () -> JavaCompileWork.createDirectory(null));
      JavaCompileWork.deleteTree(dir);
      JavaCompileWork.deleteTree(file);
      JavaCompileWork.deleteTree(null);
    } finally {
      Files.deleteIfExists(file);
      JavaCompileWork.deleteTree(dir);
    }
  }

  @Test
  void signatureRepairReadsTheLiveNote() {
    String dxl =
        "<outline name='ProbeOutline'><updatedby><name>CN=Writer</name></updatedby></outline>";
    Document signed =
        document(Map.of("isSigned", args -> true, "getSigner", args -> "CN=Dantooine"));
    assertTrue(SignatureDxlFix.restoreExportedDxl(signed, dxl).contains("CN=Dantooine"));
    Document verified =
        document(
            Map.of(
                "isSigned",
                args -> false,
                "hasItem",
                args -> "$Signature".equals(args[0]),
                "getSigner",
                args -> "",
                "verifySignature",
                args -> signature("CN=Verified")));
    assertTrue(SignatureDxlFix.restoreExportedDxl(verified, dxl).contains("CN=Verified"));
    Document session =
        document(
            Map.of(
                "isSigned",
                args -> true,
                "getSigner",
                args -> {
                  throw new IllegalStateException("no signer");
                },
                "verifySignature",
                args -> {
                  throw new IllegalStateException("verify failed");
                },
                "getParentDatabase",
                args -> database(Map.of("getParentDominoClient", a -> client("CN=Session")))));
    assertTrue(SignatureDxlFix.restoreExportedDxl(session, dxl).contains("CN=Session"));
    Document unsigned = document(Map.of("isSigned", args -> false, "hasItem", args -> false));
    assertEquals(dxl, SignatureDxlFix.restoreExportedDxl(unsigned, dxl));
    Document leftover =
        document(
            Map.of(
                "isSigned",
                args -> false,
                "hasItem",
                args -> "$Signature".equals(args[0]),
                "verifySignature",
                args -> {
                  throw new IllegalStateException("bad signature");
                }));
    assertEquals(dxl, SignatureDxlFix.restoreExportedDxl(leftover, dxl));
    Document broken =
        document(
            Map.of(
                "isSigned",
                args -> {
                  throw new IllegalStateException("closed");
                }));
    assertEquals(dxl, SignatureDxlFix.restoreExportedDxl(broken, dxl));
    assertEquals(
        "<page><wassignedby/></page>",
        SignatureDxlFix.restoreExportedDxl(signed, "<page><wassignedby/></page>"));
  }

  @Test
  void imageAndColumnRepairsRunAgainstAFakeDatabase() {
    AtomicReference<String> mime = new AtomicReference<>();
    Document imageDoc =
        document(
            Map.of(
                "hasItem",
                args -> mime.get() != null && "$MimeType".equals(args[0]),
                "replaceItemValue",
                args -> {
                  if ("$MimeType".equals(args[0])) {
                    mime.set(String.valueOf(args[1]));
                  }
                  return null;
                }));
    ImageResource image = fake(ImageResource.class, Map.of("getDocument", args -> imageDoc));
    Database db =
        database(
            Map.of(
                "getDesign",
                args ->
                    design(
                        Map.of(
                            "getImageResource",
                            a -> Optional.of(image),
                            "getView",
                            a -> Optional.of(view("Subject")),
                            "getSharedColumn",
                            a -> Optional.of(shared("Subject")),
                            "getFolder",
                            a -> Optional.empty()))));
    String png = "<imageresource name='ProbePng.png'><png>iVBORw0KGgo=</png></imageresource>";
    assertNull(ImageDxlFix.applyAfterImport(null, db, "ProbePng.png", png));
    assertEquals("image/png", mime.get());
    Database missing =
        database(
            Map.of("getDesign", args -> design(Map.of("getImageResource", a -> Optional.empty()))));
    assertTrue(
        ImageDxlFix.applyAfterImport(null, missing, "Missing.png", png).contains("not resolved"));
    String view =
        "<view name='ProbeView'><column itemname='Subject'><code event='value'><formula>Subject"
            + "</formula></code></column></view>";
    assertNull(SharedColumnDxlFix.applyAfterImport(db, "view", "ProbeView", view));
    assertNull(SharedColumnDxlFix.applyAfterImport(db, "sharedcolumn", "ProbeColumn", view));
    assertTrue(
        SharedColumnDxlFix.restoreExportedDxl(
                db, "view", "ProbeView", "<view><column itemname='Subject'></column></view>")
            .contains("formula"));
    Database unresolved =
        database(
            Map.of(
                "getDesign",
                args ->
                    design(
                        Map.of(
                            "getView",
                            a -> Optional.empty(),
                            "getFolder",
                            a -> Optional.empty()))));
    assertTrue(
        SharedColumnDxlFix.applyAfterImport(unresolved, "view", "Missing", view)
            .contains("not resolved"));
    assertEquals(view, SharedColumnDxlFix.restoreExportedDxl(unresolved, "view", "Missing", view));
  }

  @Test
  void javaCompileWritesJarsOnAFakeAgent() throws Exception {
    if (JavaDesignCompile.findJavac() == null) {
      return;
    }
    Map<String, byte[]> files = new HashMap<>();
    Document doc =
        document(
            Map.of(
                "getAttachment",
                args -> {
                  byte[] bytes = files.get(String.valueOf(args[0]));
                  return bytes == null ? Optional.empty() : Optional.of(attachment(bytes));
                },
                "removeAttachment",
                args -> {
                  files.remove(String.valueOf(args[0]));
                  return null;
                },
                "attachFile",
                args -> {
                  try {
                    files.put(
                        String.valueOf(args[1]),
                        Files.readAllBytes(Path.of(String.valueOf(args[0]))));
                  } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                  }
                  return null;
                }));
    com.hcl.domino.design.ScriptLibrary lib =
        fake(com.hcl.domino.design.ScriptLibrary.class, Map.of("getDocument", args -> doc));
    Database db =
        database(
            Map.of("getDesign", args -> design(Map.of("getScriptLibrary", a -> Optional.of(lib)))));
    String dxl =
        "<scriptlibrary name='ProbePlain'><code event='library'><javaproject"
            + " class='ProbePlain.class'><java name='ProbePlain.java'>public class ProbePlain {"
            + " public static int n() { return 1; } }</java></javaproject></code></scriptlibrary>";
    assertNull(JavaDesignCompile.applyAfterImport(db, "scriptlibrary", "ProbePlain", dxl));
    assertTrue(JavaDesignCompile.hasCompiledClasses(files.get(JavaDesignCompile.OBJECT_JAR)));
    String exported = "<scriptlibrary name='ProbePlain'><code event='library'/></scriptlibrary>";
    String restored =
        JavaDesignCompile.restoreExportedDxl(db, "scriptlibrary", "ProbePlain", exported);
    assertTrue(restored.contains(JavaDesignCompile.OBJECT_JAR));
    Database missing =
        database(
            Map.of("getDesign", args -> design(Map.of("getScriptLibrary", a -> Optional.empty()))));
    assertTrue(
        JavaDesignCompile.applyAfterImport(missing, "scriptlibrary", "Missing", dxl)
            .contains("missing"));
    assertEquals(
        exported,
        JavaDesignCompile.restoreExportedDxl(missing, "scriptlibrary", "Missing", exported));
  }

  @Test
  void compileListsUncompiledXPagesAndCompileRepairUsesTheLiveNote() throws Exception {
    Document compiled = document(Map.of("hasItem", args -> "$ClassData0".equals(args[0])));
    Document missing =
        document(Map.of("hasItem", args -> false, "getParentDatabase", args -> null));
    XPage ready =
        fake(XPage.class, Map.of("getTitle", args -> "Ready.xsp", "getDocument", args -> compiled));
    XPage gap =
        fake(XPage.class, Map.of("getTitle", args -> "Gap.xsp", "getDocument", args -> missing));
    Database db =
        database(
            Map.of(
                "getDesign",
                args ->
                    design(
                        Map.of(
                            "getXPages",
                            a -> Stream.of(ready, gap),
                            "getXPage",
                            a -> Optional.of(gap))),
                "getAllNoteIds",
                args -> emptyIds()));
    assertEquals(0, CompileDesign.uncompiledXPages(null).size());
    assertEquals(1, CompileDesign.uncompiledXPages(db).size());
    assertNull(XPagesCompile.applyAfterImport(null, db, "xpage", "Gap.xsp"));
    Database present =
        database(Map.of("getDesign", args -> design(Map.of("getXPage", a -> Optional.of(ready)))));
    assertNull(XPagesCompile.applyAfterImport(importer(), present, "xpage", "Ready.xsp"));
    assertNull(XPagesCompile.applyAfterImport(importer(), present, "form", "Ready.xsp"));
    assertNull(XPagesCompile.applyAfterImport(importer(), db, "xpage", "Gap.xsp"));
  }

  @Test
  void xpageCompilerCoversMarkupBranchesAndFileDataErrors() throws Exception {
    assertNull(XPagesCompile.fileDataXml("<note/>"));
    assertNull(
        XPagesCompile.fileDataXml(
            "<note><item name='$FileData'><rawitemdata>@@@</rawitemdata></item></note>"));
    String xml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <xp:view xmlns:xp="http://www.ibm.com/xsp/core">
          <!-- skip -->
          <xp:panel>
            <xp:label value="Name"></xp:label>
            <xp:inputTextarea id="area1"></xp:inputTextarea>
            <xp:checkBox value="yes"></xp:checkBox>
            <xp:radio></xp:radio>
            <xp:listBox></xp:listBox>
            <xp:link value="Home"></xp:link>
            <xp:br></xp:br>
            <xp:span>Hi</xp:span>
            <xp:image></xp:image>
            <xp:table><xp:tr><xp:td></xp:td></xp:tr></xp:table>
            <xp:selectItems></xp:selectItems>
            <xp:this.value>ignored</xp:this.value>
          </xp:panel>
        </xp:view>
        """;
    String java = XPagesCompile.generateJava("ProbeTags", xml, false);
    assertTrue(java.contains("XspInputTextarea"));
    assertTrue(java.contains("UISelectItemsEx"));
    assertTrue(java.contains("XspLineBreak"));
    assertThrows(
        Exception.class,
        () ->
            XPagesCompile.generateJava(
                "Bad",
                "<xp:view xmlns:xp=\"http://www.ibm.com/xsp/core\"><xp:unknown/></xp:view>",
                false));
    assertEquals("<note/>", XPagesCompile.withCompiledClasses("<note/>", false));
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    assertEquals(starter, XPagesCompile.withCompiledClasses(starter, false));
  }

  @Test
  void compiledXPageHelpersCoverRemainingWriteBranches() throws Exception {
    assertEquals("", XPagesCompiled.xspFileName(" "));
    assertEquals("Folder/Page.xsp", XPagesCompiled.xspFileName("Folder\\Page"));
    assertEquals("Page", XPagesCompiled.javaSimpleName("dir/page.xsp"));
    assertEquals("", XPagesCompiled.javaSimpleName(".xsp"));
    assertEquals("keep", XPagesCompiled.dropClasses("keep"));
    String live = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    assertEquals(null, XPagesCompiled.prepareWrite(null, live));
    String noSource =
        "<note class='form' name='Probe.xsp'><item"
            + " name='$TITLE'><text>Probe.xsp</text></item></note>";
    String restored = XPagesCompiled.prepareWrite(noSource, live);
    assertTrue(XPagesCompiled.hasClassData(restored));
    String namedNoXsp = XPagesCompiled.withFileName(live, "IssueProbe");
    assertEquals("IssueProbe.xsp", XPagesCompiled.fileName(namedNoXsp));
    assertEquals(live, XPagesCompiled.withFileName(live, " "));
  }

  @Test
  void cdFileDataHelpersCoverMissingItems() {
    assertNull(CdFileData.fileData(null));
    assertNull(CdFileData.fileData("<note/>"));
    assertEquals(-1, CdFileData.indexOfItem(null, "$FileData"));
    assertEquals(0, CdFileData.xmlEnd(null));
    assertEquals(0, CdFileData.decode(null).length);
    assertNull(CdFileData.padPrefix(null, 42, new byte[] {1}));
    byte[] raw = new byte[50];
    assertNull(CdFileData.padPrefix(raw, 42, new byte[20]));
  }

  private static Document document(Map<String, Function<Object[], Object>> methods) {
    Map<String, Function<Object[], Object>> all = new LinkedHashMap<>(methods);
    all.putIfAbsent("sign", args -> null);
    all.putIfAbsent("save", args -> null);
    all.putIfAbsent("replaceItemValue", args -> null);
    return fake(Document.class, all);
  }

  private static Database database(Map<String, Function<Object[], Object>> methods) {
    return fake(Database.class, methods);
  }

  private static DbDesign design(Map<String, Function<Object[], Object>> methods) {
    return fake(DbDesign.class, methods);
  }

  private static DominoClient client(String id) {
    return fake(DominoClient.class, Map.of("getIDUserName", args -> id));
  }

  private static Document.SignatureData signature(String signer) {
    return fake(Document.SignatureData.class, Map.of("getSigner", args -> signer));
  }

  private static View view(String formula) {
    CollectionColumn column =
        fake(
            CollectionColumn.class,
            Map.of("getFormula", args -> formula, "setFormula", args -> null));
    Document doc = document(Map.of());
    return fake(
        View.class,
        Map.of(
            "getColumns",
            args -> List.of(column),
            "getDocument",
            args -> doc,
            "save",
            args -> true));
  }

  private static SharedColumn shared(String formula) {
    CollectionColumn column =
        fake(CollectionColumn.class, Map.of("getFormula", args -> "", "setFormula", args -> null));
    Document doc = document(Map.of());
    return fake(
        SharedColumn.class,
        Map.of("getColumn", args -> column, "getDocument", args -> doc, "save", args -> true));
  }

  private static Attachment attachment(byte[] bytes) {
    return fake(
        Attachment.class, Map.of("getInputStream", args -> new ByteArrayInputStream(bytes)));
  }

  private static IDTable emptyIds() {
    return fake(
        IDTable.class,
        Map.of("isEmpty", args -> true, "iterator", args -> new ArrayList<Integer>().iterator()));
  }

  private static com.hcl.domino.dxl.DxlImporter importer() {
    return fake(com.hcl.domino.dxl.DxlImporter.class, Map.of());
  }

  @SuppressWarnings("unchecked")
  private static <T> T fake(Class<T> type, Map<String, Function<Object[], Object>> methods) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                  case "toString" -> type.getSimpleName();
                  case "hashCode" -> System.identityHashCode(proxy);
                  case "equals" -> proxy == args[0];
                  default -> null;
                };
              }
              Function<Object[], Object> fn = methods.get(method.getName());
              if (fn != null) {
                Object value = fn.apply(args == null ? new Object[0] : args);
                if (value == null && method.getReturnType() == type) {
                  return proxy;
                }
                if (value == null && method.getReturnType() == Document.class) {
                  return proxy instanceof Document ? proxy : null;
                }
                return value;
              }
              Class<?> rt = method.getReturnType();
              if (rt == boolean.class) {
                return false;
              }
              if (rt == int.class) {
                return 0;
              }
              if (rt == Optional.class) {
                return Optional.empty();
              }
              if (rt == Stream.class) {
                return Stream.empty();
              }
              if (rt == List.class) {
                return List.of();
              }
              if (rt == type) {
                return proxy;
              }
              return null;
            });
  }
}
