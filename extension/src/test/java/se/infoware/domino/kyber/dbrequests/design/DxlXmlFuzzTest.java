package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

class DxlXmlFuzzTest {

  private static final int CASES = 400;
  private static final long SEED = 20261224L;

  @Test
  void parseAndSerializeStayClosedOnRandomDxl(@TempDir Path dir) throws Exception {
    Path secret = dir.resolve("secret.txt");
    Files.writeString(secret, "kyber-xxe-secret", StandardCharsets.UTF_8);
    String uri = secret.toUri().toString();
    Random random = new Random(SEED);
    for (int i = 0; i < CASES; i++) {
      String dxl = sample(random, uri, i);
      try {
        Document doc = DxlXml.parse(dxl);
        String xml = DxlXml.toXml(doc);
        assertFalse(xml.contains("kyber-xxe-secret"), dxl);
        Document again = DxlXml.parse(xml);
        assertTrue(again.getDocumentElement() != null, xml);
      } catch (Exception error) {
        assertFalse(String.valueOf(error.getMessage()).contains("kyber-xxe-secret"), dxl);
      }
    }
  }

  private static String sample(Random random, String secretUri, int index) {
    return switch (random.nextInt(8)) {
      case 0 -> "<form name='F" + index + "' xmlns='http://www.lotus.com/dxl'><body/></form>";
      case 1 ->
          "<?xml version='1.0'?><!DOCTYPE form SYSTEM 'xmlschemas/domino_14_5_1.dtd'>"
              + "<form name='D"
              + index
              + "' xmlns='http://www.lotus.com/dxl'><body/></form>";
      case 2 ->
          "<?xml version='1.0'?><!DOCTYPE form [<!ENTITY xxe SYSTEM '"
              + secretUri
              + "'>]><form name='X' xmlns='http://www.lotus.com/dxl'>&xxe;</form>";
      case 3 -> "<form name='U" + index + "'><body>" + noise(random, 40) + "</body></form>";
      case 4 -> noise(random, 80);
      case 5 -> "<!DOCTYPE foo [<!ENTITY xxe SYSTEM '" + secretUri + "'>]><foo>&xxe;</foo>";
      case 6 ->
          "<?xml version='1.0' encoding='utf-8'?><view name='V"
              + index
              + "' xmlns='http://www.lotus.com/dxl'><code>"
              + noise(random, 20)
              + "</code></view>";
      default -> "<form xmlns='http://www.lotus.com/dxl'>" + noise(random, 60);
    };
  }

  private static String noise(Random random, int max) {
    int length = 1 + random.nextInt(max);
    String alphabet = "<>&'\"/=\nabcXYZ0123[]!;";
    StringBuilder out = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      out.append(alphabet.charAt(random.nextInt(alphabet.length())));
    }
    return out.toString();
  }
}
