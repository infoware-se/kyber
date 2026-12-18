package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.security.acl.MinimumAcl;
import io.vertx.core.json.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Locks in that every OpenAPI {@code operationId} maps to a KEEP database request class with
 * {@link MinimumAcl}. KEEP resolves {@code operationId} to the simple class name by uppercasing
 * the first character (e.g. {@code getForm} → {@code GetForm}) under
 * {@code se.infoware.domino.kyber.dbrequests.design}, the same name used for optional
 * {@code handlers.design} entrypoints.
 */
class OpenApiMinimumAclTest {

  private static final String DBREQUESTS_DESIGN =
      "se.infoware.domino.kyber.dbrequests.design";

  private static final List<String> HTTP_METHODS =
      List.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

  private static JsonObject loadSpec() throws Exception {
    try (InputStream in =
        OpenApiMinimumAclTest.class.getResourceAsStream("/openapi/openapi.kyber.json")) {
      assertNotNull(in, "openapi.kyber.json missing from test classpath");
      return new JsonObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  private static String operationIdToClassSimpleName(String operationId) {
    return Character.toUpperCase(operationId.charAt(0)) + operationId.substring(1);
  }

  private static List<String> collectOperationIds(JsonObject paths) {
    List<String> operationIds = new ArrayList<>();
    for (String path : paths.fieldNames()) {
      JsonObject pathItem = paths.getJsonObject(path);
      for (String method : HTTP_METHODS) {
        if (!pathItem.containsKey(method)) {
          continue;
        }
        JsonObject operation = pathItem.getJsonObject(method);
        String operationId = operation.getString("operationId");
        assertNotNull(operationId, path + " " + method + " missing operationId");
        operationIds.add(operationId);
      }
    }
    return operationIds;
  }

  @Test
  void everyOpenApiOperationHasDbRequestWithMinimumAcl() throws Exception {
    JsonObject paths = loadSpec().getJsonObject("paths");
    assertNotNull(paths);

    List<String> failures = new ArrayList<>();
    for (String operationId : collectOperationIds(paths)) {
      String simpleName = operationIdToClassSimpleName(operationId);
      String fqcn = DBREQUESTS_DESIGN + "." + simpleName;
      try {
        Class<?> requestClass = Class.forName(fqcn);
        if (requestClass.getAnnotation(MinimumAcl.class) == null) {
          failures.add(operationId + ": " + fqcn + " has no @MinimumAcl");
        }
      } catch (ClassNotFoundException e) {
        failures.add(operationId + ": missing dbrequest class " + fqcn);
      }
    }

    assertTrue(
        failures.isEmpty(),
        () ->
            failures.size()
                + " OpenAPI operation(s) lack a @MinimumAcl dbrequest:\n"
                + String.join("\n", failures));
  }
}