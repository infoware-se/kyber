package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SharedColumnDxlFixTest {

  @Test
  void restoresADroppedSharedColumnFormula() {
    String incoming =
        """
        <sharedcolumn name='ProbeSharedColumn'>
        <column itemname='KyberSubject'>
        <columnheader title='Kyber Subject'/>
        <code event='value'><formula>KyberSubject</formula></code>
        </column>
        </sharedcolumn>
        """;
    String exported =
        """
        <sharedcolumn name='ProbeSharedColumn'>
        <column itemname='KyberSubject'>
        <columnheader title='Kyber Subject'/>
        </column>
        </sharedcolumn>
        """;
    String restored = SharedColumnDxlFix.restoreFormulas(exported, incoming);
    assertTrue(restored.contains("<formula>KyberSubject</formula>"));
  }

  @Test
  void restoresADroppedViewColumnFormula() {
    String incoming =
        """
        <view name='ProbeView'>
        <column itemname='Subject'><columnheader title='Subject'/>
        <code event='value'><formula>Subject</formula></code></column>
        </view>
        """;
    String exported =
        """
        <view name='ProbeView'>
        <column itemname='Subject'><columnheader title='Subject'/></column>
        </view>
        """;
    String restored = SharedColumnDxlFix.restoreFormulas(exported, incoming);
    assertTrue(restored.contains("<formula>Subject</formula>"));
    assertFalse(SharedColumnDxlFix.restoreFormulas(restored, incoming).isBlank());
  }

  @Test
  void readsIncomingColumnFormulasInOrder() {
    String dxl =
        """
        <view name='ProbeView'>
        <column itemname='Subject'><code event='value'><formula>Subject</formula></code></column>
        <column itemname='$1'><code event='value'><formula>@DocNumber</formula></code></column>
        </view>
        """;
    assertEquals(List.of("Subject", "@DocNumber"), SharedColumnDxlFix.incomingFormulas(dxl));
  }

  @Test
  void splicesLiveFormulasOntoColumnsThatLostThem() {
    String exported =
        """
        <view name='ProbeView'>
        <column itemname='Subject'><columnheader title='Subject'/></column>
        </view>
        """;
    String restored = SharedColumnDxlFix.spliceMissingFormulas(exported, List.of("Subject"));
    assertTrue(restored.contains("<formula>Subject</formula>"));
    assertEquals(restored, SharedColumnDxlFix.spliceMissingFormulas(restored, List.of("Subject")));
  }

  @Test
  void formulaRepairCoversTheRemainingBranches() {
    assertEquals(List.of(), SharedColumnDxlFix.incomingFormulas(null));
    assertEquals(List.of(), SharedColumnDxlFix.incomingFormulas("plain"));
    assertFalse(SharedColumnDxlFix.hasValueFormula(null));
    assertFalse(SharedColumnDxlFix.hasValueFormula("<column itemname='Subject'/>"));
    assertNull(SharedColumnDxlFix.restoreFormulas(null, "<view/>"));
    assertEquals("<view/>", SharedColumnDxlFix.restoreFormulas("<view/>", null));
    assertEquals("<view/>", SharedColumnDxlFix.spliceMissingFormulas("<view/>", List.of()));
    String escaped =
        SharedColumnDxlFix.spliceMissingFormulas(
            "<view><column itemname='X'></column></view>", List.of("A&B<C>"));
    assertTrue(escaped.contains("A&amp;B&lt;C&gt;"));
    String unescaped =
        SharedColumnDxlFix.restoreFormulas(
            "<view><column itemname='X'></column></view>",
            "<view><column itemname='X'><code"
                + " event='value'><formula>A&amp;B</formula></code></column></view>");
    assertTrue(unescaped.contains("A&amp;B"));
    String noValue =
        """
        <view name='ProbeView'>
        <column itemname='Subject'><code event='value'></code></column>
        <column itemname='Plain'></column>
        </view>
        """;
    assertEquals(List.of("", ""), SharedColumnDxlFix.incomingFormulas(noValue));
    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", "ProbeView", noValue));
    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", null, noValue));
    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", " ", noValue));
    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", "ProbeView", null));
    assertNull(SharedColumnDxlFix.applyAfterImport(null, "view", "ProbeView", "<view/>"));
    assertEquals(
        noValue, SharedColumnDxlFix.restoreExportedDxl(null, "view", "ProbeView", noValue));
    assertEquals(null, SharedColumnDxlFix.restoreExportedDxl(null, "view", "ProbeView", null));
    assertEquals("  ", SharedColumnDxlFix.restoreExportedDxl(null, "view", "ProbeView", "  "));
    assertEquals(noValue, SharedColumnDxlFix.restoreExportedDxl(null, "view", null, noValue));
    assertEquals(noValue, SharedColumnDxlFix.restoreExportedDxl(null, "view", " ", noValue));
    assertEquals(noValue, SharedColumnDxlFix.restoreExportedDxl(null, null, "ProbeView", noValue));
    assertEquals(
        noValue, SharedColumnDxlFix.restoreExportedDxl(null, "form", "ProbeView", noValue));
    assertEquals(
        "plain", SharedColumnDxlFix.restoreExportedDxl(null, "view", "ProbeView", "plain"));
    assertEquals(
        "<view><column itemname='X'></column></view>",
        SharedColumnDxlFix.spliceMissingFormulas(
            "<view><column itemname='X'></column></view>", java.util.Arrays.asList((String) null)));
    assertEquals(
        "<view><column itemname='X'></column></view>",
        SharedColumnDxlFix.spliceMissingFormulas(
            "<view><column itemname='X'></column></view>", List.of(" ")));
  }
}
