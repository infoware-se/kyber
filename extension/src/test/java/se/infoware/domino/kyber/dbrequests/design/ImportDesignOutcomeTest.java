package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ImportDesignOutcomeTest {

  @Test
  void partialOnlyWhenSomeWritesAndSomeFailures() {
    assertFalse(ImportDesign.isPartial(0, 0));
    assertFalse(ImportDesign.isPartial(3, 0));
    assertFalse(ImportDesign.isPartial(0, 2));
    assertTrue(ImportDesign.isPartial(2, 1));
  }
}
