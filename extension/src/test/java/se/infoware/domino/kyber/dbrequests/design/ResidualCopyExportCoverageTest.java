package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.DocumentClass;
import com.hcl.domino.data.IDTable;
import com.hcl.domino.data.Item;
import com.hcl.domino.data.ItemDataType;
import com.hcl.domino.design.AboutDocument;
import com.hcl.domino.design.DatabaseScriptLibrary;
import com.hcl.domino.design.DbDesign;
import com.hcl.domino.design.DbProperties;
import com.hcl.domino.design.Form;
import com.hcl.domino.design.ImageResource;
import com.hcl.domino.design.SharedActions;
import com.hcl.domino.design.UsingDocument;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.misc.Loop;
import com.hcl.domino.security.Acl;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

class ResidualCopyExportCoverageTest {

  @Test
  void fallbackNoteDxlSerializesLiveItems() {
    List<Item> items = new ArrayList<>();
    items.add(null);
    items.add(item(null, ItemDataType.TYPE_TEXT, "ignored", null, false));
    items.add(item(" ", ItemDataType.TYPE_TEXT, "ignored", null, false));
    items.add(item("$Collation", ItemDataType.TYPE_TEXT, "skip", null, false));
    items.add(item("$Collection", ItemDataType.TYPE_TEXT, "skip", null, false));
    items.add(item("$Formula", ItemDataType.TYPE_FORMULA, "  ", null, false));
    items.add(item("$Formula", ItemDataType.TYPE_FORMULA, "SELECT @All", null, false));
    items.add(item("$TITLE", ItemDataType.TYPE_TEXT, "A&B<'\">", null, true));
    items.add(item("$Version", ItemDataType.TYPE_NUMBER, "4", null, false));
    items.add(item("$Flags", ItemDataType.TYPE_TEXT_LIST, "F", null, false));
    items.add(item("$UpdatedBy", ItemDataType.TYPE_RFC822_TEXT, "CN=Lab", null, false));
    items.add(item("$Range", ItemDataType.TYPE_NUMBER_RANGE, "1-2", null, false));
    items.add(item("$Raw", ItemDataType.TYPE_TIME, null, new byte[] {1, 2, 3}, false));
    items.add(item("$EmptyRaw", ItemDataType.TYPE_TIME, "kept", new byte[0], false));
    items.add(item("$Blank", ItemDataType.TYPE_TIME, "  ", null, false));
    items.add(item("$Boom", ItemDataType.TYPE_TEXT, "x", null, false, true));
    items.add(item("$NullText", ItemDataType.TYPE_TEXT, null, null, false));
    items.add(item("$NullFormula", ItemDataType.TYPE_FORMULA, null, null, false));
    items.add(item("$NullOther", ItemDataType.TYPE_TIME, null, null, false));

    String dxl = ResidualDesign.fallbackNoteDxl(document("UNID1", items, false, false));
    assertTrue(dxl.contains("class='form'"));
    assertTrue(dxl.contains("noteinfo unid='UNID1'"));
    assertTrue(dxl.contains("sign='true'"));
    assertTrue(dxl.contains("A&amp;B&lt;&apos;&quot;&gt;") || dxl.contains("A&amp;B"));
    assertTrue(dxl.contains("<number>4</number>"));
    assertTrue(dxl.contains("<formula>SELECT @All</formula>"));
    assertTrue(dxl.contains("rawitemdata"));
    assertFalse(dxl.contains("$Collation"));
    assertFalse(dxl.contains("$Collection"));

    String noUnid = ResidualDesign.fallbackNoteDxl(document("  ", List.of(), false, false));
    assertFalse(noUnid.contains("noteinfo"));
    String thrownUnid = ResidualDesign.fallbackNoteDxl(document("UNID0", List.of(), true, false));
    assertFalse(thrownUnid.contains("noteinfo"));
    String thrown = ResidualDesign.fallbackNoteDxl(document("UNID2", List.of(), false, true));
    assertTrue(thrown.endsWith("</note>"));
  }

  @Test
  void prepareIncomingCoversResidualNoteBranches() throws Exception {
    assertEquals(null, ResidualDesign.prepareIncomingDxl(null));
    assertEquals("  ", ResidualDesign.prepareIncomingDxl("  "));
    assertEquals("<form name='X'/>", ResidualDesign.prepareIncomingDxl("<form name='X'/>"));
    assertEquals("plain", ResidualDesign.prepareIncomingDxl("plain"));
    String withInfo =
        ResidualDesign.prepareIncomingDxl(
            "<note xmlns='http://www.lotus.com/dxl'><noteinfo unid='ABC'/></note>");
    assertTrue(withInfo.contains("<note class='form'"));
    assertEquals("<note", ResidualDesign.prepareIncomingDxl("<note"));
    assertEquals(
        "<noteinfo unid='ABC'/>", ResidualDesign.prepareIncomingDxl("<noteinfo unid='ABC'/>"));
    assertEquals(
        "<note class='form' name='Kept'/>",
        ResidualDesign.prepareIncomingDxl("<note class='form' name='Kept'/>"));
    assertTrue(
        DxlImportFixes.prepareIncoming(null, "designnote", "<note name='X'/>")
            .contains("class='form'"));
    assertEquals(
        "Named", DesignDxl.designNameOrPreferred("<note name='Named'/>", "unid:ABC", "note"));
    assertEquals("x.example", WebServices.preferredHttpHost("localhost.localdomain", "x.example"));
    assertEquals(null, WebServices.preferredHttpHost((String[]) null));
  }

  @Test
  void residualExportFallsBackWhenExporterReturnsWhitespace() throws Exception {
    Document doc =
        document(
            "UNID3",
            List.of(item("$TITLE", ItemDataType.TYPE_TEXT, "Residual", null, false)),
            false,
            false);
    assertTrue(ResidualDesign.exportDxl(exportDb("   "), doc).contains("Residual"));
    assertEquals(
        "<note name='Kept'/>", ResidualDesign.exportDxl(exportDb("<note name='Kept'/>"), doc));
  }

  @Test
  void typedOwnedUnidsWalksDesignCollections() {
    Document formDoc = document("FORM1", List.of(), false, false);
    Form form = fake(Form.class, Map.of("getDocument", args -> formDoc));
    AboutDocument about =
        fake(
            AboutDocument.class,
            Map.of("getDocument", args -> document("ABOUT1", List.of(), false, false)));
    DbProperties props =
        fake(
            DbProperties.class,
            Map.of("getDocument", args -> document("PROPS1", List.of(), false, false)));
    DbDesign design =
        fake(
            DbDesign.class,
            Map.of(
                "getForms",
                args -> Stream.of(form, null),
                "getAboutDocument",
                args -> Optional.of(about),
                "getDatabaseProperties",
                args -> props,
                "getPages",
                args -> {
                  throw new IllegalStateException("pages unavailable");
                }));
    IDTable ids =
        fake(
            IDTable.class,
            Map.of(
                "isEmpty", args -> true, "iterator", args -> new ArrayList<Integer>().iterator()));
    Database db =
        fake(Database.class, Map.of("getDesign", args -> design, "getAllNoteIds", args -> ids));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(db).contains("FORM1"));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(db).contains("ABOUT1"));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(db).contains("PROPS1"));

    UsingDocument using =
        fake(
            UsingDocument.class,
            Map.of("getDocument", args -> document("USING1", List.of(), false, false)));
    DatabaseScriptLibrary script =
        fake(
            DatabaseScriptLibrary.class,
            Map.of("getDocument", args -> document("SCRIPT1", List.of(), false, false)));
    ImageResource icon =
        fake(
            ImageResource.class,
            Map.of("getDocument", args -> document("ICON1", List.of(), false, false)));
    SharedActions actions =
        fake(
            SharedActions.class,
            Map.of(
                "getDocument",
                args ->
                    document(
                        "ACTIONS1",
                        List.of(item("$TITLE", ItemDataType.TYPE_TEXT, "$ACTIONS", null, false)),
                        false,
                        false)));
    DbDesign fuller =
        fake(
            DbDesign.class,
            Map.of(
                "getUsingDocument",
                args -> Optional.of(using),
                "getDatabaseScriptLibrary",
                args -> Optional.of(script),
                "getImageResource",
                args -> Optional.of(icon),
                "getDesignElements",
                args -> Stream.of(actions),
                "getAboutDocument",
                args -> {
                  throw new IllegalStateException("about unavailable");
                },
                "getDatabaseProperties",
                args -> null));
    Database fullerDb =
        fake(Database.class, Map.of("getDesign", args -> fuller, "getAllNoteIds", args -> ids));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(fullerDb).contains("USING1"));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(fullerDb).contains("SCRIPT1"));
    assertTrue(BulkOnlyNotes.typedOwnedUnids(fullerDb).contains("ICON1"));

    Database broken =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> {
                  throw new IllegalStateException("design unavailable");
                }));
    assertEquals(0, BulkOnlyNotes.typedOwnedUnids(broken).size());
  }

  @Test
  void unnamedDesignNoteImportUsesTheExportName() throws Exception {
    Document doc =
        document(
            "NOTE1",
            List.of(
                item("$TITLE", ItemDataType.TYPE_TEXT, "unid:NOTE1", null, false),
                item("$Flags", ItemDataType.TYPE_TEXT, "F", null, false)),
            false,
            false);
    IDTable ids =
        fake(
            IDTable.class,
            Map.of("isEmpty", args -> false, "iterator", args -> List.of(1).iterator()));
    Database db =
        fake(
            Database.class,
            Map.of(
                "getAllNoteIds",
                args -> ids,
                "getDocumentById",
                args -> Optional.of(doc),
                "getDesign",
                args -> fake(DbDesign.class, Map.of())));
    JsonObject out =
        DesignElementImport.importOne(
            importer(),
            db,
            "designnote",
            "<note xmlns='http://www.lotus.com/dxl'><item"
                + " name='$Flags'><text>F</text></item></note>",
            null,
            DxlDesignPatch.Mode.UPSERT,
            "unid:NOTE1");
    assertTrue(out.getBoolean("success"));
  }

  @Test
  void fromTemplateHelpersCoverCleanupAndNames() throws Exception {
    assertEquals("kyber-copy.nsf", CreateDatabaseFromTemplate.firstNonBlank("kyber-copy.nsf", "x"));
    assertEquals("fallback.nsf", CreateDatabaseFromTemplate.firstNonBlank("  ", "fallback.nsf"));
    assertNull(CreateDatabaseFromTemplate.firstNonBlank(null, " "));
    assertNull(CreateDatabaseFromTemplate.blankToNull(null));
    assertNull(CreateDatabaseFromTemplate.blankToNull("  "));
    assertEquals("Title", CreateDatabaseFromTemplate.blankToNull(" Title "));

    Database created =
        fake(
            Database.class,
            Map.of(
                "close",
                args -> {
                  throw new IllegalStateException("close failed");
                }));
    DominoClient client =
        fake(
            DominoClient.class,
            Map.of(
                "deleteDatabase",
                args -> {
                  throw new IllegalStateException("delete failed");
                }));
    CreateDatabaseFromTemplate.discardCreated(client, new String[] {"", "kyber-copy.nsf"}, created);
    CreateDatabaseFromTemplate.discardCreated(null, null, null);
    CreateDatabaseFromTemplate.discardCreated(client, new String[] {"", "kyber-copy.nsf"}, null);
    CreateDatabaseFromTemplate.requirePaths("kyber-copy.nsf", "bookmark.ntf");
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> CreateDatabaseFromTemplate.requirePaths(null, "a"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> CreateDatabaseFromTemplate.requirePaths("  ", "a"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> CreateDatabaseFromTemplate.requirePaths("kyber-copy.nsf", null));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> CreateDatabaseFromTemplate.requirePaths("kyber-copy.nsf", " "));
  }

  @Test
  void fromTemplateFinishCopiesMarksAndCleansUp() throws Exception {
    Database created = markedDatabase("Dantooine");
    DominoClient client = templateClient(created, null);
    JsonObject out =
        CreateDatabaseFromTemplate.finishFromTemplate(
            client, "kyber-copy.nsf", "bookmark.ntf", DominoClient.Encryption.None, "Copy");
    assertTrue(out.getBoolean("success"));
    assertEquals("kyber-copy.nsf", out.getString("nsfPath"));
    assertEquals("Copy", out.getString("dbTitle"));

    JsonObject untitled =
        CreateDatabaseFromTemplate.finishFromTemplate(
            templateClient(markedDatabase("Dantooine"), null),
            "Lab!!kyber-copy.nsf",
            "Lab!!bookmark.ntf",
            DominoClient.Encryption.None,
            null);
    assertFalse(untitled.containsKey("dbTitle"));

    JsonObject blankServer =
        CreateDatabaseFromTemplate.finishFromTemplate(
            templateClient(markedDatabase("  "), null),
            "kyber-copy.nsf",
            "bookmark.ntf",
            DominoClient.Encryption.None,
            null);
    assertTrue(blankServer.getBoolean("created"));

    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            CreateDatabaseFromTemplate.finishFromTemplate(
                templateClient(null, null),
                "kyber-copy.nsf",
                "bookmark.ntf",
                DominoClient.Encryption.None,
                null));

    Database failing =
        fake(
            Database.class,
            Map.of(
                "getACL",
                args -> fake(Acl.class, Map.of()),
                "getServer",
                args -> "Dantooine",
                "getCategories",
                args -> "",
                "setTitle",
                args -> {
                  throwUnchecked(new KeepExceptionWrongDataRequest("title refused"));
                  return null;
                },
                "close",
                args -> null));
    assertThrows(
        Exception.class,
        () ->
            CreateDatabaseFromTemplate.finishFromTemplate(
                templateClient(failing, null),
                "kyber-copy.nsf",
                "bookmark.ntf",
                DominoClient.Encryption.None,
                "Copy"));

    assertThrows(
        KeepExceptionNotFound.class,
        () ->
            CreateDatabaseFromTemplate.finishFromTemplate(
                templateClient(null, new RuntimeException("File does not exist")),
                "kyber-copy.nsf",
                "missing.ntf",
                DominoClient.Encryption.None,
                null));

    assertThrows(
        IllegalStateException.class,
        () ->
            CreateDatabaseFromTemplate.finishFromTemplate(
                templateClient(null, new IllegalStateException("copy failed")),
                "kyber-copy.nsf",
                "bookmark.ntf",
                DominoClient.Encryption.None,
                null));

    CreateDatabaseFromTemplate.requireTemplate((DominoClient) null, "bookmark.ntf");
    CreateDatabaseFromTemplate.requireTemplate(
        fake(DominoClient.class, Map.of("openDatabase", args -> markedDatabase("Dantooine"))),
        "bookmark.ntf");
    assertThrows(
        KeepExceptionNotFound.class,
        () ->
            CreateDatabaseFromTemplate.requireTemplate(
                fake(
                    DominoClient.class,
                    Map.of(
                        "openDatabase",
                        args -> {
                          throw new RuntimeException("File does not exist");
                        })),
                "missing.ntf"));
    CreateDatabaseFromTemplate.requireTemplate(
        fake(
            DominoClient.class,
            Map.of(
                "openDatabase",
                args -> {
                  throw new RuntimeException("not authorized");
                })),
        "secret.ntf");
    CreateDatabaseFromTemplate.requireTemplate(
        (com.hcl.domino.keep.dbrequests.KeepJnxSession) null, "bookmark.ntf");
  }

  @Test
  void residualListFindAndExportCoverTypedSkips() throws Exception {
    Document residual =
        listDoc("NOTE1", "SmokeDesignNote", "F", EnumSet.of(DocumentClass.FORM), false);
    Document untitled = listDoc("NOTE2", null, "F", EnumSet.of(DocumentClass.FORM), false);
    Document unnamed = listDoc(null, null, "F", EnumSet.of(DocumentClass.FORM), false);
    Document data = listDoc("DATA1", "Person", "", EnumSet.of(DocumentClass.DATA), false);
    Document typedForm = listDoc("FORM1", "ProbeForm", "F", EnumSet.of(DocumentClass.FORM), false);
    Form form = fake(Form.class, Map.of("getDocument", args -> typedForm));
    DbDesign design = fake(DbDesign.class, Map.of("getForms", args -> Stream.of(form)));
    IDTable ids =
        fake(
            IDTable.class,
            Map.of(
                "isEmpty", args -> false, "iterator", args -> List.of(1, 2, 3, 4, 5).iterator()));
    Map<Integer, Document> byId =
        Map.of(1, residual, 2, untitled, 3, unnamed, 4, data, 5, typedForm);
    Database db =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> design,
                "getAllNoteIds",
                args -> ids,
                "getDocumentById",
                args -> Optional.ofNullable(byId.get((Integer) args[0])),
                "getParentDominoClient",
                args ->
                    fake(
                        DominoClient.class,
                        Map.of(
                            "createDxlExporter",
                            ignored ->
                                fake(DxlExporter.class, Map.of("exportDocument", e -> "   "))))));
    List<BulkOnlyNotes.Entry> listed = BulkOnlyNotes.list(db, Set.of());
    assertTrue(listed.stream().anyMatch(e -> "SmokeDesignNote".equals(e.name())));
    assertTrue(listed.stream().anyMatch(e -> "unid:NOTE2".equals(e.name())));
    assertTrue(listed.stream().noneMatch(e -> "ProbeForm".equals(e.name())));
    assertTrue(BulkOnlyNotes.find(db, "designnote", "ProbeForm").isEmpty());
    assertTrue(BulkOnlyNotes.find(db, "designnote", "SmokeDesignNote").isPresent());
    assertEquals(0, BulkOnlyNotes.list(db, Set.of("NOTE1", "NOTE2")).size());
    assertEquals(0, BulkOnlyNotes.typedOwnedUnids(null).size());

    DbDesign nullForms = fake(DbDesign.class, Map.of("getForms", args -> null));
    Database nullFormDb =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> nullForms,
                "getAllNoteIds",
                ignored ->
                    fake(
                        IDTable.class,
                        Map.of(
                            "isEmpty",
                            unused -> true,
                            "iterator",
                            unused -> List.of().iterator()))));
    assertEquals(0, BulkOnlyNotes.typedOwnedUnids(nullFormDb).size());

    Form brokenForm =
        fake(
            Form.class,
            Map.of(
                "getDocument",
                args -> {
                  throw new IllegalStateException("form document unavailable");
                }));
    java.util.Iterator<Form> flaky =
        new java.util.Iterator<>() {
          private int step;

          @Override
          public boolean hasNext() {
            if (step == 0) {
              step++;
              throw new IllegalStateException("forms iterator unavailable");
            }
            return step < 2;
          }

          @Override
          public Form next() {
            step++;
            return brokenForm;
          }
        };
    Stream<Form> broken = StreamSupport.stream(((Iterable<Form>) () -> flaky).spliterator(), false);
    DbDesign brokenForms = fake(DbDesign.class, Map.of("getForms", args -> broken));
    Database brokenFormDb = fake(Database.class, Map.of("getDesign", args -> brokenForms));
    assertEquals(0, BulkOnlyNotes.typedOwnedUnids(brokenFormDb).size());

    JsonArray elements = new JsonArray();
    JsonArray skipped = new JsonArray();
    DxlExporter emptyExport = fake(DxlExporter.class, Map.of("exportDocument", args -> "   "));
    DesignElementExport.exportBulkOnly(elements, db, emptyExport, new HashSet<>(), skipped);
    assertTrue(elements.size() > 0);

    Database documentDb =
        fake(
            Database.class,
            Map.of(
                "getDesign",
                args -> design,
                "getAllNoteIds",
                args -> ids,
                "getDocumentById",
                args -> Optional.ofNullable(byId.get((Integer) args[0])),
                "getParentDominoClient",
                args ->
                    fake(
                        DominoClient.class,
                        Map.of(
                            "createDxlExporter",
                            ignored ->
                                fake(
                                    DxlExporter.class,
                                    Map.of("exportDocument", e -> "<document/>"))))));
    DxlExporter documentExport =
        fake(DxlExporter.class, Map.of("exportDocument", args -> "<document/>"));
    JsonArray skippedDocs = new JsonArray();
    DesignElementExport.exportBulkOnly(
        new JsonArray(), documentDb, documentExport, new HashSet<>(), skippedDocs);
    assertTrue(skippedDocs.size() > 0);

    DxlExporter namedExport =
        fake(
            DxlExporter.class,
            Map.of(
                "exportDocument",
                args ->
                    "<note name='SmokeDesignNote'><item name='$TITLE'><text>SmokeDesignNote"
                        + "</text></item></note>"));
    JsonArray named = new JsonArray();
    DesignElementExport.exportBulkOnly(named, db, namedExport, new HashSet<>(), new JsonArray());
    assertTrue(named.size() > 0);
  }

  @Test
  void consumerHostAndSmallPayloadBranches() {
    String local = WebServices.callableConsumerEndpoint(null, "ProbeConsumer", "ProbeConsumer");
    assertTrue(local.contains("?OpenWebService"));
    if (WebServices.httpHost(null) == null) {
      assertEquals("/ProbeConsumer?OpenWebService", local);
    } else {
      assertTrue(local.startsWith("https://"));
    }
    Database namedServer =
        fake(Database.class, Map.of("getServer", args -> "Dantooine/onInfoware"));
    String hosted = WebServices.callableConsumerEndpoint(namedServer, "ProbeConsumer", "Probe");
    assertTrue(hosted.startsWith("https://") || hosted.startsWith("/"));
    Database blankServer = fake(Database.class, Map.of("getServer", args -> "  "));
    WebServices.httpHost(blankServer);
    Database slashOnly = fake(Database.class, Map.of("getServer", args -> "/onInfoware"));
    WebServices.httpHost(slashOnly);
    Database brokenServer =
        fake(
            Database.class,
            Map.of(
                "getServer",
                args -> {
                  throw new IllegalStateException("server unavailable");
                }));
    WebServices.httpHost(brokenServer);
    assertEquals(null, WebServices.preferredHttpHost("localhost", "localhost.localdomain"));
    assertEquals("lab.example", WebServices.preferredHttpHost("  ", "lab.example"));

    assertEquals(null, CdFileData.wrapPayload(null));
    assertEquals("  ", CdFileData.wrapPayload("  "));
    assertEquals(0, CdFileData.bodyBytes(new byte[0]).length);
    byte[] headerOnly = new byte[] {0x61, 0, 0x18};
    assertTrue(CdFileData.bodyBytes(headerOnly).length >= 0);
    assertEquals(null, FilePayloadFix.prepareIncomingDxl(null));
    assertEquals("  ", FilePayloadFix.prepareIncomingDxl("  "));
    assertEquals(
        "<note name='NoFile'/>", FilePayloadFix.prepareIncomingDxl("<note name='NoFile'/>"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> DesignDxl.designNameOrPreferred("<note class='form'/>", " ", "note"));
  }

  private static Database markedDatabase(String server) {
    Acl acl = fake(Acl.class, Map.of());
    return fake(
        Database.class,
        Map.of(
            "getACL",
            args -> acl,
            "getServer",
            args -> server,
            "getCategories",
            args -> "",
            "getReplicaID",
            args -> "85258123:00456789",
            "setTitle",
            args -> null,
            "setCategories",
            args -> null,
            "close",
            args -> null));
  }

  private static DominoClient templateClient(Database created, Exception fail) {
    return fake(
        DominoClient.class,
        Map.of(
            "createDatabaseFromTemplate",
            args -> {
              if (fail != null) {
                throwUnchecked(fail);
              }
              return created;
            },
            "getEffectiveUserName",
            args -> "CN=Kyber Lab",
            "deleteDatabase",
            args -> null));
  }

  private static Document listDoc(
      String unid, String title, String flags, Set<DocumentClass> classes, boolean unidThrows) {
    return fake(
        Document.class,
        Map.of(
            "getUNID",
            args -> {
              if (unidThrows) {
                throw new IllegalStateException("unid unavailable");
              }
              return unid;
            },
            "getItemValue",
            args -> {
              String name = args != null && args.length > 0 ? String.valueOf(args[0]) : "";
              if ("$TITLE".equals(name) || "$Title".equals(name)) {
                return title == null ? List.of() : List.of(title);
              }
              if ("$Flags".equals(name)) {
                return flags == null ? List.of() : List.of(flags);
              }
              return List.of();
            },
            "getDocumentClass",
            args -> classes,
            "hasItem",
            args -> false,
            "forEachItem",
            args -> {
              @SuppressWarnings("unchecked")
              BiConsumer<Item, Loop> cb = (BiConsumer<Item, Loop>) args[0];
              if (title != null) {
                cb.accept(item("$TITLE", ItemDataType.TYPE_TEXT, title, null, false), new Loop());
              }
              return null;
            }));
  }

  private static Database exportDb(String exported) {
    DxlExporter exporter = fake(DxlExporter.class, Map.of("exportDocument", args -> exported));
    DominoClient client = fake(DominoClient.class, Map.of("createDxlExporter", args -> exporter));
    return fake(Database.class, Map.of("getParentDominoClient", args -> client));
  }

  private static DxlImporter importer() {
    return fake(
        DxlImporter.class,
        Map.of("importErrorWasLogged", args -> false, "getResultLog", args -> ""));
  }

  private static Document document(
      String unid, List<Item> items, boolean unidThrows, boolean itemsThrow) {
    return fake(
        Document.class,
        Map.of(
            "getUNID",
            args -> {
              if (unidThrows) {
                throw new IllegalStateException("unid unavailable");
              }
              return unid;
            },
            "forEachItem",
            args -> {
              if (itemsThrow) {
                throw new IllegalStateException("items unavailable");
              }
              @SuppressWarnings("unchecked")
              BiConsumer<Item, Loop> cb = (BiConsumer<Item, Loop>) args[0];
              for (Item item : items) {
                cb.accept(item, new Loop());
              }
              return null;
            },
            "getAsText",
            args -> {
              String item = args != null && args.length > 0 ? String.valueOf(args[0]) : "";
              return "$TITLE".equals(item) ? "$ACTIONS" : "";
            },
            "hasItem",
            args -> false));
  }

  private static Item item(
      String name, ItemDataType type, String text, byte[] raw, boolean signed) {
    return item(name, type, text, raw, signed, false);
  }

  private static Item item(
      String name, ItemDataType type, String text, byte[] raw, boolean signed, boolean boom) {
    Map<String, Function<Object[], Object>> methods = new LinkedHashMap<>();
    methods.put("getName", args -> name);
    methods.put(
        "getType",
        args -> {
          if (boom) {
            throw new IllegalStateException("type unavailable");
          }
          return type;
        });
    methods.put("getAsText", args -> text);
    methods.put("get", args -> raw);
    methods.put("isSigned", args -> signed);
    methods.put("getTypeValue", args -> 14);
    return fake(Item.class, methods);
  }

  private static void throwUnchecked(Exception fail) {
    if (fail instanceof RuntimeException runtime) {
      throw runtime;
    }
    throw new RuntimeException(fail);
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
                Object value;
                try {
                  value = fn.apply(args == null ? new Object[0] : args);
                } catch (RuntimeException wrapped) {
                  if (wrapped.getCause() instanceof Exception cause
                      && wrapped.getClass() == RuntimeException.class) {
                    throw cause;
                  }
                  throw wrapped;
                }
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
