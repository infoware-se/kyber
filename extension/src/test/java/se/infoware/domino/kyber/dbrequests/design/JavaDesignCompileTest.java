package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JavaDesignCompileTest {

  @Test
  void readsJavaSourcesAndLibraryRefsFromDxl() {
    String dxl =
        """
        <agent name='ProbeAgentJava'>
        <code event='action'><javaproject class='ProbeAgentJava.class'>
        <sharedlibraryref name='ProbeLibJava'/>
        <java name='ProbeAgentJava.java'>public class ProbeAgentJava {}</java>
        </javaproject></code>
        </agent>
        """;
    List<JavaDesignCompile.JavaSource> sources = JavaDesignCompile.sourcesFromDxl(dxl);
    assertEquals(1, sources.size());
    assertEquals("ProbeAgentJava.java", sources.get(0).fileName());
    assertTrue(sources.get(0).body().contains("class ProbeAgentJava"));
    assertEquals(List.of("ProbeLibJava"), JavaDesignCompile.libraryRefs(dxl));
    String listed =
        "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'><text>KyberLibJava</text>"
            + "</item></agent>";
    assertEquals(List.of("KyberLibJava"), JavaDesignCompile.libraryRefs(listed));
    String listedMany =
        "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'><textlist>"
            + "<text>KyberLibJava</text><text>KyberLibTwo</text></textlist></item></agent>";
    assertEquals(List.of("KyberLibJava", "KyberLibTwo"), JavaDesignCompile.libraryRefs(listedMany));
    String plainList =
        "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'>KyberLibJava"
            + "</item></agent>";
    assertEquals(List.of("KyberLibJava"), JavaDesignCompile.libraryRefs(plainList));
    String taggedPlain =
        "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'><textlist>KyberLibJava"
            + "</textlist></item></agent>";
    assertEquals(List.of("KyberLibJava"), JavaDesignCompile.libraryRefs(taggedPlain));
    assertTrue(
        JavaDesignCompile.libraryRefs(
                "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'><text"
                    + " KyberLibJava</item></agent>")
            .isEmpty());
    assertEquals(
        List.of("KyberLibJava"),
        JavaDesignCompile.libraryRefs(
            "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'><text>KyberLibJava"
                + "</item></agent>"));
    assertTrue(
        JavaDesignCompile.libraryRefs(
                "<agent name='KyberJavaLibRun'><item"
                    + " name='$SharedLibraryList'><text</item></agent>")
            .isEmpty());
    assertTrue(
        JavaDesignCompile.libraryRefs(
                "<agent name='KyberJavaLibRun'><item name='$SharedLibraryList'> </item></agent>")
            .isEmpty());
    assertTrue(JavaDesignCompile.libraryRefs("$SharedLibraryList").isEmpty());
    assertTrue(
        JavaDesignCompile.libraryRefs(
                "item name='$SharedLibraryList'><text>KyberLibJava</text></item>")
            .isEmpty());
    assertEquals(null, JavaDesignCompile.withSharedLibraryList(null));
    assertEquals("  ", JavaDesignCompile.withSharedLibraryList("  "));
    assertTrue(JavaDesignCompile.isJavaDesign("agent", dxl));
    assertFalse(JavaDesignCompile.isJavaDesign("form", dxl));
  }

  @Test
  void detectsCompiledClassFilesInsideAnObjectJar() throws Exception {
    byte[] empty = JavaDesignCompile.packJar(Map.of());
    assertFalse(JavaDesignCompile.hasCompiledClasses(empty));
    byte[] compiled =
        JavaDesignCompile.packJar(
            Map.of("ProbeLibJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    assertTrue(JavaDesignCompile.hasCompiledClasses(compiled));
    assertEquals(
        "cafe",
        new String(
            JavaDesignCompile.readJar(compiled).get("ProbeLibJava.class"),
            StandardCharsets.US_ASCII));
  }

  @Test
  void splicesMissingJarsIntoExportedDxl() throws Exception {
    byte[] source =
        JavaDesignCompile.packJar(
            Map.of(
                "ProbeLibJava.java",
                "public class ProbeLibJava {}".getBytes(StandardCharsets.UTF_8)));
    byte[] object =
        JavaDesignCompile.packJar(
            Map.of("ProbeLibJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    String exported =
        "<scriptlibrary name='ProbeLibJava'><code event='library'/></scriptlibrary>\n";
    String repaired = JavaDesignCompile.spliceJarItems(exported, source, object);
    assertTrue(repaired.contains(JavaDesignCompile.SOURCE_JAR));
    assertTrue(repaired.contains(JavaDesignCompile.OBJECT_JAR));
    assertTrue(repaired.contains("<filedata\n>"));
    assertTrue(repaired.contains("<created>"));
    assertTrue(repaired.contains("<modified>"));
    assertTrue(
        JavaDesignCompile.hasCompiledClasses(
            JavaDesignCompile.jarBytesFromDxl(repaired, JavaDesignCompile.OBJECT_JAR)));
    assertEquals(repaired, JavaDesignCompile.spliceJarItems(repaired, source, object));
  }

  @Test
  void readsObjectJarBytesFromIncomingDxl() throws Exception {
    byte[] object =
        JavaDesignCompile.packJar(
            Map.of("ProbeAgentJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    String b64 = Base64.getMimeEncoder(72, new byte[] {'\n'}).encodeToString(object);
    String dxl =
        "<agent name='ProbeAgentJava'><item name='$FILE'><object><file"
            + " name='%%object%%.jar'><filedata>"
            + b64
            + "</filedata></file></object></item></agent>";
    assertTrue(
        JavaDesignCompile.hasCompiledClasses(
            JavaDesignCompile.jarBytesFromDxl(dxl, JavaDesignCompile.OBJECT_JAR)));
  }

  @Test
  void compilesAPlainJavaClassWhenJavacIsPresent() throws Exception {
    if (JavaDesignCompile.findJavac() == null) {
      return;
    }
    Map<String, byte[]> classes =
        JavaDesignCompile.compileSources(
            List.of(
                new JavaDesignCompile.JavaSource(
                    "ProbePlain.java",
                    "public class ProbePlain { public static int n() { return 1; } }")),
            null);
    assertTrue(classes.keySet().stream().anyMatch(name -> name.endsWith("ProbePlain.class")));
  }

  @Test
  void compilesAnAgentAgainstAJavaLibraryJar() throws Exception {
    if (JavaDesignCompile.findJavac() == null) {
      return;
    }
    Map<String, byte[]> library =
        JavaDesignCompile.compileSources(
            List.of(
                new JavaDesignCompile.JavaSource(
                    "KyberLibJava.java",
                    "public class KyberLibJava { public static String hello() { return \"ok\"; }"
                        + " }")),
            null);
    byte[] libraryJar = JavaDesignCompile.packJar(library);
    Map<String, byte[]> agent =
        JavaDesignCompile.compileSources(
            List.of(
                new JavaDesignCompile.JavaSource(
                    "KyberJavaLibRun.java",
                    "public class KyberJavaLibRun { public String run() { return"
                        + " KyberLibJava.hello(); } }")),
            null,
            List.of(libraryJar));
    assertTrue(agent.keySet().stream().anyMatch(name -> name.endsWith("KyberJavaLibRun.class")));
    assertFalse(agent.keySet().stream().anyMatch(name -> name.endsWith("KyberLibJava.class")));
  }

  @Test
  void sourceJarMatchDetectsAChangedJavaBody() throws Exception {
    JavaDesignCompile.JavaSource original =
        new JavaDesignCompile.JavaSource("ProbeLibJava.java", "public class ProbeLibJava {}\r\n");
    byte[] source =
        JavaDesignCompile.packJar(
            Map.of(
                "ProbeLibJava.java",
                "public class ProbeLibJava {}\n".getBytes(StandardCharsets.UTF_8)));
    assertTrue(JavaDesignCompile.sourcesMatchJar(List.of(original), source));
    JavaDesignCompile.JavaSource changed =
        new JavaDesignCompile.JavaSource(
            "ProbeLibJava.java",
            "public class ProbeLibJava { public static int n() { return 1; } }");
    assertFalse(JavaDesignCompile.sourcesMatchJar(List.of(changed), source));
    assertFalse(JavaDesignCompile.sourcesMatchJar(List.of(original), new byte[0]));
    assertTrue(JavaDesignCompile.sourcesMatchJar(List.of(), null));
  }

  @Test
  void importDxlDropsJavaJarItemsSoSourceCanChange() throws Exception {
    byte[] source =
        JavaDesignCompile.packJar(
            Map.of(
                "ProbeLibJava.java",
                "public class ProbeLibJava {}".getBytes(StandardCharsets.UTF_8)));
    byte[] object =
        JavaDesignCompile.packJar(
            Map.of("ProbeLibJava.class", "cafe".getBytes(StandardCharsets.US_ASCII)));
    String exported =
        "<scriptlibrary name='ProbeLibJava'><code event='library'><javaproject>"
            + "<java name='ProbeLibJava.java'>public class ProbeLibJava { public static int n()"
            + " { return 1; } }</java></javaproject></code></scriptlibrary>\n";
    String withJars = JavaDesignCompile.spliceJarItems(exported, source, object);
    String forImport = JavaDesignCompile.dxlForImport("scriptlibrary", withJars);
    assertTrue(forImport.contains("return 1"));
    assertFalse(forImport.contains(JavaDesignCompile.SOURCE_JAR));
    assertFalse(forImport.contains(JavaDesignCompile.OBJECT_JAR));
    assertEquals(withJars, JavaDesignCompile.dxlForImport("form", withJars));
    String agent =
        "<agent name='KyberJavaLibRun'><code event='action'><javaproject>"
            + "<sharedlibraryref name='KyberLibJava'/>"
            + "<java name='KyberJavaLibRun.java'>public class KyberJavaLibRun {}</java>"
            + "</javaproject></code></agent>";
    String stamped = JavaDesignCompile.dxlForImport("agent", agent);
    assertTrue(stamped.contains("$SharedLibraryList"));
    assertTrue(stamped.contains("KyberLibJava"));
    assertEquals(stamped, JavaDesignCompile.withSharedLibraryList(stamped));
  }

  @Test
  void afterImportAndExportRepairIgnoreMissingDatabase() {
    assertEquals(
        null, JavaDesignCompile.applyAfterImport(null, "agent", "ProbeAgentJava", "<agent/>"));
    assertEquals(
        "<agent name='ProbeAgentJava'/>",
        JavaDesignCompile.restoreExportedDxl(
            null, "agent", "ProbeAgentJava", "<agent name='ProbeAgentJava'/>"));
  }
}
