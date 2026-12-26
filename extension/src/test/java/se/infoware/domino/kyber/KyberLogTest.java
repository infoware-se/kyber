package se.infoware.domino.kyber;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class KyberLogTest {

  @Test
  void oneLineReplacesCarriageReturnAndLineFeed() {
    assertEquals("a b c", KyberLog.oneLine("a\rb\nc"));
    assertEquals("", KyberLog.oneLine(null));
  }

  @Test
  void loggerUsesTheSharedRootName() {
    assertEquals(KyberLog.ROOT, KyberLog.logger().getName());
    assertSame(KyberLog.logger(), KyberLog.logger());
  }
}
