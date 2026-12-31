package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class DxlImportFixesTest {

  @Test
  void framesetFixIsRegistered() {
    assertTrue(DxlImportFixes.hasAfterImportFix("frameset"));
    assertTrue(DxlImportFixes.REGISTERED_FIXES.containsKey("frameset_columns_rows"));
    assertTrue(DxlImportFixes.REGISTERED_FIXES.containsKey("frameset_client_hide"));
    assertFalse(DxlImportFixes.fixIdFor("frameset").isBlank());
    assertFalse(DxlImportFixes.describe("frameset").isBlank());
    assertFalse(DxlImportFixes.describe("image").isBlank());
    assertFalse(DxlImportFixes.describe("sharedcolumn").isBlank());
    assertFalse(DxlImportFixes.describe("view").isBlank());
    assertFalse(DxlImportFixes.describe("folder").isBlank());
    assertFalse(DxlImportFixes.describe("xspproperties").isBlank());
    assertFalse(DxlImportFixes.describe("xpagesresource").isBlank());
    assertFalse(DxlImportFixes.describe("fileresource").isBlank());
    assertFalse(DxlImportFixes.describe("webcontent").isBlank());
    assertEquals("", DxlImportFixes.describe(null));
  }

  @Test
  void registeredFixTypesAreKnownBulkTypes() {
    for (Set<String> types : DxlImportFixes.REGISTERED_FIXES.values()) {
      for (String type : types) {
        assertTrue(
            DesignBulkTypes.isKnown(type) || "dbicon".equals(type),
            "fix registered for unknown type: " + type);
      }
    }
  }

  @Test
  void everyBulkTypeIsAccountedForInRoundTripPolicy() {
    // Every API/bulk type is either covered by an afterImport fix or explicitly has none.
    // This fails if a new type is added to DesignBulkTypes without noticing the catalog.
    Set<String> withFix = new TreeSet<>();
    for (Set<String> types : DxlImportFixes.REGISTERED_FIXES.values()) {
      withFix.addAll(types);
    }
    Set<String> all = new TreeSet<>(DesignBulkTypes.REPO_DIR.keySet());
    assertFalse(all.isEmpty());
    for (String type : all) {
      boolean fixed = withFix.contains(type);
      assertEquals(fixed, DxlImportFixes.hasAfterImportFix(type), type);
      if (fixed) {
        assertFalse(DxlImportFixes.fixIdFor(type).isBlank(), type);
      } else {
        assertEquals("", DxlImportFixes.fixIdFor(type), type);
      }
    }
  }

  @Test
  void prepareIncomingAndBatchCatalogsAreNonEmptyAndTyped() {
    assertFalse(DxlImportFixes.PREPARE_INCOMING_FIXES.isEmpty());
    assertFalse(DxlImportFixes.BATCH_PREP_FIXES.isEmpty());
    for (Set<String> types : DxlImportFixes.PREPARE_INCOMING_FIXES.values()) {
      for (String type : types) {
        assertTrue(DesignBulkTypes.isKnown(type), "prepareIncoming fix for unknown type: " + type);
      }
    }
    for (Map.Entry<String, Set<String>> e : DxlImportFixes.BATCH_PREP_FIXES.entrySet()) {
      for (String type : e.getValue()) {
        if ("*".equals(type)) {
          continue;
        }
        assertTrue(
            DesignBulkTypes.isKnown(type),
            "batch prep " + e.getKey() + " for unknown type: " + type);
      }
    }
  }

  @Test
  void prepareIncomingTypesMatchTheCatalogKeys() {
    Set<String> catalogTypes = new TreeSet<>();
    for (Set<String> types : DxlImportFixes.PREPARE_INCOMING_FIXES.values()) {
      catalogTypes.addAll(types);
    }
    for (String type : DesignBulkTypes.REPO_DIR.keySet()) {
      assertEquals(catalogTypes.contains(type), DxlImportFixes.hasPrepareIncomingFix(type), type);
    }
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("form"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("scriptlibrary"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("agent"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("databasescript"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("page"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("subform"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("view"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("folder"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("sharedfield"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("sharedactions"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("about"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("using"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("navigator"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("compositeapplication"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("wiringproperties"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("designnote"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("javasource"));
  }

  @Test
  void prepareIncomingAppliesRegisteredRewrites() throws Exception {
    String form =
        "<form name='x'><tablerow><par def='1'>a</par></tablerow>"
            + "<code event='hidewhen'><formula>REM {DNT Begin}; Pathname = \"\"</formula></code>"
            + "<picture width='1px' height='1px'><gif>AA==</gif>"
            + "<code event='hidewhen'><formula>1=1</formula></code></picture></form>";
    String prepared = DxlImportFixes.prepareIncoming(null, "form", form);
    assertTrue(prepared.contains("<tablecell>"));
    assertFalse(prepared.contains("REM {DNT Begin}; Pathname"));
    assertFalse(prepared.contains("event='hidewhen'><formula>1=1"));

    String frameset =
        "<frameset name='fs' columns='1 8px'><frameset columns='1 8px' spacing='0px'/></frameset>";
    String fs = DxlImportFixes.prepareIncoming(null, "frameset", frameset);
    assertTrue(fs.contains("<frame/>"));

    String view =
        "<view name='All'><item name='$Readers' sign='true'"
            + " readers='true'><text>[Admins]</text></item></view>";
    String v = DxlImportFixes.prepareIncoming(null, "view", view);
    assertFalse(v.contains("$Readers"));
    assertTrue(v.contains("bgcolor='white'"));
    String folder =
        "<folder name='KyberAllFolder'><code event='selection'><formula>SELECT @All</formula>"
            + "</code></folder>";
    String preparedFolder = DxlImportFixes.prepareIncoming(null, "folder", folder);
    assertTrue(preparedFolder.contains("bgcolor='white'"));
    String aboutHelp =
        "<helpaboutdocument comment='https://help.hcl-software.com/dom_designer/14.5.1/index.html'>"
            + "<body/></helpaboutdocument>";
    assertFalse(
        DxlImportFixes.prepareIncoming(null, "about", aboutHelp).contains("help.hcl-software.com"));

    String formRef = "<form name='X'><par def='1'><subformref name='ProbeSubform'/></par></form>";
    String preparedFormRef = DxlImportFixes.prepareIncoming(null, "form", formRef);
    assertTrue(preparedFormRef.contains("<subformref name='ProbeSubform'/>"));
    assertFalse(preparedFormRef.contains("<par def='1'><subformref"));

    String library =
        "<scriptlibrary name='ProbeLib'><code event='declarations'><lotusscript>Dim Flag As"
            + " Integer\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeClass\n"
            + "End Class\n"
            + "</lotusscript></code></scriptlibrary>";
    String lib = DxlImportFixes.prepareIncoming(null, "scriptlibrary", library);
    assertTrue(lib.contains("Class ProbeClass"));
    assertFalse(lib.contains("event='Collect'"));

    String agent =
        "<agent name='ProbeAgentClass'><code event='declarations'><lotusscript>Dim Flag As"
            + " Integer\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeAgentClassType\n"
            + "End Class\n"
            + "</lotusscript></code></agent>";
    String preparedAgent = DxlImportFixes.prepareIncoming(null, "agent", agent);
    assertTrue(preparedAgent.contains("Class ProbeAgentClassType"));
    assertFalse(preparedAgent.contains("event='Collect'"));

    String formLs =
        "<form name='ProbeFormLs'><code event='queryopen'><lotusscript>Sub Queryopen(Source As"
            + " Notesuidocument, Mode As Integer, Isnewdoc As Variant, Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Function weekly_data As"
            + " String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Sub Helper\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeFormClass\n"
            + "End Class\n"
            + "</lotusscript></code><body><richtext><par"
            + " def='1'>probe</par></richtext></body></form>";
    String preparedForm = DxlImportFixes.prepareIncoming(null, "form", formLs);
    assertTrue(preparedForm.contains("Class ProbeFormClass"));
    assertFalse(preparedForm.contains("event='Collect'"));
    assertTrue(preparedForm.contains("event='queryopen'"));
    assertTrue(
        preparedForm.indexOf("event='Helper'") < preparedForm.indexOf("event='weekly_data'"));

    String dbScript =
        "<databasescript><code event='initialize'><lotusscript>Sub Initialize\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeDbClass\n"
            + "End Class\n"
            + "</lotusscript></code></databasescript>";
    String preparedDb = DxlImportFixes.prepareIncoming(null, "databasescript", dbScript);
    assertTrue(preparedDb.contains("Class ProbeDbClass"));
    assertFalse(preparedDb.contains("event='Collect'"));

    String viewLs =
        "<view name='ProbeViewLs'><code event='queryopendocument'><lotusscript>Sub"
            + " Queryopendocument(Source As Notesuiview, Continue As Variant)\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Function weekly_data As"
            + " String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='Helper'><lotusscript>Sub Helper\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeViewClass\n"
            + "End Class\n"
            + "</lotusscript></code></view>";
    String preparedView = DxlImportFixes.prepareIncoming(null, "view", viewLs);
    assertTrue(preparedView.contains("Class ProbeViewClass"));
    assertFalse(preparedView.contains("event='Collect'"));
    assertTrue(preparedView.contains("event='queryopendocument'"));
    assertTrue(
        preparedView.indexOf("event='Helper'") < preparedView.indexOf("event='weekly_data'"));

    String aboutLs =
        "<helpaboutdocument><body><richtext><par def='1'>About</par></richtext></body><code"
            + " event='Collect'><lotusscript>Class ProbeAboutClass\n"
            + "End Class\n"
            + "</lotusscript></code></helpaboutdocument>";
    String preparedAbout = DxlImportFixes.prepareIncoming(null, "about", aboutLs);
    assertTrue(preparedAbout.contains("Class ProbeAboutClass"));
    assertFalse(preparedAbout.contains("event='Collect'"));

    String fieldLs =
        "<sharedfield name='ProbeFieldLs'><field type='text' name='ProbeFieldLs'><code"
            + " event='Helper'><lotusscript>Function Helper As String\n"
            + "End Function\n"
            + "</lotusscript></code><code event='weekly_data'><lotusscript>Sub weekly_data\n"
            + "End Sub\n"
            + "</lotusscript></code><code event='Collect'><lotusscript>Class ProbeFieldClass\n"
            + "End Class\n"
            + "</lotusscript></code></field></sharedfield>";
    String preparedField = DxlImportFixes.prepareIncoming(null, "sharedfield", fieldLs);
    assertTrue(preparedField.contains("Class ProbeFieldClass"));
    assertFalse(preparedField.contains("event='Collect'"));
    assertTrue(
        preparedField.indexOf("event='weekly_data'") < preparedField.indexOf("event='Helper'"));

    assertEquals("keep", DxlImportFixes.prepareIncoming(null, "agent", "keep"));

    String image = "<imageresource name='ProbePng.png'><png>iVBORw0KGgo=</png></imageresource>";
    String preparedImage = DxlImportFixes.prepareIncoming(null, "image", image);
    assertTrue(preparedImage.contains("imagename='ProbePng.png'"));
    assertTrue(preparedImage.contains("image/png"));
    String composite =
        Files.readString(Path.of("src/main/resources/defaults/compositeapplication.dxl"));
    String preparedComposite =
        DxlImportFixes.prepareIncoming(null, "compositeapplication", composite);
    assertTrue(preparedComposite.contains("$FileData"));
    String wiring = Files.readString(Path.of("src/main/resources/defaults/wiringproperties.dxl"));
    String preparedWiring = DxlImportFixes.prepareIncoming(null, "wiringproperties", wiring);
    assertFalse(preparedWiring.contains("name='$Body'"));

    assertEquals(null, DxlImportFixes.afterImport(null, "image", "ProbePng.png", image));
    assertEquals(
        null, DxlImportFixes.afterImport(null, "sharedcolumn", "ProbeSharedColumn", image));
    assertEquals(null, DxlImportFixes.afterImport(null, "view", "ProbeView", image));
    assertTrue(DxlImportFixes.hasAfterImportFix("image"));
    assertTrue(DxlImportFixes.hasAfterImportFix("sharedcolumn"));
    assertTrue(DxlImportFixes.hasAfterImportFix("agent"));
    assertTrue(DxlImportFixes.hasAfterImportFix("scriptlibrary"));
    assertTrue(DxlImportFixes.hasAfterImportFix("xpage"));
    assertTrue(DxlImportFixes.hasAfterImportFix("customcontrol"));
    assertTrue(DxlImportFixes.hasAfterImportFix("xspproperties"));
    assertTrue(DxlImportFixes.hasAfterImportFix("xpagesresource"));
    assertTrue(DxlImportFixes.hasPrepareIncomingFix("image"));
  }

  @Test
  void hideClientVariantTypesStayInLockstep() {
    assertEquals(HideVariantFix.TYPES, DxlImportFixes.BATCH_PREP_FIXES.get("hide_client_variant"));
  }

  @Test
  void catalogMarkdownContainsEveryRegisteredFixId() throws Exception {
    Path catalog = findRepoRoot().resolve("docs").resolve("dxl-roundtrip-fixes.md");
    assertTrue(Files.isRegularFile(catalog), "docs/dxl-roundtrip-fixes.md");
    String md = Files.readString(catalog, StandardCharsets.UTF_8);
    Set<String> ids = new LinkedHashSet<>();
    ids.addAll(DxlImportFixes.REGISTERED_FIXES.keySet());
    ids.addAll(DxlImportFixes.PREPARE_INCOMING_FIXES.keySet());
    ids.addAll(DxlImportFixes.BATCH_PREP_FIXES.keySet());
    for (String id : ids) {
      assertTrue(md.contains("`" + id + "`"), "catalog missing fix id `" + id + "`");
    }
  }

  @Test
  void importPathsCallDxlImportFixesPrepareIncoming() throws Exception {
    Path root = findRepoRoot();
    String importSrc =
        Files.readString(
            root.resolve(
                "extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/DesignElementImport.java"),
            StandardCharsets.UTF_8);
    String hideSrc =
        Files.readString(
            root.resolve(
                "extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/HideVariantFix.java"),
            StandardCharsets.UTF_8);
    assertTrue(importSrc.contains("DxlImportFixes.prepareIncoming"));
    assertTrue(importSrc.contains("\"scriptlibrary\", \"about\", \"using\", \"navigator\""));
    assertFalse(importSrc.contains("TableDxlFix.prepareIncomingDxl"));
    assertFalse(importSrc.contains("FormulaDxlFix.prepareIncomingDxl"));
    assertFalse(importSrc.contains("PictureDxlFix.prepareIncomingDxl"));
    assertFalse(importSrc.contains("FramesetDxlFix.prepareIncomingDxl"));
    assertFalse(importSrc.contains("ViewDxlFix.prepareIncomingDxl"));
    assertTrue(hideSrc.contains("DxlImportFixes.prepareIncoming"));
    assertFalse(hideSrc.contains("TableDxlFix.prepareIncomingDxl"));
    String sameTitleSrc =
        Files.readString(
            root.resolve(
                "extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/SameTitleDupFix.java"),
            StandardCharsets.UTF_8);
    assertTrue(sameTitleSrc.contains("DxlImportFixes.prepareIncoming"));
    String dryRunSrc =
        Files.readString(
            root.resolve(
                "extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/DesignValidateDryRun.java"),
            StandardCharsets.UTF_8);
    assertTrue(dryRunSrc.contains("if (!imported)"));
    String listSrc =
        Files.readString(
            root.resolve(
                "extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/ListImages.java"),
            StandardCharsets.UTF_8);
    assertTrue(listSrc.contains("isDbIconName"));
  }

  private static Path findRepoRoot() {
    Path here = Path.of("").toAbsolutePath().normalize();
    for (Path p = here; p != null; p = p.getParent()) {
      if (Files.isRegularFile(p.resolve("docs").resolve("dxl-roundtrip-fixes.md"))) {
        return p;
      }
      Path nested = p.resolve("..").normalize();
      if (Files.isRegularFile(nested.resolve("docs").resolve("dxl-roundtrip-fixes.md"))) {
        return nested;
      }
    }
    Path fromExtension = here.resolve("..").normalize();
    if (Files.isRegularFile(fromExtension.resolve("docs").resolve("dxl-roundtrip-fixes.md"))) {
      return fromExtension;
    }
    return here;
  }
}
