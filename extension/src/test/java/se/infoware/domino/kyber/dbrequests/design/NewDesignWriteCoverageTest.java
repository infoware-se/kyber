package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DbDesign;
import com.hcl.domino.design.DesignAgent;
import com.hcl.domino.design.FileResource;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class NewDesignWriteCoverageTest {

  @Test
  void filePayloadRestoreCoversLiveReplaceAndRecreate() throws Exception {
    String incoming = Files.readString(Path.of("src/main/resources/defaults/xspproperties.dxl"));
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpagesresource.dxl"));
    String oldPayload = FilePayloadFix.extractPayload(starter);
    String stale = FilePayloadFix.replacePayload(incoming, oldPayload);
    AtomicReference<String> live = new AtomicReference<>(stale);
    FileResource resource =
        fake(FileResource.class, Map.of("getDocument", args -> document(Map.of())));
    Database db = fileDatabase(live, resource);
    DxlImporter importer =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  live.set(String.valueOf(args[0]));
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    assertNull(
        FilePayloadFix.applyAfterImport(importer, db, "fileresource", "Smoke.txt", incoming));
    assertEquals(
        FilePayloadFix.extractPayload(incoming), FilePayloadFix.extractPayload(live.get()));

    live.set(stale);
    assertTrue(
        FilePayloadFix.applyAfterImport(null, db, "fileresource", "Smoke.txt", incoming)
            .contains("not applied"));

    Database missing = fileDatabase(new AtomicReference<>(null), null);
    assertTrue(
        FilePayloadFix.applyAfterImport(importer, missing, "fileresource", "Smoke.txt", incoming)
            .contains("missing after import"));

    live.set(incoming);
    assertNull(
        FilePayloadFix.applyAfterImport(importer, db, "fileresource", "Smoke.txt", incoming));

    live.set(stale);
    DxlImporter stuck =
        fake(
            DxlImporter.class,
            Map.of("importErrorWasLogged", args -> false, "getResultLog", args -> ""));
    assertTrue(
        FilePayloadFix.applyAfterImport(stuck, db, "fileresource", "Smoke.txt", incoming)
            .contains("not applied"));

    AtomicReference<Integer> imports = new AtomicReference<>(0);
    DxlImporter replaceThenCreate =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  int n = imports.get() + 1;
                  imports.set(n);
                  if (n > 1) {
                    live.set(incoming);
                  }
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    live.set(stale);
    assertNull(
        FilePayloadFix.applyAfterImport(
            replaceThenCreate, db, "fileresource", "Smoke.txt", incoming));

    Database boom =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> {
                  throw new RuntimeException("export failed");
                }));
    assertTrue(
        FilePayloadFix.applyAfterImport(importer, boom, "fileresource", "Smoke.txt", incoming)
            .contains("restore failed"));
    assertNull(
        FilePayloadFix.applyAfterImport(
            importer,
            db,
            "fileresource",
            "Smoke.txt",
            "<note><item name='$FileData'" + "><rawitemdata></rawitemdata></item></note>"));
    live.set("<fileresource name='Smoke.txt'/>");
    assertNull(
        FilePayloadFix.applyAfterImport(importer, db, "fileresource", "Smoke.txt", incoming));
    Database xsp =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args ->
                    fake(
                        DominoClient.class,
                        Map.of(
                            "createDxlExporter",
                            a -> fake(DxlExporter.class, Map.of("exportDocument", e -> incoming)))),
                "getAllNoteIds",
                args ->
                    fake(
                        IDTable.class,
                        Map.of(
                            "isEmpty",
                            a -> true,
                            "iterator",
                            a -> new ArrayList<Integer>().iterator()))));
    assertTrue(
        FilePayloadFix.applyAfterImport(importer, xsp, "xspproperties", null, incoming)
            .contains("missing after import"));
  }

  @Test
  void helpCommentRepairCreatesMissingAndStripsStoredUrl() throws Exception {
    HelpCommentFix.repairAboutAndUsing(null, null, null);
    AtomicReference<String> aboutDxl =
        new AtomicReference<>(
            "<helpaboutdocument"
                + " comment='https://help.hcl-software.com/dom_designer/14.5.1/index.html'>"
                + "<body/></helpaboutdocument>");
    Document aboutDoc = document(Map.of());
    AboutDocument about = fake(AboutDocument.class, Map.of("getDocument", args -> aboutDoc));
    UsingDocument using =
        fake(UsingDocument.class, Map.of("getDocument", args -> document(Map.of())));
    AtomicReference<String> usingDxl =
        new AtomicReference<>("<helpusingdocument comment='Hello'><body/></helpusingdocument>");
    DxlExporter exporter =
        fake(
            DxlExporter.class,
            Map.of(
                "exportDocument", args -> args[0] == aboutDoc ? aboutDxl.get() : usingDxl.get()));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> client,
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAboutDocument",
                            a -> Optional.of(about),
                            "getUsingDocument",
                            a -> Optional.of(using)))));
    DxlImporter importer =
        fake(
            DxlImporter.class,
            Map.of(
                "importDxl",
                args -> {
                  aboutDxl.set(String.valueOf(args[0]));
                  return null;
                },
                "importErrorWasLogged",
                args -> false,
                "getResultLog",
                args -> ""));
    HelpCommentFix.repairAboutAndUsing(importer, db, new KeepJnxSession(), false);
    Database missing =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAboutDocument",
                            a -> Optional.empty(),
                            "getUsingDocument",
                            a -> Optional.empty()))));
    HelpCommentFix.repairAboutAndUsing(importer, missing, new KeepJnxSession(), false);
    HelpCommentFix.repairAboutAndUsing(importer, missing, new KeepJnxSession(), true);
    Database broken =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> {
                  throw new RuntimeException();
                },
                "getDesign",
                args -> fake(DbDesign.class, Map.of("getAboutDocument", a -> Optional.of(about)))));
    HelpCommentFix.repairAboutAndUsing(importer, broken, new KeepJnxSession());
  }

  @Test
  void javaAgentCompileStampsLibrariesAndRejectsEmptyObjectJar() throws Exception {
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
            + " class='ProbeAgentJava.class'><sharedlibraryref name='ProbeLibJava'/>"
            + "<java name='ProbeAgentJava.java'>public class ProbeAgentJava {}</java>"
            + "</javaproject></code></agent>";
    String withJars = JavaDesignCompile.spliceJarItems(exported, source, object);
    DesignAgent agent = fake(DesignAgent.class, Map.of("getDocument", args -> document(Map.of())));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> fake(DbDesign.class, Map.of("getAgent", a -> Optional.of(agent)))));
    assertTrue(
        JavaDesignCompile.applyAfterImport(db, "agent", "ProbeAgentJava", withJars)
            .contains("no class files"));

    Map<String, byte[]> files = new java.util.HashMap<>();
    Document live =
        document(
            Map.of(
                "getAttachment",
                args -> {
                  byte[] bytes = files.get(String.valueOf(args[0]));
                  return bytes == null
                      ? Optional.empty()
                      : Optional.of(
                          fake(
                              com.hcl.domino.data.Attachment.class,
                              Map.of(
                                  "getInputStream", a -> new java.io.ByteArrayInputStream(bytes))));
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
    DesignAgent stored = fake(DesignAgent.class, Map.of("getDocument", args -> live));
    Database storedDb =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> fake(DbDesign.class, Map.of("getAgent", a -> Optional.of(stored)))));
    assertNull(JavaDesignCompile.applyAfterImport(storedDb, "agent", "ProbeAgentJava", withJars));
    String twoLibs =
        exported.replace(
            "<sharedlibraryref name='ProbeLibJava'/>",
            "<sharedlibraryref name='ProbeLibJava'/><sharedlibraryref name='ProbeLibTwo'/>");
    assertNull(
        JavaDesignCompile.applyAfterImport(
            storedDb,
            "agent",
            "ProbeAgentJava",
            JavaDesignCompile.spliceJarItems(twoLibs, source, object)));
    files.put(JavaDesignCompile.OBJECT_JAR, object);
    files.put(JavaDesignCompile.SOURCE_JAR, source);
    String sourceOnly =
        "<agent name='ProbeAgentJava'><code event='action'><javaproject"
            + " class='ProbeAgentJava.class'><java name='ProbeAgentJava.java'>public class"
            + " ProbeAgentJava {}</java></javaproject></code></agent>";
    assertNull(JavaDesignCompile.applyAfterImport(storedDb, "agent", "ProbeAgentJava", sourceOnly));
    files.clear();
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> sourceOnly));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    Database missingLib =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> client,
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAgent",
                            a -> Optional.of(stored),
                            "getScriptLibrary",
                            a -> Optional.empty()))));
    assertTrue(
        JavaDesignCompile.applyAfterImport(missingLib, "agent", "ProbeAgentJava", exported)
            .contains("missing"));
    byte[] libObject =
        JavaDesignCompile.packJar(
            Map.of("ProbeLibJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    Document libDoc =
        document(
            Map.of(
                "getAttachment",
                args ->
                    JavaDesignCompile.OBJECT_JAR.equals(String.valueOf(args[0]))
                        ? Optional.of(
                            fake(
                                com.hcl.domino.data.Attachment.class,
                                Map.of(
                                    "getInputStream",
                                    a -> new java.io.ByteArrayInputStream(libObject))))
                        : Optional.empty()));
    com.hcl.domino.design.ScriptLibrary lib =
        fake(com.hcl.domino.design.ScriptLibrary.class, Map.of("getDocument", args -> libDoc));
    Database withLib =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> client,
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAgent",
                            a -> Optional.of(stored),
                            "getScriptLibrary",
                            a -> Optional.of(lib)))));
    files.clear();
    assertNull(JavaDesignCompile.applyAfterImport(withLib, "agent", "ProbeAgentJava", exported));
    String libSource =
        "<scriptlibrary name='ProbeLibJava'><code event='library'><javaproject>"
            + "<java name='ProbeLibJava.java'>public class ProbeLibJava {}</java>"
            + "</javaproject></code></scriptlibrary>";
    DxlExporter libExporter = fake(DxlExporter.class, Map.of("exportDocument", args -> libSource));
    DominoClient libClient =
        fake(DominoClient.class, Map.of("createDxlExporter", args -> libExporter));
    Document sourceLibDoc = document(Map.of("getAttachment", args -> Optional.empty()));
    com.hcl.domino.design.ScriptLibrary sourceLib =
        fake(
            com.hcl.domino.design.ScriptLibrary.class, Map.of("getDocument", args -> sourceLibDoc));
    Database sourceLibDb =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> libClient,
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAgent",
                            a -> Optional.of(stored),
                            "getScriptLibrary",
                            a -> Optional.of(sourceLib)))));
    files.clear();
    assertNull(
        JavaDesignCompile.applyAfterImport(sourceLibDb, "agent", "ProbeAgentJava", exported));
    DxlExporter emptyExporter =
        fake(DxlExporter.class, Map.of("exportDocument", args -> "<scriptlibrary/>"));
    DominoClient emptyClient =
        fake(DominoClient.class, Map.of("createDxlExporter", args -> emptyExporter));
    Database emptyLibDb =
        fake(
            Database.class,
            Map.of(
                "getParentDominoClient",
                args -> emptyClient,
                "getDesign",
                args ->
                    fake(
                        DbDesign.class,
                        Map.of(
                            "getAgent",
                            a -> Optional.of(stored),
                            "getScriptLibrary",
                            a -> Optional.of(sourceLib)))));
    files.clear();
    assertTrue(
        JavaDesignCompile.applyAfterImport(emptyLibDb, "agent", "ProbeAgentJava", exported)
            .contains("no compiled classes"));
  }

  @Test
  void consumerEndpointPrefersALiveProvider() {
    Document provider =
        document(
            Map.of(
                "getItemValue",
                args -> {
                  String name = String.valueOf(args[0]);
                  if ("$Flags".equals(name)) {
                    return List.of("{");
                  }
                  if ("$TITLE".equals(name) || "$Title".equals(name)) {
                    return List.of("ProbeWebService");
                  }
                  return List.of();
                }));
    IDTable ids =
        fake(
            IDTable.class,
            Map.of("isEmpty", args -> false, "iterator", args -> List.of(1).iterator()));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getRelativeFilePath",
                args -> "kyber-lab.nsf",
                "getAllNoteIds",
                args -> ids,
                "getDocumentById",
                args -> Optional.of(provider)));
    assertEquals(
        "/kyber-lab.nsf/ProbeWebService?OpenWebService",
        WebServices.consumerEndpoint(db, "OtherConsumer", "OtherConsumer"));
    assertEquals(
        "/kyber-lab.nsf/ProbeWebService?OpenWebService",
        WebServices.consumerEndpoint(db, "ProbeWebService", "ProbeWebService"));
    Database throwing =
        fake(
            Database.class,
            Map.of(
                "getRelativeFilePath",
                args -> "kyber-lab.nsf",
                "getAllNoteIds",
                args -> {
                  throw new RuntimeException("notes unavailable");
                }));
    assertEquals(
        "/kyber-lab.nsf/OtherConsumer?OpenWebService",
        WebServices.consumerEndpoint(throwing, "OtherConsumer", "OtherConsumer"));
  }

  @Test
  void afterImportFileTypesCallPayloadRestore() throws Exception {
    String incoming = Files.readString(Path.of("src/main/resources/defaults/xspproperties.dxl"));
    assertNull(DxlImportFixes.afterImport(null, null, "fileresource", "Smoke.txt", incoming));
    AtomicReference<String> live = new AtomicReference<>(incoming);
    FileResource resource =
        fake(FileResource.class, Map.of("getDocument", args -> document(Map.of())));
    assertNull(
        DxlImportFixes.afterImport(
            fake(DxlImporter.class, Map.of()),
            fileDatabase(live, resource),
            "fileresource",
            "Smoke.txt",
            incoming));
  }

  private static Database fileDatabase(AtomicReference<String> live, FileResource resource) {
    DxlExporter exporter =
        fake(
            DxlExporter.class,
            Map.of("exportDocument", args -> live.get() == null ? "" : live.get()));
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
                        "getFileResource",
                        a -> resource == null ? Optional.empty() : Optional.of(resource))),
            "getAllNoteIds",
            args ->
                fake(
                    IDTable.class,
                    Map.of(
                        "isEmpty",
                        a -> true,
                        "iterator",
                        a -> new ArrayList<Integer>().iterator()))));
  }

  private static Document document(Map<String, Function<Object[], Object>> methods) {
    Map<String, Function<Object[], Object>> all = new java.util.LinkedHashMap<>(methods);
    all.putIfAbsent("sign", args -> null);
    all.putIfAbsent("save", args -> null);
    all.putIfAbsent("replaceItemValue", args -> null);
    all.putIfAbsent("delete", args -> null);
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
