package se.infoware.domino.kyber;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class KyberLogTest {

  @Test
  void oneLineReplacesCarriageReturnAndLineFeed() {
    assertEquals("a b c", KyberLog.oneLine("a\rb\nc"));
    assertEquals("", KyberLog.oneLine(null));
  }
}
