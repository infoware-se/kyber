package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FilePayloadFixTest {

  @Test
  void extractsAndReplacesXspPropertiesFileData() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xspproperties.dxl"));
    String payload = FilePayloadFix.extractPayload(dxl);
    assertTrue(payload != null && payload.length() > 20);
    assertEquals(182, FilePayloadFix.fileSizeOf(payload));
    String replaced = FilePayloadFix.replacePayload(dxl, payload);
    assertEquals(payload, FilePayloadFix.extractPayload(replaced));
    assertTrue(replaced.contains("<number>182</number>"));
  }

  @Test
  void afterImportIgnoresMissingDatabase() {
    assertEquals(
        null, FilePayloadFix.applyAfterImport(null, null, "xspproperties", null, "<note/>"));
  }

  @Test
  void extractAndReplaceCoverFileObjectAndEmptyInputs() throws Exception {
    assertEquals(null, FilePayloadFix.extractPayload(null));
    assertEquals(null, FilePayloadFix.extractPayload("  "));
    assertEquals(null, FilePayloadFix.extractPayload("<note/>"));
    assertEquals("<note/>", FilePayloadFix.replacePayload("<note/>", null));
    assertEquals(null, FilePayloadFix.replacePayload(null, "QQ=="));
    assertEquals("<note/>", FilePayloadFix.replacePayload("<note/>", "QQ=="));
    assertEquals(0, FilePayloadFix.fileSizeOf(null));
    assertEquals(0, FilePayloadFix.fileSizeOf("!!!!"));
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpagesresource.dxl"));
    String payload = FilePayloadFix.extractPayload(starter);
    String replaced = FilePayloadFix.replacePayload(starter, payload);
    assertEquals(payload, FilePayloadFix.extractPayload(replaced));
    String fileObject = Files.readString(Path.of("src/main/resources/defaults/fileresource.dxl"));
    String objectPayload = FilePayloadFix.extractPayload(fileObject);
    String objectReplaced = FilePayloadFix.replacePayload(fileObject, payload);
    assertEquals(payload, FilePayloadFix.extractPayload(objectReplaced));
    assertEquals(
        "<filedata>QQ==</filedata>",
        FilePayloadFix.replacePayload("<filedata>QQ==</filedata>", "QQ=="));
    assertEquals(objectPayload, FilePayloadFix.extractPayload(fileObject));
    assertTrue(
        FilePayloadFix.applyAfterImport(null, null, "fileresource", "Smoke.txt", "<note/>")
            == null);
    assertEquals(
        null, FilePayloadFix.applyAfterImport(null, null, "fileresource", "Smoke.txt", starter));
  }

  @Test
  void replacePayloadUpdatesFileSizeWhenTheBodyChanges() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xspproperties.dxl"));
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpagesresource.dxl"));
    String empty = FilePayloadFix.extractPayload(starter);
    String replaced = FilePayloadFix.replacePayload(dxl, empty);
    assertEquals(empty, FilePayloadFix.extractPayload(replaced));
    assertFalse(replaced.contains("<number>182</number>"));
    assertEquals(0, FilePayloadFix.fileSizeOf(empty));
  }

  @Test
  void prepareIncomingRewritesFileObjectIntoCdFileData() {
    String payload = java.util.Base64.getEncoder().encodeToString("Hello from KyberWeb".getBytes());
    String dxl =
        "<note class='form'><item name='$TITLE'><text>KyberWeb.txt</text></item>"
            + "<item name='$FileSize'><number>19</number></item>"
            + "<filedata>"
            + payload
            + "</filedata></note>";
    String prepared = FilePayloadFix.prepareIncomingDxl(dxl);
    assertTrue(prepared.contains("$FileData"));
    assertFalse(prepared.contains("<filedata>"));
    String stored = FilePayloadFix.extractPayload(prepared);
    assertEquals(19, FilePayloadFix.fileSizeOf(stored));
    assertEquals(
        "Hello from KyberWeb", new String(CdFileData.bodyBytes(CdFileData.decode(stored))));
    byte[] raw = CdFileData.decode(stored);
    assertEquals(19, raw[30] & 0xff);
    assertEquals(20, raw[32] & 0xff);
    byte[] even = CdFileData.wrapBody("Hello from KyberWe".getBytes());
    assertEquals(18, even[30] & 0xff);
    assertEquals(18, even[32] & 0xff);
    assertEquals(18, CdFileData.bodyBytes(even).length);
  }
}
