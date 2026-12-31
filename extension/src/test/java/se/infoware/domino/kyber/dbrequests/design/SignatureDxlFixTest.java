package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SignatureDxlFixTest {

  @Test
  void restoresMissingAssignedByAfterUpdatedBy() {
    String dxl =
        "<outline name='ProbeOutline'><noteinfo noteid='1'/>"
            + "<updatedby><name>CN=Writer</name></updatedby></outline>";
    String restored = SignatureDxlFix.restoreExportedDxl(dxl, "CN=Dantooine/O=onInfoware");
    assertTrue(
        restored.contains("<wassignedby><name>CN=Dantooine/O=onInfoware</name></wassignedby>"));
    assertEquals(restored, SignatureDxlFix.restoreExportedDxl(restored, "CN=Other"));
  }

  @Test
  void insertsAfterNoteinfoWhenUpdatedByIsMissing() {
    String dxl =
        "<fileresource name='ProbeFile.txt'><noteinfo noteid='2'></noteinfo></fileresource>";
    String restored = SignatureDxlFix.restoreExportedDxl(dxl, "CN=Signer/O=Example");
    assertTrue(restored.contains("</noteinfo><wassignedby><name>CN=Signer/O=Example</name>"));
    String selfClose = "<outline name='ProbeOutline'><noteinfo noteid='3'/></outline>";
    assertTrue(
        SignatureDxlFix.restoreExportedDxl(selfClose, "CN=Signer/O=Example")
            .contains("<noteinfo noteid='3'/><wassignedby>"));
    String bare = "<outline name='ProbeOutline'></outline>";
    assertTrue(
        SignatureDxlFix.restoreExportedDxl(bare, "CN=Signer/O=Example")
            .contains("<wassignedby><name>CN=Signer/O=Example</name></wassignedby></outline>"));
  }

  @Test
  void leavesUnsignedOrAlreadySignedDxlUnchanged() {
    String signed =
        "<page name='ProbePage'><wassignedby><name>CN=Dantooine/O=onInfoware</name>"
            + "</wassignedby></page>";
    assertEquals(signed, SignatureDxlFix.restoreExportedDxl(signed, "CN=Other"));
    String outline = "<outline name='ProbeOutline'></outline>";
    assertEquals(outline, SignatureDxlFix.restoreExportedDxl(outline, " "));
    assertEquals(outline, SignatureDxlFix.restoreExportedDxl(outline, null));
    assertEquals(null, SignatureDxlFix.restoreExportedDxl((String) null, "CN=Signer"));
    assertEquals("  ", SignatureDxlFix.restoreExportedDxl("  ", "CN=Signer"));
    assertEquals(
        outline, SignatureDxlFix.restoreExportedDxl((com.hcl.domino.data.Document) null, outline));
    String escaped =
        SignatureDxlFix.restoreExportedDxl(
            "<outline name='ProbeOutline'><updatedby><name>CN=Writer</name></updatedby></outline>",
            "CN=A&B<C>");
    assertTrue(escaped.contains("CN=A&amp;B&lt;C&gt;"));
    assertFalse(escaped.contains("CN=A&B<C>"));
  }
}
