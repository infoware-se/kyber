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
  void replacePayloadUpdatesFileSizeWhenTheBodyChanges() throws Exception {
    String dxl = Files.readString(Path.of("src/main/resources/defaults/xspproperties.dxl"));
    String starter = Files.readString(Path.of("src/main/resources/defaults/xpagesresource.dxl"));
    String empty = FilePayloadFix.extractPayload(starter);
    String replaced = FilePayloadFix.replacePayload(dxl, empty);
    assertEquals(empty, FilePayloadFix.extractPayload(replaced));
    assertFalse(replaced.contains("<number>182</number>"));
    assertEquals(0, FilePayloadFix.fileSizeOf(empty));
  }
}
