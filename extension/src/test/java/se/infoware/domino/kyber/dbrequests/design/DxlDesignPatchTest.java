package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class DxlDesignPatchTest {

  @Test
  void cleanImporterLogIsReturned() throws IOException {
    assertEquals(
        "imported",
        DxlDesignPatch.requireCleanImportLog(false, "imported", "DXL import logged an error"));
  }

  @Test
  void loggedImporterErrorFailsTheWrite() {
    IOException withLog =
        assertThrows(
            IOException.class,
            () ->
                DxlDesignPatch.requireCleanImportLog(
                    true, "  Error: launch settings  ", "DXL import logged an error"));
    assertEquals("Error: launch settings", withLog.getMessage());

    IOException blankLog =
        assertThrows(
            IOException.class,
            () -> DxlDesignPatch.requireCleanImportLog(true, "  ", "DXL import logged an error"));
    assertEquals("DXL import logged an error", blankLog.getMessage());
  }
}
