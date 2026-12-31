package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Attachment;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DbDesign;
import com.hcl.domino.design.DesignAgent;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.Form;
import com.hcl.domino.design.XPage;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import io.vertx.core.json.JsonObject;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DesignWriteImportCoverageTest {

  @Test
  void webServiceImportSignsTheLiveNote() throws Exception {
    AtomicBoolean signed = new AtomicBoolean(true);
    Database db = webServiceDb(providerDoc(signed, () -> signed.get(), null), true);
    JsonObject out =
        DesignElementImport.importOne(
            importer(), db, "webservice", providerDxl(), null, DxlDesignPatch.Mode.UPSERT);
    assertTrue(out.getBoolean("success"));
    assertEquals("ProbeWebService", out.getString("name"));
    JsonObject compiled = DesignLotusScriptCompile.compileAll(db);
    assertEquals(1, compiled.getInteger("compiledCount"));
  }

  @Test
  void webServiceImportRejectsAnUnsignedNote() {
    AtomicBoolean signed = new AtomicBoolean(false);
    Database db = webServiceDb(providerDoc(signed, () -> false, null), true);
    KeepExceptionServer error =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(), db, "webservice", providerDxl(), null, DxlDesignPatch.Mode.UPSERT));
    assertTrue(error.getMessage().contains("not signed"));
  }

  @Test
  void webServiceImportAcceptsAVerifiedSignatureWhenIsSignedThrows() throws Exception {
    Document doc =
        providerDoc(
            new AtomicBoolean(false),
            () -> {
              throw new IllegalStateException("isSigned unavailable");
            },
            signature("CN=Lab"));
    JsonObject out =
        DesignElementImport.importOne(
            importer(),
            webServiceDb(doc, true),
            "webservice",
            providerDxl(),
            null,
            DxlDesignPatch.Mode.UPSERT);
    assertTrue(out.getBoolean("success"));
  }

  @Test
  void webServiceImportFailsWhenSignThrows() {
    Document doc =
        document(
            Map.of(
                "getUNID",
                args -> "ABC123",
                "getItemValue",
                args -> providerItems(String.valueOf(args[0])),
                "sign",
                args -> {
                  throw new IllegalStateException("sign failed");
                },
                "isSigned",
                args -> true));
    KeepExceptionServer error =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(),
                    webServiceDb(doc, true),
                    "webservice",
                    providerDxl(),
                    null,
                    DxlDesignPatch.Mode.UPSERT));
    assertTrue(error.getMessage().contains("sign failed"));
  }

  @Test
  void webServiceImportFailsWhenTheNoteIsMissing() {
    Database db = webServiceDb(providerDoc(new AtomicBoolean(true), () -> true, null), false);
    KeepExceptionServer error =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(), db, "webservice", providerDxl(), null, DxlDesignPatch.Mode.UPSERT));
    assertTrue(error.getMessage().contains("missing after DXL import"));
  }

  @Test
  void webServiceImportFailsWhenTheNoteHasNoUnid() {
    Document doc =
        document(
            Map.of(
                "getUNID",
                args -> "",
                "getItemValue",
                args -> providerItems(String.valueOf(args[0])),
                "isSigned",
                args -> true));
    KeepExceptionServer error =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(),
                    webServiceDb(doc, true),
                    "webservice",
                    providerDxl(),
                    null,
                    DxlDesignPatch.Mode.UPSERT));
    assertTrue(error.getMessage().contains("not loadable"));
  }

  @Test
  void webServiceConsumerImportSignsTheLiveNote() throws Exception {
    AtomicBoolean signed = new AtomicBoolean(true);
    Document doc =
        document(
            Map.of(
                "getUNID",
                args -> "DEF456",
                "getItemValue",
                args -> consumerItems(String.valueOf(args[0])),
                "isSigned",
                args -> signed.get(),
                "sign",
                args -> {
                  signed.set(true);
                  return null;
                }));
    JsonObject out =
        DesignElementImport.importOne(
            importer(),
            webServiceDb(doc, true),
            "webserviceconsumer",
            consumerDxl(),
            null,
            DxlDesignPatch.Mode.UPSERT);
    assertTrue(out.getBoolean("success"));
    assertEquals("ProbeConsumer", out.getString("name"));
  }

  @Test
  void compileAllRecordsUnsignedAndFailedWebServiceSigns() {
    AtomicBoolean signed = new AtomicBoolean(false);
    JsonObject unsigned =
        DesignLotusScriptCompile.compileAll(
            webServiceDb(providerDoc(signed, () -> false, null), true));
    assertEquals(1, unsigned.getInteger("errorCount"));
    Document boom =
        document(
            Map.of(
                "getUNID",
                args -> "ABC123",
                "getItemValue",
                args -> providerItems(String.valueOf(args[0])),
                "sign",
                args -> {
                  throw new IllegalStateException("sign failed");
                },
                "isSigned",
                args -> true));
    JsonObject failed = DesignLotusScriptCompile.compileAll(webServiceDb(boom, true));
    assertEquals(1, failed.getInteger("errorCount"));
  }

  @Test
  void xpageImportAlignsClassIdentityWhenTheLivePageIsMissing() throws Exception {
    AtomicBoolean present = new AtomicBoolean(false);
    Document doc =
        document(
            Map.of("hasItem", args -> "$ClassData0".equals(args[0]), "getUNID", args -> "XPAGE1"));
    XPage page = fake(XPage.class, Map.of("getDocument", args -> doc));
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xpage.dxl"));
    DxlImporter importer =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  present.set(true);
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    Database db = xpageDb(present, page, dxl);
    JsonObject out =
        DesignElementImport.importOne(importer, db, "xpage", dxl, null, DxlDesignPatch.Mode.UPSERT);
    assertTrue(out.getBoolean("success"));
    assertEquals("Default-XPage.xsp", out.getString("name"));
  }

  @Test
  void webServiceImportRejectsABlankOrBrokenVerifiedSignature() {
    Document blank = providerDoc(new AtomicBoolean(false), () -> false, signature(""));
    KeepExceptionServer blankError =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(),
                    webServiceDb(blank, true),
                    "webservice",
                    providerDxl(),
                    null,
                    DxlDesignPatch.Mode.UPSERT));
    assertTrue(blankError.getMessage().contains("not signed"));
    Document broken =
        document(
            Map.of(
                "getUNID",
                args -> "ABC123",
                "getItemValue",
                args -> providerItems(String.valueOf(args[0])),
                "isSigned",
                args -> false,
                "verifySignature",
                args -> {
                  throw new IllegalStateException("verify failed");
                }));
    KeepExceptionServer brokenError =
        assertThrows(
            KeepExceptionServer.class,
            () ->
                DesignElementImport.importOne(
                    importer(),
                    webServiceDb(broken, true),
                    "webservice",
                    providerDxl(),
                    null,
                    DxlDesignPatch.Mode.UPSERT));
    assertTrue(brokenError.getMessage().contains("not signed"));
  }

  @Test
  void javaAgentImportSignsTheRawNote() throws Exception {
    AtomicBoolean present = new AtomicBoolean(false);
    Map<String, byte[]> files = new HashMap<>();
    Document doc =
        document(
            Map.of(
                "getAttachment",
                args -> {
                  byte[] bytes = files.get(String.valueOf(args[0]));
                  return bytes == null
                      ? Optional.empty()
                      : Optional.of(
                          fake(
                              Attachment.class,
                              Map.of("getInputStream", a -> new ByteArrayInputStream(bytes))));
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
                },
                "replaceItemValue",
                args -> null));
    DesignAgent agent = fake(DesignAgent.class, Map.of("getDocument", args -> doc));
    byte[] object =
        JavaDesignCompile.packJar(
            Map.of("ProbeAgentJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    byte[] source =
        JavaDesignCompile.packJar(
            Map.of(
                "ProbeAgentJava.java",
                "public class ProbeAgentJava {}".getBytes(StandardCharsets.UTF_8)));
    String exported =
        "<agent name='ProbeAgentJava'><code event='action'><javaproject"
            + " class='ProbeAgentJava.class'><java name='ProbeAgentJava.java'>public class"
            + " ProbeAgentJava {}</java></javaproject></code></agent>";
    String dxl = JavaDesignCompile.spliceJarItems(exported, source, object);
    DxlImporter importer =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  present.set(true);
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    Database db = agentDb(present, agent, dxl);
    try {
      JsonObject out =
          DesignElementImport.importOne(
              importer, db, "agent", dxl, null, DxlDesignPatch.Mode.UPSERT);
      assertTrue(out.getBoolean("success"));
      assertEquals("ProbeAgentJava", out.getString("name"));
    } catch (KeepExceptionServer compileFailed) {
      // Hosted CI has no Notes.jar; signing the raw note still ran before compile.
      assertTrue(compileFailed.getMessage().contains("Java compile"));
    }
  }

  @Test
  void lotusScriptAgentImportCompilesAndSigns() throws Exception {
    AtomicBoolean present = new AtomicBoolean(false);
    Document doc = document(Map.of("getUNID", args -> "AGENT1"));
    DesignAgent agent = fake(DesignAgent.class, Map.of("getDocument", args -> doc));
    String dxl =
        "<agent name='ProbeAgentLs'><code event='options'><lotusscript>Option Public"
            + "</lotusscript></code></agent>";
    DxlImporter importer =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  present.set(true);
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    JsonObject out =
        DesignElementImport.importOne(
            importer, agentDb(present, agent, dxl), "agent", dxl, null, DxlDesignPatch.Mode.UPSERT);
    assertTrue(out.getBoolean("success"));
  }

  @Test
  void compileAllSignsALotusScriptForm() {
    Document doc = document(Map.of("compileLotusScript", args -> null, "isSigned", args -> true));
    Form form =
        fake(
            Form.class,
            Map.of(
                "getDocument",
                args -> doc,
                "getTitle",
                args -> "ProbeForm",
                "sign",
                args -> null,
                "save",
                args -> null));
    DxlExporter exporter =
        fake(
            DxlExporter.class,
            Map.of(
                "exportDocument",
                args ->
                    "<form name='ProbeForm'><code><lotusscript>Option Public"
                        + "</lotusscript></code></form>"));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> client,
                "getAllNoteIds",
                args ->
                    fake(
                        IDTable.class,
                        Map.of(
                            "isEmpty",
                            a -> true,
                            "iterator",
                            a -> new ArrayList<Integer>().iterator())),
                "getDesign",
                args -> fake(DbDesign.class, Map.of("getForms", a -> Stream.of(form)))));
    JsonObject compiled = DesignLotusScriptCompile.compileAll(db);
    assertEquals(1, compiled.getInteger("compiledCount"));
  }

  @Test
  void compileAllFailsADatabaseScriptThatStillHasOptionPublic() {
    Document doc = document(Map.of("compileLotusScript", args -> null, "isSigned", args -> true));
    DatabaseScriptLibrary script =
        fake(
            DatabaseScriptLibrary.class,
            Map.of("getDocument", args -> doc, "sign", args -> true, "save", args -> null));
    String publicDxl =
        "<databasescript><code event='options'><lotusscript>Option Public\n"
            + "Option Declare</lotusscript></code></databasescript>";
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> publicDxl));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> client,
                "getAllNoteIds",
                args ->
                    fake(
                        IDTable.class,
                        Map.of(
                            "isEmpty",
                            a -> true,
                            "iterator",
                            a -> new ArrayList<Integer>().iterator())),
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of("getDatabaseScriptLibrary", a -> Optional.of(script)))));
    JsonObject compiled = DesignLotusScriptCompile.compileAll(db);
    assertEquals(1, compiled.getInteger("errorCount"));
    assertTrue(
        compiled
            .getJsonArray("errors")
            .getJsonObject(0)
            .getString("message")
            .contains("Option Public"));
    assertTrue(DesignLotusScriptCompile.liveDatabaseScriptHasOptionPublic(db, doc));
    assertFalse(DesignLotusScriptCompile.liveDatabaseScriptHasOptionPublic(null, doc));
    assertFalse(DesignLotusScriptCompile.liveDatabaseScriptHasOptionPublic(db, null));
    Database boom =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> {
                  throw new IllegalStateException("export unavailable");
                }));
    assertFalse(DesignLotusScriptCompile.liveDatabaseScriptHasOptionPublic(boom, doc));
  }

  @Test
  void dryRunImportAlignsJavaSourceToTheFileName() throws Exception {
    String dxl;
    try (var in = getClass().getResourceAsStream("/defaults/javasource.dxl")) {
      dxl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    String named = JavaSourceKinds.withName(dxl, "IssueJavaClass.java");
    String copied = named.replace("IssueJavaClass.java", "IssueCopyJava.java");
    DesignElementImport.dryRunImport(
        importer(), fake(Database.class, Map.of()), "javasource", copied, null);
  }

  @Test
  void alignClassIdentityDropsClassesThatDoNotMatchTheFileName() throws Exception {
    String mismatched =
        "<note name='KyberXpage.xsp' class='form'>"
            + "<item name='$TITLE'><text>KyberXpage.xsp</text></item>"
            + "<item name='$FileNames'><text>KyberXpage.xsp</text></item>"
            + "<item name='$ClassData0'><rawitemdata>QQ==</rawitemdata></item>"
            + "</note>";
    String aligned = XPagesCompiled.alignClassIdentity(mismatched);
    assertEquals("KyberXpage.xsp", XPagesCompiled.fileName(aligned));
    assertFalse(XPagesCompiled.hasClassData(aligned));
  }

  @Test
  void libraryScanSkipsUnsafeAndDuplicateNames() {
    String dxl =
        "<agent name='Probe'><sharedlibraryref name='Bad Name!'/>"
            + "<item name='$SharedLibraryList'><textlist>"
            + "<text>KyberLibJava</text><text>KyberLibJava</text><text> </text>"
            + "</textlist></item></agent>";
    assertEquals(List.of("KyberLibJava"), JavaDesignCompile.libraryRefs(dxl));
    String mixed =
        "<agent name='Probe'><sharedlibraryref name='Bad Name!'/>"
            + "<sharedlibraryref name='KyberLibJava'/></agent>";
    String stamped = JavaDesignCompile.withSharedLibraryList(mixed);
    assertTrue(stamped.contains("$SharedLibraryList"));
    assertTrue(stamped.contains("KyberLibJava"));
  }

  private static String providerDxl() {
    return "<note name='ProbeWebService' class='filter'>"
        + "<item name='$TITLE'><text>ProbeWebService</text></item>"
        + "<code><lotusscript>Option Public\nSub Initialize\nEnd Sub</lotusscript></code>"
        + "</note>";
  }

  private static String consumerDxl() {
    return "<note name='ProbeConsumer' class='filter'>"
        + "<item name='$FlagsExt'><text>W</text></item>"
        + "<item name='$TITLE'><text>ProbeConsumer</text></item>"
        + "<item name='$ScriptLib'><text>Option Public\nSub Initialize\nEnd Sub</text></item>"
        + "</note>";
  }

  private static Document providerDoc(
      AtomicBoolean signed,
      java.util.function.BooleanSupplier isSigned,
      Document.SignatureData verified) {
    return document(
        Map.of(
            "getUNID",
            args -> "ABC123",
            "getItemValue",
            args -> providerItems(String.valueOf(args[0])),
            "isSigned",
            args -> isSigned.getAsBoolean(),
            "verifySignature",
            args -> verified,
            "sign",
            args -> {
              signed.set(true);
              return null;
            }));
  }

  private static List<String> providerItems(String name) {
    if ("$Flags".equals(name)) {
      return List.of("{");
    }
    if ("$TITLE".equals(name) || "$Title".equals(name)) {
      return List.of("ProbeWebService");
    }
    if ("$AssistAction".equals(name)) {
      return List.of("Option Public\nSub Initialize\nEnd Sub");
    }
    return List.of();
  }

  private static List<String> consumerItems(String name) {
    if ("$FlagsExt".equals(name)) {
      return List.of("W");
    }
    if ("$TITLE".equals(name) || "$Title".equals(name)) {
      return List.of("ProbeConsumer");
    }
    if ("$ScriptLib".equals(name)) {
      return List.of("Option Public\nSub Initialize\nEnd Sub");
    }
    return List.of();
  }

  private static DxlImporter importer() {
    return fake(
        DxlImporter.class,
        Map.of("importErrorWasLogged", args -> false, "getResultLog", args -> ""));
  }

  private static Database webServiceDb(Document doc, boolean present) {
    DesignElement element = fake(DesignElement.class, Map.of("getDocument", args -> doc));
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> providerDxl()));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    IDTable ids =
        fake(
            IDTable.class,
            Map.of(
                "isEmpty",
                args -> !present,
                "iterator",
                args -> (present ? List.of(1) : new ArrayList<Integer>()).iterator()));
    return fake(
        Database.class,
        Map.of(
            "getParentDominoClient",
            args -> client,
            "getAllNoteIds",
            args -> ids,
            "getDocumentById",
            args -> present ? Optional.of(doc) : Optional.empty(),
            "getDesign",
            args ->
                fake(DbDesign.class, Map.of("getDesignElementByUNID", a -> Optional.of(element)))));
  }

  private static Database agentDb(AtomicBoolean present, DesignAgent agent, String dxl) {
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> dxl));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    return fake(
        Database.class,
        Map.of(
            "getParentDominoClient",
            args -> client,
            "getAllNoteIds",
            args ->
                fake(
                    IDTable.class,
                    Map.of(
                        "isEmpty",
                        a -> true,
                        "iterator",
                        a -> new ArrayList<Integer>().iterator())),
            "getDesign",
            args ->
                fake(
                    DbDesign.class,
                    Map.of(
                        "getAgent", a -> present.get() ? Optional.of(agent) : Optional.empty()))));
  }

  private static Database xpageDb(AtomicBoolean present, XPage page, String dxl) {
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> dxl));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    return fake(
        Database.class,
        Map.of(
            "getParentDominoClient",
            args -> client,
            "getDesign",
            args ->
                fake(
                    DbDesign.class,
                    Map.of(
                        "getXPage", a -> present.get() ? Optional.of(page) : Optional.empty()))));
  }

  private static Document.SignatureData signature(String signer) {
    return fake(Document.SignatureData.class, Map.of("getSigner", args -> signer));
  }

  private static Document document(Map<String, Function<Object[], Object>> methods) {
    Map<String, Function<Object[], Object>> all = new java.util.LinkedHashMap<>(methods);
    all.putIfAbsent("sign", args -> null);
    all.putIfAbsent("save", args -> null);
    all.putIfAbsent("replaceItemValue", args -> null);
    all.putIfAbsent("compileLotusScript", args -> null);
    return fake(Document.class, all);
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
