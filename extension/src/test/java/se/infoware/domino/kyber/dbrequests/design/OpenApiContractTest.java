package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import se.infoware.domino.kyber.handlers.design.AbstractImportDxlHandler;

/**
 * Locks OpenAPI operations to Kyber request and DXL-body handler wiring beyond {@code @MinimumAcl}.
 *
 * <p>Most dbrequests extend {@link KyberRequest} so unmarked NSFs are refused. A few bootstrap
 * operations skip that gate on purpose. Create/update bodies that advertise {@code text/xml} must
 * use {@link AbstractImportDxlHandler} so raw DXL is not parsed as JSON.
 */
class OpenApiContractTest {

  private static final String DBREQUESTS_DESIGN = "se.infoware.domino.kyber.dbrequests.design";
  private static final String HANDLERS_DESIGN = "se.infoware.domino.kyber.handlers.design";

  private static final List<String> HTTP_METHODS =
      List.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

  /**
   * Intentionally not {@link KyberRequest}: template catalog / starter preview have no target NSF,
   * and category must be writable on an unmarked database.
   */
  private static final Set<String> KYBER_REQUEST_EXEMPT =
      Set.of("listTemplates", "previewDefault", "updateDatabaseCategory");

  private static JsonObject loadSpec() throws Exception {
    try (InputStream in =
        OpenApiContractTest.class.getResourceAsStream("/openapi/openapi.kyber.json")) {
      assertNotNull(in, "openapi.kyber.json missing from test classpath");
      return new JsonObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  private static String operationIdToClassSimpleName(String operationId) {
    return Character.toUpperCase(operationId.charAt(0)) + operationId.substring(1);
  }

  @Test
  void everyOpenApiOperationUsesKyberRequestOrAllowlist() throws Exception {
    JsonObject paths = loadSpec().getJsonObject("paths");
    assertNotNull(paths);
    List<String> failures = new ArrayList<>();
    Set<String> seenExempt = new TreeSet<>();
    for (String path : paths.fieldNames()) {
      JsonObject pathItem = paths.getJsonObject(path);
      for (String method : HTTP_METHODS) {
        if (!pathItem.containsKey(method)) {
          continue;
        }
        String operationId = pathItem.getJsonObject(method).getString("operationId");
        assertNotNull(operationId, path + " " + method + " missing operationId");
        String simpleName = operationIdToClassSimpleName(operationId);
        Class<?> requestClass = Class.forName(DBREQUESTS_DESIGN + "." + simpleName);
        boolean kyber = KyberRequest.class.isAssignableFrom(requestClass);
        if (KYBER_REQUEST_EXEMPT.contains(operationId)) {
          seenExempt.add(operationId);
          if (kyber) {
            failures.add(operationId + " is allowlisted but now extends KyberRequest");
          }
        } else if (!kyber) {
          failures.add(
              operationId + ": " + requestClass.getName() + " does not extend KyberRequest");
        }
      }
    }
    for (String id : KYBER_REQUEST_EXEMPT) {
      if (!seenExempt.contains(id)) {
        failures.add("allowlisted operationId missing from OpenAPI: " + id);
      }
    }
    assertTrue(
        failures.isEmpty(),
        () ->
            failures.size()
                + " OpenAPI operation(s) break KyberRequest wiring:\n"
                + String.join("\n", failures));
  }

  @Test
  void textXmlWriteOpsUseAbstractImportDxlHandler() throws Exception {
    JsonObject paths = loadSpec().getJsonObject("paths");
    assertNotNull(paths);
    List<String> failures = new ArrayList<>();
    int xmlOps = 0;
    for (String path : paths.fieldNames()) {
      JsonObject pathItem = paths.getJsonObject(path);
      for (String method : List.of("put", "post", "patch")) {
        if (!pathItem.containsKey(method)) {
          continue;
        }
        JsonObject operation = pathItem.getJsonObject(method);
        String operationId = operation.getString("operationId");
        JsonObject body = operation.getJsonObject("requestBody");
        if (body == null) {
          continue;
        }
        JsonObject content = body.getJsonObject("content");
        if (content == null) {
          continue;
        }
        boolean xml = content.containsKey("text/xml");
        String simpleName = operationIdToClassSimpleName(operationId);
        Class<?> handler;
        try {
          handler = Class.forName(HANDLERS_DESIGN + "." + simpleName);
        } catch (ClassNotFoundException e) {
          if (xml) {
            failures.add(
                operationId + ": missing DXL handler " + HANDLERS_DESIGN + "." + simpleName);
          }
          continue;
        }
        boolean dxlHandler = AbstractImportDxlHandler.class.isAssignableFrom(handler);
        if (xml) {
          xmlOps++;
          if (!dxlHandler) {
            failures.add(
                operationId + ": " + handler.getName() + " must extend AbstractImportDxlHandler");
          }
        } else if (dxlHandler) {
          failures.add(
              operationId
                  + ": JSON-only body must not use AbstractImportDxlHandler ("
                  + handler.getName()
                  + ")");
        }
      }
    }
    assertTrue(xmlOps >= 70, "expected the DXL write surface, found " + xmlOps);
    assertTrue(
        failures.isEmpty(),
        () ->
            failures.size()
                + " OpenAPI body operation(s) have the wrong handler:\n"
                + String.join("\n", failures));
  }

  @Test
  void bulkImportAndValidateKeepDedicatedJsonHandlers() throws Exception {
    Class<?> importHandler = Class.forName(HANDLERS_DESIGN + ".ImportDesign");
    Class<?> validateHandler = Class.forName(HANDLERS_DESIGN + ".ValidateDesign");
    assertTrue(
        !AbstractImportDxlHandler.class.isAssignableFrom(importHandler),
        "PUT /import is a JSON elements document, not a single DXL body");
    assertTrue(
        !AbstractImportDxlHandler.class.isAssignableFrom(validateHandler),
        "POST /validate is a JSON elements document, not a single DXL body");
  }
}
