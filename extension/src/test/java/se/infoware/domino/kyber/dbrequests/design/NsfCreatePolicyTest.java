package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.DominoClient;
import com.hcl.domino.DominoException;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.security.AclFlag;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

class NsfCreatePolicyTest {

  @Test
  void blankCreateDatabasesFieldAllowsEveryone() {
    assertTrue(DesignAccess.createAccessAllowsEveryone(null));
    assertTrue(DesignAccess.createAccessAllowsEveryone(List.of()));
    assertTrue(DesignAccess.createAccessAllowsEveryone(List.of("")));
    assertTrue(DesignAccess.createAccessAllowsEveryone(List.of("  ")));
    assertFalse(DesignAccess.createAccessAllowsEveryone(List.of("LocalDomainAdmins")));
  }

  @Test
  void createDatabasesFieldHonorsGroupsAndCertifiers() {
    List<String> admin = List.of("CN=Domino Administrator/O=Renovations", "LocalDomainAdmins");
    assertTrue(DesignAccess.createAccessAllows(List.of("LocalDomainAdmins"), admin));
    assertTrue(DesignAccess.createAccessAllows(List.of("CN=LocalDomainAdmins"), admin));
    assertFalse(
        DesignAccess.createAccessAllows(List.of("LocalDomainAdmins"), List.of("OtherGroup")));
    assertTrue(
        DesignAccess.createAccessAllows(
            List.of("*/Sales/East/Renovations"),
            List.of("CN=Alice/OU=Sales/OU=East/O=Renovations")));
    assertTrue(
        DesignAccess.createAccessAllows(
            List.of("*/Sales/East/Renovations"), List.of("Bob/Team/Sales/East/Renovations")));
    assertFalse(
        DesignAccess.createAccessAllows(
            List.of("*/Sales/East/Renovations"), List.of("Carol/East/Renovations")));
    assertTrue(
        DesignAccess.createAccessAllows(
            List.of("OtherGroup, */Renovations"), List.of("CN=Alice/OU=Sales/O=Renovations")));
    assertTrue(
        DesignAccess.createAccessAllows(
            List.of("*($Users)"),
            List.of("CN=Alice/O=Renovations"),
            view -> "($Users)".equals(view)));
    assertFalse(
        DesignAccess.createAccessAllows(
            List.of("*($Users)"), List.of("CN=Alice/O=Renovations"), view -> false));
  }

  @Test
  void missingFileMayBeCreated() {
    assertTrue(ImportDesign.isMissingDatabase(new DominoException(259, "File does not exist")));
    assertTrue(ImportDesign.isMissingDatabase(new RuntimeException("File not found")));
  }

  @Test
  void otherOpenFailuresAreNotTreatedAsMissing() {
    assertFalse(
        ImportDesign.isMissingDatabase(
            new DominoException(1280, "You are not authorized to perform that operation")));
    assertFalse(ImportDesign.isMissingDatabase(new RuntimeException("database is locked")));
  }

  @Test
  void encryptionDefaultsToNone() throws Exception {
    assertEquals(DominoClient.Encryption.None, ImportDesign.encryptionOf(null));
    assertEquals(DominoClient.Encryption.None, ImportDesign.encryptionOf("  "));
    assertEquals(DominoClient.Encryption.AES256, ImportDesign.encryptionOf("AES-256"));
  }

  @Test
  void compileQueryDefaultsTrueAndHonorsFalse() {
    assertTrue(ImportDesign.compileOf(null));
    assertTrue(ImportDesign.compileOf(new JsonObject()));
    assertTrue(ImportDesign.compileOf(new JsonObject().put("compile", true)));
    assertTrue(ImportDesign.compileOf(new JsonObject().put("compile", "true")));
    assertFalse(ImportDesign.compileOf(new JsonObject().put("compile", false)));
    assertFalse(ImportDesign.compileOf(new JsonObject().put("compile", "false")));
    assertFalse(ImportDesign.compileOf(new JsonObject().put("compile", "0")));
  }

  @Test
  void importSuccessRequiresCleanCompile() {
    assertTrue(ImportDesign.importSucceeded(0, new JsonObject().put("errorCount", 0)));
    assertTrue(ImportDesign.importSucceeded(0, null));
    assertFalse(ImportDesign.importSucceeded(1, new JsonObject().put("errorCount", 0)));
    assertFalse(ImportDesign.importSucceeded(0, new JsonObject().put("errorCount", 2)));
  }

  @Test
  void knownNsfsGetATitleWhenCreateOmitsDbTitle() {
    assertEquals("Kyber Design Elements", ImportDesign.defaultTitleForNewNsf("kyber.nsf"));
    assertEquals("Kyber Design Elements", ImportDesign.defaultTitleForNewNsf("Server!!kyber.nsf"));
    assertEquals("Kyber Smoke Test", ImportDesign.defaultTitleForNewNsf("kybertest.nsf"));
    assertNull(ImportDesign.defaultTitleForNewNsf("other.nsf"));
    assertTrue(ImportDesign.isDefaultNsfPath("kyber.nsf"));
    assertTrue(ImportDesign.isDefaultNsfPath("Server!!kyber.nsf"));
    assertFalse(ImportDesign.isDefaultNsfPath("kybertest.nsf"));
  }

  @Test
  void newNsfAclMatchesTheCurrentKyberDatabase() {
    var entries = DesignAcl.createdAclEntries();
    assertEquals(
        java.util.List.of(
            "-Default-",
            "Anonymous",
            "OtherDomainServers",
            "LocalKeepAdmins",
            "LocalDomainAdmins",
            "LocalDomainServers"),
        entries.stream().map(DesignAcl.StarterEntry::name).toList());
    assertEquals(AclLevel.NOACCESS, level(entries, "-Default-"));
    assertEquals(AclLevel.NOACCESS, level(entries, "Anonymous"));
    assertEquals(AclLevel.NOACCESS, level(entries, "OtherDomainServers"));
    assertEquals(AclLevel.MANAGER, level(entries, "LocalKeepAdmins"));
    assertEquals(AclLevel.MANAGER, level(entries, "LocalDomainAdmins"));
    assertEquals(AclLevel.MANAGER, level(entries, "LocalDomainServers"));
    assertTrue(flags(entries, "LocalKeepAdmins").contains(AclFlag.GROUP));
    assertTrue(flags(entries, "LocalDomainAdmins").contains(AclFlag.PERSON));
    assertTrue(flags(entries, "LocalDomainServers").contains(AclFlag.SERVER));
    assertFalse(flags(entries, "LocalKeepAdmins").contains(AclFlag.NODELETE));
    assertFalse(flags(entries, "LocalDomainAdmins").contains(AclFlag.NOREPLICATE));
  }

  @Test
  void otherNewNsfAclMatchesKyberBlankReference() {
    var entries = DesignAcl.applicationAclEntries("CN=Creator/O=Example", "CN=Server/O=Example");
    assertEquals(AclLevel.NOACCESS, level(entries, "-Default-"));
    assertEquals(AclLevel.NOACCESS, level(entries, "Anonymous"));
    assertEquals(AclLevel.NOACCESS, level(entries, "OtherDomainServers"));
    assertTrue(flags(entries, "OtherDomainServers").contains(AclFlag.SERVER));
    assertTrue(flags(entries, "OtherDomainServers").contains(AclFlag.GROUP));
    assertEquals(AclLevel.MANAGER, level(entries, "CN=Creator/O=Example"));
    assertTrue(flags(entries, "CN=Creator/O=Example").contains(AclFlag.PERSON));
    assertFalse(
        entries.stream().map(DesignAcl.StarterEntry::name).anyMatch("CN=Server/O=Example"::equals));
    assertEquals(AclLevel.MANAGER, level(entries, "LocalDomainAdmins"));
    assertTrue(flags(entries, "LocalDomainAdmins").contains(AclFlag.PERSON));
    assertTrue(flags(entries, "LocalDomainAdmins").contains(AclFlag.GROUP));
    assertEquals(List.of(), roles(entries, "LocalDomainAdmins"));
    assertEquals(AclLevel.MANAGER, level(entries, "LocalDomainServers"));
    assertTrue(flags(entries, "LocalDomainServers").contains(AclFlag.SERVER));
    assertTrue(flags(entries, "LocalDomainServers").contains(AclFlag.GROUP));
    assertFalse(
        entries.stream().map(DesignAcl.StarterEntry::name).anyMatch("LocalKeepAdmins"::equals));
  }

  private static AclLevel level(java.util.List<DesignAcl.StarterEntry> entries, String name) {
    return entries.stream()
        .filter(entry -> entry.name().equals(name))
        .findFirst()
        .orElseThrow()
        .level();
  }

  private static java.util.Collection<AclFlag> flags(
      java.util.List<DesignAcl.StarterEntry> entries, String name) {
    return entries.stream()
        .filter(entry -> entry.name().equals(name))
        .findFirst()
        .orElseThrow()
        .flags();
  }

  private static List<String> roles(java.util.List<DesignAcl.StarterEntry> entries, String name) {
    return entries.stream()
        .filter(entry -> entry.name().equals(name))
        .findFirst()
        .orElseThrow()
        .roles();
  }

  @Test
  void writesRequireTheTargetAcl() {
    JsonArray design =
        new JsonArray().add(new JsonObject().put("type", "form").put("dxl", "<form/>"));
    JsonArray acl = new JsonArray().add(new JsonObject().put("type", "acl").put("dxl", "<acl/>"));
    JsonArray both = design.copy().add(acl.getJsonObject(0));
    assertEquals(AclLevel.DESIGNER, ImportDesign.requiredWriteLevel(design));
    assertEquals(AclLevel.MANAGER, ImportDesign.requiredWriteLevel(acl));
    assertEquals(AclLevel.MANAGER, ImportDesign.requiredWriteLevel(both));
    assertNull(ImportDesign.requiredWriteLevel(new JsonArray()));
    assertNull(ImportDesign.requiredWriteLevel(null));
  }

  @Test
  void newNsfGetsEmbeddedIconUnlessThePayloadSuppliesOne() {
    JsonArray forms =
        new JsonArray().add(new JsonObject().put("type", "form").put("dxl", "<form/>"));
    JsonArray ownIcon =
        new JsonArray().add(new JsonObject().put("type", "dbicon").put("dxl", "<imageresource/>"));
    JsonArray ownImage =
        new JsonArray()
            .add(
                new JsonObject()
                    .put("type", "image")
                    .put("dxl", "<imageresource name='$DBIcon'/>"));
    assertTrue(ImportDesign.shouldApplyDefaultDbIcon(true, "app.nsf", forms));
    assertTrue(ImportDesign.shouldApplyDefaultDbIcon(true, "kyber.nsf", forms));
    assertTrue(ImportDesign.shouldApplyDefaultDbIcon(true, "Server!!kyber.nsf", forms));
    assertFalse(ImportDesign.shouldApplyDefaultDbIcon(false, "app.nsf", forms));
    assertFalse(ImportDesign.shouldApplyDefaultDbIcon(true, "app.nsf", ownIcon));
    assertTrue(ImportDesign.shouldApplyDefaultDbIcon(true, "app.nsf", ownImage));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> ImportDesign.refuseImageDbIcon(ownImage.getJsonObject(0)));
    assertDoesNotThrow(() -> ImportDesign.refuseImageDbIcon(ownIcon.getJsonObject(0)));
    assertFalse(
        DesignDefaults.countsAsStarter(
            new JsonObject().put("type", "image").put("name", "$DBIcon")));
    assertTrue(
        DesignDefaults.countsAsStarter(new JsonObject().put("type", "form").put("name", "Main")));
    assertTrue(DesignDefaults.isXPagesProjectTemplate("xpagesresource", ".classpath"));
    assertTrue(XPagesProject.isSkeletonName("WEB-INF/faces-config.xml"));
    assertFalse(DesignDefaults.isXPagesProjectTemplate("xpagesresource", "kyber-empty.txt"));
    assertFalse(DesignDefaults.isXPagesProjectTemplate("form", ".classpath"));
    assertFalse(DesignDefaults.isXPagesProjectTemplate("xpagesresource", null));
    assertFalse(XPagesProject.isSkeletonName(null));
    assertFalse(XPagesProject.isSkeletonName(" "));
  }

  @Test
  void newKyberDatabaseExplainsItselfInAboutAndUsing() {
    String about = DefaultsDatabaseHelp.aboutDxl();
    String using = DefaultsDatabaseHelp.usingDxl();
    assertTrue(about.contains("<helpaboutdocument"));
    assertTrue(using.contains("<helpusingdocument"));
    assertTrue(about.contains("Kyber Design Elements"));
    assertTrue(using.contains("Kyber Design Elements"));
    assertTrue(about.contains("size='24pt'"));
    assertTrue(about.contains("size='12pt'"));
    assertTrue(about.contains("leftmargin='1in'"));
    assertTrue(about.contains("leftmargin='1.35in'"));
    assertTrue(about.contains("color='maroon'"));
    assertFalse(about.contains("size='16pt'"));
    String launch = DefaultsDatabaseHelp.notesLaunchAboutDxl();
    assertTrue(launch.contains("<launchsettings>"));
    assertTrue(launch.contains("whenopened='openaboutdocument'"));
    assertFalse(launch.contains("<databaseinfo>"));
    assertTrue(DefaultsDatabaseHelp.isUsageText(about));
    assertTrue(DefaultsDatabaseHelp.isUsageText(using));
    String aboutBody =
        about.substring(about.indexOf("<par def='1'>"), about.indexOf("</richtext>"));
    String usingBody =
        using.substring(using.indexOf("<par def='1'>"), using.indexOf("</richtext>"));
    assertEquals(aboutBody, usingBody);
    assertFalse(
        DesignDefaults.countsAsStarter(new JsonObject().put("type", "about").put("dxl", about)));
    assertTrue(
        DesignDefaults.countsAsStarter(
            new JsonObject()
                .put("type", "about")
                .put("dxl", "<helpaboutdocument><body>Own</body></helpaboutdocument>")));
  }

  @Test
  void prohibitRefreshFlagIsTheLetterP() {
    assertEquals("34Ci~Q", DbIcon.flagsAllowingRefresh("34Ci~QP"));
    assertEquals("34Ci~Q", DbIcon.flagsAllowingRefresh("34Ci~Q"));
    assertTrue(DbIcon.isImportOnlyFlagsExt("D"));
    assertFalse(DbIcon.isImportOnlyFlagsExt(""));
  }

  @Test
  void keepConfigCannotBeCreatedOrDeleted() {
    assertTrue(ImportDesign.isKeepConfig("KeepConfig.nsf"));
    assertTrue(ImportDesign.isKeepConfig("Server!!KeepConfig.nsf"));
    assertFalse(ImportDesign.isKeepConfig("kybertest.nsf"));
    assertFalse(ImportDesign.isKeepConfig("mail/KeepConfig.nsf.bak"));
    assertEquals("", ImportDesign.serverAndPath(null)[0]);
    assertEquals("", ImportDesign.serverAndPath(null)[1]);
    assertEquals("Server", ImportDesign.serverAndPath("Server!!mail/a.nsf")[0]);
    assertEquals("mail/a.nsf", ImportDesign.serverAndPath("Server!!mail/a.nsf")[1]);
  }

  @Test
  void unknownEncryptionIsRejected() {
    assertThrows(KeepExceptionWrongDataRequest.class, () -> ImportDesign.encryptionOf("rot13"));
  }
}
