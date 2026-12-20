package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HideClientTest {

  @Test
  void hideFromFlagsMapsNotesWebMobileBits() {
    assertEquals("", HideClient.hideFromFlags(null));
    assertEquals("", HideClient.hideFromFlags("~C4gP"));
    assertEquals("web", HideClient.hideFromFlags("~C4gw"));
    assertEquals("notes mobile", HideClient.hideFromFlags("n1"));
    assertEquals("notes web mobile", HideClient.hideFromFlags("nw1"));
  }

  @Test
  void hideKeyReadsRootHideAttribute() {
    assertEquals("web mobile", HideClient.hideKey("<form name='A' hide='Web  Mobile'></form>"));
    assertEquals("", HideClient.hideKey("<page name='A'></page>"));
  }

  @Test
  void flagsWithClientHideRewritesNotesWebMobileBits() {
    assertEquals("~C4g1", HideClient.flagsWithClientHide("~C4g", "mobile"));
    assertEquals("~C4gw", HideClient.flagsWithClientHide("~C4g1", "web"));
    assertEquals("~C4g", HideClient.flagsWithClientHide("~C4gnw1", ""));
    assertEquals("~C4gnw1", HideClient.flagsWithClientHide("~C4g", "notes web mobile"));
  }
}
