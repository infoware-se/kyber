package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class DxlScanTest {

  @Test
  void tagEndKeepsQuotedGreaterThan() {
    String tag = "<form name='URL -> X' replicaid='AAA'>";
    assertEquals(tag.length() - 1, DxlScan.tagEnd(tag, 0));
  }

  @Test
  void peelQuotedAttrsStaysInsideTags() {
    String dxl =
        "<form name='URL -> X' replicaid='AAA'><formula>ReplicaID=\"BBB\"</formula></form>";
    String out = DxlScan.peelQuotedAttrs(dxl, Set.of("replicaid"));
    assertFalse(out.contains("replicaid="));
    assertTrue(out.contains("ReplicaID=\"BBB\""));
    assertTrue(out.contains("name='URL -> X'"));
  }

  @Test
  void collapseEmptyElementPairsHonorsQuotedGreaterThan() {
    String dxl = "<actionbarstyle height='1 -> 2'></actionbarstyle>";
    assertEquals("<actionbarstyle height='1 -> 2'/>", DxlScan.collapseEmptyElementPairs(dxl));
  }

  @Test
  void hostileUnclosedQuoteFinishesQuickly() {
    String dxl = "<form name='" + "a".repeat(20000);
    long start = System.nanoTime();
    DxlScan.peelQuotedAttrs(dxl, Set.of("replicaid"));
    DxlScan.collapseEmptyElementPairs(dxl);
    DxlScan.hideValue(dxl);
    long ms = (System.nanoTime() - start) / 1_000_000L;
    assertTrue(ms < 1000, "scan took " + ms + " ms");
  }
}
