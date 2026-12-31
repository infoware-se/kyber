package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class JavaSourceKindsWithNameTest {

  private static final Pattern RAW =
      Pattern.compile(
          "<rawitemdata[^>]*+>\\s*+([A-Za-z0-9+/=]++(?:\\s++[A-Za-z0-9+/=]++)*+)\\s*+</rawitemdata>",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  @Test
  void withNameRewritesEmbeddedStarterPackageAndType() throws Exception {
    String dxl;
    try (InputStream in = getClass().getResourceAsStream("/defaults/javasource.dxl")) {
      dxl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    String out = JavaSourceKinds.withName(dxl, "com/example/HelloWorld.java");
    assertTrue(out.contains(">com/example/HelloWorld.java<"));
    assertTrue(
        out.contains("name='com/example/HelloWorld.java'")
            || out.contains("name=\"com/example/HelloWorld.java\""));
    assertFalse(out.contains("name='se/infoware/kyber/NewJava.java'"));
    assertFalse(
        out.toLowerCase().contains("$classdata0"), "compiled class items should be stripped");
    assertFalse(out.toLowerCase().contains("$classsize0"));

    Matcher m = RAW.matcher(out);
    assertTrue(m.find(), "$FileData missing");
    byte[] raw = Base64.getDecoder().decode(m.group(1).replaceAll("\\s+", ""));
    assertTrue(raw.length > 42);
    String source = new String(raw, 42, raw.length - 42, StandardCharsets.UTF_8);
    assertTrue(source.contains("package com.example;"));
    assertTrue(source.contains("public class HelloWorld"));
  }

  @Test
  void detectReadsClassFromEmbeddedStarter() throws Exception {
    String dxl;
    try (InputStream in = getClass().getResourceAsStream("/defaults/javasource.dxl")) {
      dxl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    assertTrue(JavaSourceKinds.CLASS.equals(JavaSourceKinds.detect(dxl)));
  }

  @Test
  void alignToFileNameRewritesCopiedPublicType() throws Exception {
    String dxl;
    try (InputStream in = getClass().getResourceAsStream("/defaults/javasource.dxl")) {
      dxl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    String named = JavaSourceKinds.withName(dxl, "IssueJavaClass.java");
    String copied = named.replace("IssueJavaClass.java", "IssueCopyJava.java");
    assertTrue(sourceOf(copied).contains("public class IssueJavaClass"));

    String aligned = JavaSourceKinds.alignToFileName(copied);
    String source = sourceOf(aligned);
    assertTrue(aligned.contains(">IssueCopyJava.java<"));
    assertTrue(source.contains("public class IssueCopyJava"));
    assertFalse(source.contains("public class IssueJavaClass"));

    String prepared = DxlImportFixes.prepareIncoming(null, "javasource", copied);
    assertTrue(sourceOf(prepared).contains("public class IssueCopyJava"));

    assertEquals("<form name='NoJava'/>", JavaSourceKinds.alignToFileName("<form name='NoJava'/>"));
    String unnamed = "<note class='form'><item name='$TITLE'><text> </text></item></note>";
    assertEquals(unnamed, JavaSourceKinds.alignToFileName(unnamed));
    String readme =
        "<note name='Readme.txt'><item name='$TITLE'><text>Readme.txt</text></item></note>";
    assertEquals(readme, JavaSourceKinds.alignToFileName(readme));

    String broken =
        "<note name='Broken.java'><item name='$TITLE'><text>Broken.java</text></item>"
            + "<item name='$FileData'><rawitemdata>A</rawitemdata></item></note>";
    assertEquals(broken, DxlImportFixes.prepareIncoming(null, "javasource", broken));
  }

  private static String sourceOf(String dxl) {
    Matcher m = RAW.matcher(dxl);
    assertTrue(m.find(), "$FileData missing");
    byte[] raw = Base64.getDecoder().decode(m.group(1).replaceAll("\\s+", ""));
    assertTrue(raw.length > 42);
    return new String(raw, 42, raw.length - 42, StandardCharsets.UTF_8);
  }
}
