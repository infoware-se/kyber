package se.infoware.domino.kyber.dbrequests.design;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import org.w3c.dom.Document;

/**
 * Jazzer target for {@link DxlXml}. Scorecard looks for this Jazzer import outside {@code
 * src/test}. Parse failures stay expected. A successful parse must serialize and parse again.
 */
public final class DxlXmlFuzzer {

  private static final int MAX_CHARS = 65536;

  private DxlXmlFuzzer() {}

  public static void fuzzerTestOneInput(FuzzedDataProvider data) {
    String dxl = data.consumeRemainingAsString();
    if (dxl.length() > MAX_CHARS) {
      return;
    }
    Document doc;
    try {
      doc = DxlXml.parse(dxl);
    } catch (Exception parseFailed) {
      return;
    }
    try {
      String xml = DxlXml.toXml(doc);
      DxlXml.parse(xml);
    } catch (Exception roundTripFailed) {
      throw new RuntimeException("DxlXml round trip failed", roundTripFailed);
    }
  }
}
