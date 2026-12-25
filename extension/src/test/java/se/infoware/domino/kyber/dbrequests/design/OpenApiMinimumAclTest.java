package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Locks in that every OpenAPI {@code operationId} maps to a KEEP database request class with {@link
 * MinimumAcl} at the intended Reader, Designer, or Manager level. KEEP resolves {@code operationId}
 * to the simple class name by uppercasing the first character (e.g. {@code getForm} → {@code
 * GetForm}) under {@code se.infoware.domino.kyber.dbrequests.design}, the same name used for
 * optional {@code handlers.design} entrypoints.
 *
 * <p>Most operations need Designer. Reader is the bootstrap KEEP check on create/import and the
 * catalog reads that do not open a design NSF. Manager is ACL replace and NSF delete.
 */
class OpenApiMinimumAclTest {

  private static final String DBREQUESTS_DESIGN = "se.infoware.domino.kyber.dbrequests.design";

  private static final List<String> HTTP_METHODS =
      List.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

  /**
   * KEEP {@code @MinimumAcl} on these operations is Reader. Create and import open {@code
   * KeepConfig.nsf}; the write itself is authorized on the target NSF.
   */
  private static final Set<String> READER_OPERATIONS =
      Set.of(
          "createDatabase",
          "createDatabaseFromTemplate",
          "importDesign",
          "listDatabases",
          "listTemplates",
          "previewDefault");

  /** ACL replace and NSF delete need Manager on the opened database. */
  private static final Set<String> MANAGER_OPERATIONS =
      Set.of(
          "deleteAclEntry",
          "deleteAclRole",
          "deleteDatabase",
          "updateAcl",
          "updateAclEntry",
          "updateAclRole");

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

  private static AclLevel expectedLevel(String operationId) {
    if (READER_OPERATIONS.contains(operationId)) {
      return AclLevel.READER;
    }
    if (MANAGER_OPERATIONS.contains(operationId)) {
      return AclLevel.MANAGER;
    }
    return AclLevel.DESIGNER;
  }

  @Test
  void everyOpenApiOperationHasDbRequestWithMinimumAcl() throws Exception {
    JsonObject paths = loadSpec().getJsonObject("paths");
    assertNotNull(paths);

    List<String> operationIds = collectOperationIds(paths);
    Set<String> seen = new TreeSet<>(operationIds);
    List<String> failures = new ArrayList<>();
    for (String operationId : READER_OPERATIONS) {
      if (!seen.contains(operationId)) {
        failures.add("Reader operationId missing from OpenAPI: " + operationId);
      }
    }
    for (String operationId : MANAGER_OPERATIONS) {
      if (!seen.contains(operationId)) {
        failures.add("Manager operationId missing from OpenAPI: " + operationId);
      }
    }
    for (String operationId : operationIds) {
      String simpleName = operationIdToClassSimpleName(operationId);
      String fqcn = DBREQUESTS_DESIGN + "." + simpleName;
      try {
        Class<?> requestClass = Class.forName(fqcn);
        MinimumAcl acl = requestClass.getAnnotation(MinimumAcl.class);
        if (acl == null) {
          failures.add(operationId + ": " + fqcn + " has no @MinimumAcl");
          continue;
        }
        AclLevel expected = expectedLevel(operationId);
        if (acl.value() != expected) {
          failures.add(
              operationId
                  + ": "
                  + fqcn
                  + " has @MinimumAcl("
                  + acl.value()
                  + "), expected "
                  + expected);
        }
      } catch (ClassNotFoundException e) {
        failures.add(operationId + ": missing dbrequest class " + fqcn);
      }
    }

    assertTrue(
        failures.isEmpty(),
        () ->
            failures.size()
                + " OpenAPI operation(s) lack the intended @MinimumAcl dbrequest:\n"
                + String.join("\n", failures));
  }
}
