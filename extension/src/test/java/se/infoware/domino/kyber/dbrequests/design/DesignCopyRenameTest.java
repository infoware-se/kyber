package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
