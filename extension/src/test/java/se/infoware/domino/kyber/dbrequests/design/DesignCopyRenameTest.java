package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class DesignCopyRenameTest {

  @Test
  void styleSheetCopyAcceptsTheLiveStylesheetresourceRoot() throws Exception {
    String roots = DesignCopyRename.rootHints("stylesheet");
    assertTrue(roots.contains("stylesheetresource"));
    String dxl =
        """
        <?xml version='1.0'?>
        <stylesheetresource name='ProbeCss.css' xmlns='http://www.lotus.com/dxl'>
        <filedata>Ym9keQ==</filedata>
        </stylesheetresource>
        """;
    String renamed = DesignDxl.withName(DesignDxl.forNewNote(dxl), "DeepCss.css", roots.split(","));
    assertTrue(renamed.contains("DeepCss.css"));
  }

  @Test
  void javaSourceCopyRewritesThePublicType() throws Exception {
    String dxl;
    try (InputStream in = getClass().getResourceAsStream("/defaults/javasource.dxl")) {
      dxl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    String source = JavaSourceKinds.withName(dxl, "IssueJavaClass.java");
    String copied =
        DesignCopyRename.renamedDxl(
            "javasource",
            DesignDxl.forNewNote(source),
            "IssueCopyJava.java",
            DesignCopyRename.rootHints("javasource"));
    assertTrue(copied.contains("IssueCopyJava.java"));
    Pattern raw =
        Pattern.compile(
            "<rawitemdata[^>]*+>\\s*+([A-Za-z0-9+/=]++(?:\\s++[A-Za-z0-9+/=]++)*+)\\s*+</rawitemdata>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    Matcher m = raw.matcher(copied);
    assertTrue(m.find());
    byte[] bytes = Base64.getDecoder().decode(m.group(1).replaceAll("\\s+", ""));
    String java = new String(bytes, 42, bytes.length - 42, StandardCharsets.UTF_8);
    assertTrue(java.contains("public class IssueCopyJava"));
    assertFalse(java.contains("public class IssueJavaClass"));

    String form =
        DesignCopyRename.renamedDxl("form", "<form name='SmokeForm'/>", "SmokeFormCopy", "form");
    assertTrue(form.contains("SmokeFormCopy"));
  }
}
