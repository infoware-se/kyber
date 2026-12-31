package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class DesignDefaultsClasspathTest {

  @Test
  void normalizeTypeAcceptsPluralAndAliases() throws Exception {
    assertEquals("form", DesignDefaults.normalizeType("forms"));
    assertEquals("image", DesignDefaults.normalizeType("imageresource"));
    assertEquals("about", DesignDefaults.normalizeType("helpaboutdocument"));
    assertThrows(KeepExceptionWrongDataRequest.class, () -> DesignDefaults.normalizeType("nope"));
  }

  @Test
  void defaultNsfPathReadsPropertyOrFallback() {
    String path = DesignDefaults.defaultNsfPath();
    assertFalse(path.isBlank());
  }

  @Test
  void embeddedClasspathCoversKindedStarters() {
    assertTrue(DesignDefaults.classpathDxl("form").isPresent());
    String view = DesignDefaults.classpathDxl("view").orElseThrow();
    assertTrue(view.contains("<actionbar"));
    assertTrue(view.contains("bgcolor='#0066b0'"));
    assertTrue(view.contains("headerbgcolor='#0066b0'"));
    assertTrue(view.contains("altrowcolor='#f7f7f7'"));
    assertTrue(view.contains("color='#f7f7f7'"));
    assertTrue(view.contains("showinmenu='true'"));
    String form = DesignDefaults.classpathDxl("form").orElseThrow();
    assertTrue(form.contains("<actionbar"));
    assertTrue(form.contains("bgcolor='#0066b0'"));
    assertTrue(form.indexOf("<actionbar") < form.indexOf("<body"));
    String page = DesignDefaults.classpathDxl("page").orElseThrow();
    assertTrue(page.contains("<actionbar"));
    assertTrue(page.indexOf("<actionbar") < page.indexOf("<body"));
    String folder = DesignDefaults.classpathDxl("folder").orElseThrow();
    assertTrue(folder.contains("<actionbar"));
    assertTrue(folder.contains("showinmenu='true'"));
    String subform = DesignDefaults.classpathDxl("subform").orElseThrow();
    assertTrue(subform.contains("<actionbar"));
    assertTrue(subform.indexOf("<actionbar") < subform.indexOf("<body"));
    String column = DesignDefaults.classpathDxl("sharedcolumn").orElseThrow();
    assertTrue(column.contains("default='false'"));
    assertFalse(column.contains("default='true'"));
    String formula = DesignDefaults.classpathDxl("agent", "formula").orElseThrow();
    assertTrue(formula.contains("SELECT @All"));
    String simple = DesignDefaults.classpathDxl("agent", "simpleaction").orElseThrow();
    assertTrue(simple.contains("<simpleaction"));
    assertTrue(DesignDefaults.classpathDxl("agent", "lotusscript").isPresent());
    assertTrue(DesignDefaults.classpathDxl("agent", "formula").isPresent());
    assertTrue(DesignDefaults.classpathDxl("agent", "simpleaction").isPresent());
    assertTrue(DesignDefaults.classpathDxl("agent", "java").isPresent());
    assertTrue(DesignDefaults.classpathDxl("agent", "importedjava").isPresent());
    String clientJs = DesignDefaults.classpathDxl("scriptlibrary", "javascript").orElseThrow();
    assertEquals("javascript", ScriptLibraryKinds.detect(clientJs));
    String ssjs = DesignDefaults.classpathDxl("scriptlibrary", "ssjs").orElseThrow();
    assertTrue(ssjs.contains("$ServerJavaScriptLibrary"));
    assertFalse(ssjs.contains("for='server'"), "DTD code@for is only web or client");
    assertEquals("ssjs", ScriptLibraryKinds.detect(ssjs));
    assertTrue(ssjs.indexOf("<code") < ssjs.indexOf("<item"), "code must precede items");
    assertTrue(clientJs.indexOf("<code") < clientJs.indexOf("<item"));
    String javaLib = DesignDefaults.classpathDxl("scriptlibrary", "java").orElseThrow();
    assertTrue(javaLib.contains("public class DefaultJava"));
    String javaAgent = DesignDefaults.classpathDxl("agent", "java").orElseThrow();
    assertTrue(javaAgent.contains("documentset type='all'"));
    assertFalse(javaAgent.contains("agentContext"));
    assertTrue(DesignDefaults.classpathDxl("javasource", "class").isPresent());
    assertTrue(DesignDefaults.classpathDxl("javasource", "interface").isPresent());
    assertTrue(DesignDefaults.classpathDxl("javasource", "enum").isPresent());
    assertTrue(DesignDefaults.classpathDxl("xpage").isPresent());
    assertTrue(DesignDefaults.classpathDxl("xspproperties").isPresent());
    assertTrue(DesignDefaults.classpathDxl("xpagesresource").isPresent());
  }

  @Test
  void productDbIconShipsInTheJar() throws Exception {
    String dxl = DesignDefaults.productDbIconDxl().orElseThrow();
    assertTrue(dxl.contains("name='$DBIcon'"));
    assertTrue(dxl.contains("imagename='kyber-icon.png'"));
    assertFalse(dxl.contains("noreplace"));
    assertFalse(dxl.contains("replicaid"));
    assertFalse(dxl.contains("Dantooine"));
    assertFalse(dxl.contains("onInfoware"));
    assertFalse(dxl.contains("OneDrive"));
    Matcher png =
        Pattern.compile("(?is)<png>\\s*+([A-Za-z0-9+/=]++(?:\\s++[A-Za-z0-9+/=]++)*+)\\s*+</png>")
            .matcher(dxl);
    assertTrue(png.find());
    byte[] raw = Base64.getMimeDecoder().decode(png.group(1).replaceAll("\\s+", ""));
    assertEquals(3539, raw.length);
    assertEquals(64, readPngInt(raw, 16));
    assertEquals(64, readPngInt(raw, 20));
    assertTrue(DesignDefaults.classpathDxl("dbicon").isEmpty());
  }

  private static int readPngInt(byte[] png, int offset) {
    return ((png[offset] & 0xff) << 24)
        | ((png[offset + 1] & 0xff) << 16)
        | ((png[offset + 2] & 0xff) << 8)
        | (png[offset + 3] & 0xff);
  }

  @Test
  void alwaysPresentSingletonsAreNotEmbeddedStarters() {
    // Always present with NSF — blank baseline only, not create-from-default starters.
    assertTrue(DesignDefaults.classpathDxl("applicationproperties").isEmpty());
    assertTrue(DesignDefaults.classpathDxl("dbicon").isEmpty());
  }

  @Test
  void embeddedTypesIncludesOptionalSingletonsNotAlwaysPresent() {
    Set<String> embedded = DesignDefaults.embeddedTypes();
    assertTrue(embedded.contains("about"));
    assertTrue(embedded.contains("using"));
    assertTrue(embedded.contains("xspproperties"));
    assertTrue(embedded.contains("databasescript"));
    assertFalse(embedded.contains("applicationproperties"));
    assertFalse(embedded.contains("dbicon"));
  }

  @Test
  void xpagesProjectSkeletonResourcesExist() throws Exception {
    String[] files = {
      "project.dxl",
      "classpath.dxl",
      "resources-prefs.dxl",
      "plugin-xml.dxl",
      "manifest-mf.dxl",
      "build-properties.dxl",
      "faces-config.dxl",
      "activator-class.dxl",
      "activator-java.dxl",
      "xsp-properties.dxl"
    };
    for (String file : files) {
      String dxl = readResource("/defaults/xpages-project/" + file);
      assertFalse(dxl.contains("Dantooine"), file);
      assertFalse(dxl.contains("onInfoware"), file);
      assertFalse(dxl.contains("Mathias"), file);
      assertStarterPayloadHasNoTrailingNul(file, dxl);
    }
    String prefs = filePayload(readResource("/defaults/xpages-project/resources-prefs.dxl"));
    assertTrue(prefs.contains("encoding/<project>=UTF-8"));
    String project = filePayload(readResource("/defaults/xpages-project/project.dxl"));
    String plugin = filePayload(readResource("/defaults/xpages-project/plugin-xml.dxl"));
    String activator = filePayload(readResource("/defaults/xpages-project/activator-class.dxl"));
    String activatorJavaDxl = readResource("/defaults/xpages-project/activator-java.dxl");
    assertTrue(activatorJavaDxl.contains("Local/plugin/Activator.java"));
    assertFalse(activatorJavaDxl.contains("$FlagsExt"), "Local/ must not be WebContent-flagged");
    String activatorJava = filePayload(activatorJavaDxl);
    assertTrue(activatorJava.contains("PLUGIN_ID = \"kyber_nsf\""));
    // Generic starter is an empty local/ file (importable); skeleton .project stays under
    // xpages-project/.
    String resourceDxl = DesignDefaults.classpathDxl("xpagesresource").orElseThrow();
    assertTrue(resourceDxl.contains("local/Default-XPagesResource.txt"));
    assertFalse(resourceDxl.contains("keepdesign"));
    assertFalse(resourceDxl.contains("Dantooine"));
    assertFalse(resourceDxl.contains("onInfoware"));
    for (String payload : new String[] {project, plugin, activator, activatorJava}) {
      assertFalse(payload.contains("keepdesign"));
      assertFalse(payload.contains("Dantooine"));
      assertFalse(payload.contains("onInfoware"));
    }
    // Same-length CDFILE edits may pad the Eclipse project name with spaces.
    assertTrue(project.matches("(?s).*<name>kyber\\.nsf\\s*</name>.*"));
    assertTrue(plugin.contains("id=\"kyber_nsf\""));
    assertFalse(plugin.indexOf('\0') >= 0, "plugin.xml starter must not end with a trailing NUL");
    assertTrue(plugin.endsWith("</plugin>\n") || plugin.endsWith("</plugin>"));
    assertTrue(activator.contains("kyber_nsf"));
    assertFalse(project.contains("kyber_blank"));
    String manifest = filePayload(readResource("/defaults/xpages-project/manifest-mf.dxl"));
    assertTrue(manifest.contains("Bundle-SymbolicName: kyber_nsf;singleton:=true"));
    String classpath = filePayload(readResource("/defaults/xpages-project/classpath.dxl"));
    // Local/ is Designer's XPages scratch folder (not ODP-persisted). Listing it in
    // .classpath makes Designer report "missing required source folder: Local".
    assertFalse(classpath.contains("path=\"Local") || classpath.contains("path='Local"));
    assertFalse(plugin.contains("class=\"plugin.Activator\""));
  }

  private static String readResource(String path) throws Exception {
    try (var in = XPagesProject.class.getResourceAsStream(path)) {
      assertTrue(in != null, "missing " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static void assertStarterPayloadHasNoTrailingNul(String file, String dxl) {
    Matcher matcher =
        Pattern.compile(
                "(?is)<rawitemdata[^>]*+>\\s*+"
                    + "([A-Za-z0-9+/=]++(?:\\s++[A-Za-z0-9+/=]++)*+)\\s*+</rawitemdata>")
            .matcher(dxl);
    if (!matcher.find()) {
      return;
    }
    byte[] raw = Base64.getMimeDecoder().decode(matcher.group(1).replaceAll("\\s+", ""));
    assertTrue(raw.length > 42, file);
    assertFalse(raw[raw.length - 1] == 0, file + " payload ends with NUL");
    Matcher size = Pattern.compile("<number>(\\d+)</number>").matcher(dxl);
    if (size.find() && dxl.contains("$FileSize")) {
      int fileSize = Integer.parseInt(size.group(1));
      int payload = raw.length - 42;
      if (!"activator-class.dxl".equals(file)) {
        assertEquals(fileSize, payload, file + " FileSize");
      }
    }
  }

  private static String filePayload(String dxl) {
    Matcher matcher =
        Pattern.compile(
                "(?is)<rawitemdata[^>]*+>\\s*+"
                    + "([A-Za-z0-9+/=]++(?:\\s++[A-Za-z0-9+/=]++)*+)\\s*+</rawitemdata>")
            .matcher(dxl);
    assertTrue(matcher.find(), "missing file payload");
    byte[] raw = Base64.getMimeDecoder().decode(matcher.group(1).replaceAll("\\s+", ""));
    assertTrue(raw.length > 42);
    return new String(raw, 42, raw.length - 42, StandardCharsets.ISO_8859_1);
  }
}
