package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
