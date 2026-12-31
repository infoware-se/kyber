package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class WebServicesCompileTest {

  @Test
  void lotusScriptConsumersAreCompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item><item"
            + " name='$ScriptLib'><text>++LotusScript Development Environment:2:5:(Options):0:66\n"
            + "Option Public\n"
            + "Sub Initialize\n"
            + "End Sub</text></item></note>";
    assertTrue(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
    assertTrue(WebServices.isLotusScriptSource("Option Public\nSub Initialize\nEnd Sub"));
  }

  @Test
  void javaConsumersStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item><item"
            + " name='$ScriptLib'><text>import lotus.domino.*;\n"
            + "public class IASConsumer {}</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
  }

  @Test
  void javaConsumersWithSourceJarStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$FlagsExt'><text>W</text></item>"
            + "<item name='%%source%%.jar'><object><file name='%%source%%.jar'/></object></item>"
            + "<item name='$AssistAction'><text>Option Public</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.CONSUMER));
  }

  @Test
  void lotusScriptProvidersAreCompiledFromRawAssistAction() {
    String raw =
        Base64.getEncoder()
            .encodeToString(
                "++LotusScript Development Environment\nOption Public\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
    String dxl =
        "<note class='filter'><item name='$Flags'><text>{</text></item>"
            + "<item name='$AssistAction'><rawitemdata>"
            + raw
            + "</rawitemdata></item></note>";
    assertTrue(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.PROVIDER));
  }

  @Test
  void javaProvidersStayUncompiled() {
    String dxl =
        "<note class='filter'><item name='$AssistAction'><text>public class IASProvider"
            + " {}</text></item></note>";
    assertFalse(WebServices.isLotusScriptDxl(dxl, WebServices.Kind.PROVIDER));
  }

  @Test
  void emptyCreateRewritesProviderAndConsumerIdentity() throws Exception {
    String provider =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/webservice.dxl"));
    String namedProvider =
        WebServices.withName(
            DesignDxl.withName(provider, "ProbeWebService", "note"),
            "ProbeWebService",
            WebServices.Kind.PROVIDER);
    assertTrue(namedProvider.contains("<text>ProbeWebService</text>"));
    assertFalse(namedProvider.contains("DefaultProvider"));
    assertFalse(namedProvider.contains("$AgentHScript_O"));
    assertAssistHeader(namedProvider);
    String shortProvider =
        WebServices.withName(
            DesignDxl.withName(provider, "ProbeService", "note"),
            "ProbeService",
            WebServices.Kind.PROVIDER);
    assertTrue(shortProvider.contains("<text>ProbeService</text>"));
    assertFalse(shortProvider.contains("DefaultProvider"));
    assertAssistHeader(shortProvider);
    String longProvider =
        WebServices.withName(
            DesignDxl.withName(provider, "LongerWebServiceName", "note"),
            "LongerWebServiceName",
            WebServices.Kind.PROVIDER);
    assertTrue(longProvider.contains("<text>LongerWebServiceName</text>"));
    assertFalse(longProvider.contains("DefaultProvider"));
    assertAssistHeader(longProvider);
    String providerJar = decodedConsumerJar(shortProvider);
    assertTrue(providerJar.contains("ProbeService"));
    assertFalse(providerJar.contains("DefaultProvider"));
    String consumer =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/defaults/webserviceconsumer.dxl"));
    String namedConsumer =
        WebServices.withName(
            DesignDxl.withName(consumer, "ProbeConsumer", "note"),
            "ProbeConsumer",
            WebServices.Kind.CONSUMER);
    assertTrue(namedConsumer.contains("Class ProbeConsumer"));
    assertFalse(namedConsumer.contains("DefaultProvider"));
    assertFalse(namedConsumer.contains("http://localhost"));
    assertFalse(namedConsumer.contains("$ScriptLib_O"));
    assertTrue(namedConsumer.contains("?OpenWebService"));
    if (WebServices.httpHost(null) != null) {
      assertTrue(namedConsumer.contains("https://"));
    }
    assertFalse(namedConsumer.contains("\", \"\", \""));
    String jarText = decodedConsumerJar(namedConsumer);
    assertTrue(jarText.contains("ProbeConsumer"));
    assertFalse(jarText.contains("DefaultProvider.wsdl"));
    assertFalse(jarText.contains("http://localhost"));
    assertEquals(
        "dantooine.oninfoware.local",
        WebServices.preferredHttpHost("emb-mc16250", "dantooine.oninfoware.local"));
    assertEquals("Dantooine", WebServices.preferredHttpHost("localhost", "Dantooine"));
    assertEquals(null, WebServices.preferredHttpHost("localhost", " "));
    assertEquals(
        "/ProbeConsumer?OpenWebService",
        WebServices.consumerEndpoint(null, "ProbeConsumer", "ProbeConsumer"));
    assertEquals(
        "/ProbeConsumer?OpenWebService",
        WebServices.consumerEndpoint(fakeDatabase("", false), "ProbeConsumer", "ProbeConsumer"));
    assertEquals(
        "/kyber/lab.nsf/ProbeConsumer?OpenWebService",
        WebServices.consumerEndpoint(
            fakeDatabase("kyber\\lab.nsf", false), "ProbeConsumer", "ProbeConsumer"));
    assertEquals(
        "/ProbeConsumer?OpenWebService",
        WebServices.consumerEndpoint(
            fakeDatabase("ignored", true), "ProbeConsumer", "ProbeConsumer"));
    String second =
        WebServices.withName(
            DesignDxl.withName(namedProvider, "KyberHello", "note"),
            "KyberHello",
            WebServices.Kind.PROVIDER);
    assertTrue(second.contains("<text>KyberHello</text>"));
    assertFalse(second.contains("ProbeWebService"));
    assertFalse(second.contains("DefaultProvider"));
    assertAssistHeader(second);
    String secondJar = decodedConsumerJar(second);
    assertTrue(secondJar.contains("KyberHello"));
    assertFalse(secondJar.contains("ProbeWebService"));
  }

  private static void assertAssistHeader(String dxl) {
    java.util.regex.Matcher action =
        java.util.regex.Pattern.compile(
                "(?s)<item name='\\$AssistAction'[^>]*>\\s*<rawitemdata[^>]*>(.*?)</rawitemdata>")
            .matcher(dxl);
    assertTrue(action.find());
    byte[] raw = Base64.getDecoder().decode(action.group(1).replaceAll("\\s+", ""));
    assertEquals(0x81, raw[0] & 0xff);
    assertEquals(0x02, raw[1] & 0xff);
    assertEquals(raw.length - 2, littleEndian(raw, 4));
    assertEquals(raw.length - 14, littleEndian(raw, 10));
    assertEquals(0, raw[raw.length - 1]);
  }

  private static int littleEndian(byte[] raw, int offset) {
    return (raw[offset] & 0xff)
        | ((raw[offset + 1] & 0xff) << 8)
        | ((raw[offset + 2] & 0xff) << 16)
        | ((raw[offset + 3] & 0xff) << 24);
  }

  @Test
  void withNameCoversTheRemainingBranches() {
    assertEquals(null, WebServices.withName(null, "Probe", WebServices.Kind.PROVIDER));
    assertEquals("plain", WebServices.withName("plain", " ", WebServices.Kind.PROVIDER));
    assertEquals("plain", WebServices.withName("plain", "Probe", null));
    String noPort = "<note><item name='$AssistAction'><text>DefaultProvider</text></item></note>";
    assertTrue(
        WebServices.withName(noPort, "ProbeWebService", WebServices.Kind.PROVIDER)
            .contains("ProbeWebService"));
    String badAssist =
        "<note><item name='$WSPortType'><text>DefaultProvider</text></item>"
            + "<item name='$AssistAction'><rawitemdata>@@@</rawitemdata></item></note>";
    assertTrue(
        WebServices.withName(badAssist, "ProbeWebService", WebServices.Kind.PROVIDER)
            .contains("@@@"));
    String noJar = "<note class='filter'>DefaultProvider http://localhost</note>";
    String consumer = WebServices.withName(noJar, "ProbeConsumer", WebServices.Kind.CONSUMER);
    assertTrue(consumer.contains("ProbeConsumer"));
    assertFalse(consumer.contains("http://localhost"));
    String badJar = "<note name='%%webserviceresource%%.jar'><filedata>@@@</filedata></note>";
    assertEquals(badJar, WebServices.withName(badJar, "ProbeConsumer", WebServices.Kind.CONSUMER));
    String noFile =
        WebServices.withName(
            "<note name='%%webserviceresource%%.jar'>DefaultProvider</note>",
            "ProbeConsumer", WebServices.Kind.CONSUMER);
    assertTrue(noFile.contains("ProbeConsumer"));
    String noClose =
        WebServices.withName(
            "<note name='%%webserviceresource%%.jar'><filedata>QQ==</note>",
            "ProbeConsumer", WebServices.Kind.CONSUMER);
    assertTrue(noClose.contains("QQ=="));
    String noGt =
        WebServices.withName(
            "<note name='%%webserviceresource%%.jar'><filedata",
            "ProbeConsumer", WebServices.Kind.CONSUMER);
    assertTrue(noGt.contains("<filedata"));
  }

  private static String decodedConsumerJar(String dxl) throws Exception {
    int name = dxl.indexOf("%%webserviceresource%%.jar");
    int start = dxl.indexOf('>', dxl.indexOf("<filedata", name)) + 1;
    int end = dxl.indexOf("</filedata>", start);
    byte[] zip =
        java.util.Base64.getDecoder().decode(dxl.substring(start, end).replaceAll("\\s+", ""));
    StringBuilder out = new StringBuilder();
    try (java.util.zip.ZipInputStream in =
        new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
      java.util.zip.ZipEntry entry;
      while ((entry = in.getNextEntry()) != null) {
        out.append(entry.getName()).append('\n');
        String lower = entry.getName().toLowerCase();
        if (lower.endsWith(".wsdl")
            || lower.endsWith(".wsdd")
            || lower.endsWith(".properties")
            || lower.endsWith(".xml")
            || lower.endsWith(".digest")
            || lower.contains("wsdl")
            || lower.contains("apis")) {
          out.append(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1)).append('\n');
        } else {
          in.readAllBytes();
        }
      }
    }
    return out.toString();
  }

  private static com.hcl.domino.data.Database fakeDatabase(String path, boolean throwPath) {
    return (com.hcl.domino.data.Database)
        java.lang.reflect.Proxy.newProxyInstance(
            com.hcl.domino.data.Database.class.getClassLoader(),
            new Class<?>[] {com.hcl.domino.data.Database.class},
            (proxy, method, args) -> {
              if ("getRelativeFilePath".equals(method.getName())) {
                if (throwPath) {
                  throw new RuntimeException("path unavailable");
                }
                return path;
              }
              if ("getAllNoteIds".equals(method.getName())) {
                return java.lang.reflect.Proxy.newProxyInstance(
                    com.hcl.domino.data.IDTable.class.getClassLoader(),
                    new Class<?>[] {com.hcl.domino.data.IDTable.class},
                    (idProxy, idMethod, idArgs) -> {
                      if ("isEmpty".equals(idMethod.getName())) {
                        return true;
                      }
                      if ("iterator".equals(idMethod.getName())) {
                        return java.util.List.of().iterator();
                      }
                      Class<?> rt = idMethod.getReturnType();
                      if (rt == boolean.class) {
                        return false;
                      }
                      if (rt == int.class) {
                        return 0;
                      }
                      return null;
                    });
              }
              Class<?> rt = method.getReturnType();
              if (rt == boolean.class) {
                return false;
              }
              if (rt == int.class) {
                return 0;
              }
              return null;
            });
  }
}
