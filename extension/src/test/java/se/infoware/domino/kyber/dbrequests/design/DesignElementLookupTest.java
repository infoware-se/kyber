package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import org.junit.jupiter.api.Test;

class DesignElementLookupTest {

  @Test
  void dbIconStaysOffTheImagesCollection() throws Exception {
    assertTrue(DesignElementLookup.isDbIconName("$DBIcon"));
    assertTrue(DesignElementLookup.isDbIconName(" $dbicon "));
    assertFalse(DesignElementLookup.isDbIconName("SmokeImage.gif"));
    assertEquals("Hello.gif", DesignElementLookup.normalizeImageNameCheck("Hello.gif"));
    KeepExceptionWrongDataRequest error =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> DesignElementLookup.normalizeImageNameCheck("$DBIcon"));
    assertTrue(error.getMessage().contains("/dbicon"));
  }
}
