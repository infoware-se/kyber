package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DesignNamesTest {

  @Test
  void javaTypeNameFollowsTheDesignName() {
    assertEquals("JavaAgent", DesignNames.javaTypeName(null));
    assertEquals("JavaAgent", DesignNames.javaTypeName("  "));
    assertEquals("ProbeAgent", DesignNames.javaTypeName("folder/ProbeAgent"));
    assertEquals("ProbeLib", DesignNames.javaTypeName("ProbeLib.java"));
    assertEquals("Probe_Lib", DesignNames.javaTypeName("Probe-Lib"));
    assertEquals("A9Lives", DesignNames.javaTypeName("9Lives"));
    assertEquals("___", DesignNames.javaTypeName("..."));
    assertEquals("JavaAgent", DesignNames.javaTypeName("folder/"));
    assertEquals("ProbeLib", DesignNames.javaTypeName("C:\\\\lib\\\\ProbeLib.java"));
  }
}
