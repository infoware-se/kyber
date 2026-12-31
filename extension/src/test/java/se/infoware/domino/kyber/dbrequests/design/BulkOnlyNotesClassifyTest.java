package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BulkOnlyNotesClassifyTest {

  @Test
  void xpagesProjectFilesStayXpagesResources() {
    assertEquals("xpagesresource", BulkOnlyNotes.classify("kyber-empty.txt", "~C4g", ""));
    assertEquals("xpagesresource", BulkOnlyNotes.classify("WEB-INF/faces-config.xml", "", ""));
    assertEquals("webcontent", BulkOnlyNotes.classify("index.html", "", "w"));
    assertEquals("designnote", BulkOnlyNotes.classify("unid:ABC", "", ""));
  }

  @Test
  void typedOwnedUnidsWithoutADatabaseIsEmpty() {
    assertEquals(0, BulkOnlyNotes.typedOwnedUnids(null).size());
  }
}
