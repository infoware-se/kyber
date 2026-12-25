package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import org.junit.jupiter.api.Test;

class KyberRequestTest {

  @Test
  void ordinaryDesignRouteRefusesKeepConfig() {
    assertFalse(new ListForms().keepConfigBootstrap());
    assertFalse(new DeleteForm().keepConfigBootstrap());
    KeepExceptionWrongDataRequest refused =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> KyberRequest.requireOpenedDatabase("KeepConfig.nsf", false, false));
    assertTrue(refused.getMessage().contains("KeepConfig"));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> KyberRequest.requireOpenedDatabase("Server!!KeepConfig.nsf", true, false));
  }

  @Test
  void bootstrapMayOpenKeepConfig() {
    assertTrue(new ImportDesign().keepConfigBootstrap());
    assertTrue(new CreateDatabase().keepConfigBootstrap());
    assertTrue(new CreateDatabaseFromTemplate().keepConfigBootstrap());
    assertTrue(new ListDatabases().keepConfigBootstrap());
    assertDoesNotThrow(() -> KyberRequest.requireOpenedDatabase("KeepConfig.nsf", false, true));
  }

  @Test
  void unmarkedDatabaseIsStillRefused() {
    assertDoesNotThrow(() -> KyberRequest.requireOpenedDatabase("kybertest.nsf", true, false));
    KeepException refused =
        assertThrows(
            KeepException.class,
            () -> KyberRequest.requireOpenedDatabase("names.nsf", false, false));
    assertTrue(refused.getMessage().contains("Not Kyber enabled"));
  }
}
