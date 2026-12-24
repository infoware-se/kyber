package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

class DxlXmlTest {

  @Test
  void parseAcceptsDesignerDoctype() throws Exception {
    Document doc =
        DxlXml.parse(
            """
            <?xml version='1.0' encoding='utf-8'?>
            <!DOCTYPE form SYSTEM 'xmlschemas/domino_14_5_1.dtd'>
            <form name='X' xmlns='http://www.lotus.com/dxl'><body/></form>
            """);
    assertEquals("form", doc.getDocumentElement().getLocalName());
    assertEquals("X", doc.getDocumentElement().getAttribute("name"));
  }

  @Test
  void parseDoesNotResolveExternalEntity(@TempDir Path dir) throws Exception {
    Path secret = dir.resolve("secret.txt");
    Files.writeString(secret, "kyber-xxe-secret", StandardCharsets.UTF_8);
    String uri = secret.toUri().toString();
    String dxl =
        "<?xml version='1.0'?>"
            + "<!DOCTYPE form [<!ENTITY xxe SYSTEM '"
            + uri
            + "'>]>"
            + "<form name='X' xmlns='http://www.lotus.com/dxl'>&xxe;</form>";
    try {
      Document doc = DxlXml.parse(dxl);
      String text = doc.getDocumentElement().getTextContent();
      assertFalse(text.contains("kyber-xxe-secret"));
    } catch (Exception error) {
      assertFalse(String.valueOf(error.getMessage()).contains("kyber-xxe-secret"));
    }
  }

  @Test
  void toXmlKeepsRootName() throws Exception {
    Document doc = DxlXml.parse("<form name='X' xmlns='http://www.lotus.com/dxl'><body/></form>");
    String xml = DxlXml.toXml(doc);
    assertTrue(xml.contains("<form"));
    assertTrue(xml.contains("name=\"X\"") || xml.contains("name='X'"));
  }
}
