package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Database;
import com.hcl.domino.keep.dbrequests.DbRequestParameters;
import com.hcl.domino.keep.dbrequests.KeepJnxSession;
import com.hcl.domino.keep.exceptions.ErrorClassification;
import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.keep.security.acl.MinimumAcl;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonObject;

/**
 * POST /database/fromTemplate?nsfPath=&templateNsfPath=&dbTitle= — create NSF from an NTF/NSF
 * template via JNX {@code createDatabaseFromTemplate}, then mark KyberEnabled.
 */
@MinimumAcl(AclLevel.READER)
public class CreateDatabaseFromTemplate extends KyberRequest {

  @Override
  boolean keepConfigBootstrap() {
    return true;
  }

  @Override
  public void process(DbRequestParameters<JsonObject> request) throws Exception {
    JsonObject incoming = request.incoming;
    String target =
        firstNonBlank(incoming.getString("targetNsfPath"), incoming.getString("nsfPath"));
    String template = incoming.getString("templateNsfPath");
    requirePaths(target, template);
    target = target.trim();
    template = template.trim();
    if (ImportDesign.isKeepConfig(target)) {
      throw new KeepExceptionWrongDataRequest("Cannot create KeepConfig.nsf");
    }

    KeepJnxSession session = request.session();
    DominoClient.Encryption encryption =
        ImportDesign.encryptionOf(incoming.getString("encryption"));
    if (ImportDesign.databaseExists(session, target)) {
      throw KeepException.status(
          "Database already exists: " + target, ErrorClassification.CONFLICT);
    }

    DesignAccess.requireCreateDatabase(session);
    DominoClient client = session.getClient();
    requireTemplate(session, template);
    request.emit(
        finishFromTemplate(
            client, target, template, encryption, blankToNull(incoming.getString("dbTitle"))));
  }

  static void requirePaths(String target, String template) throws KeepExceptionWrongDataRequest {
    if (target == null || target.isBlank()) {
      throw new KeepExceptionWrongDataRequest("nsfPath (target) is required");
    }
    if (template == null || template.isBlank()) {
      throw new KeepExceptionWrongDataRequest("templateNsfPath is required");
    }
  }

  static JsonObject finishFromTemplate(
      DominoClient client,
      String target,
      String template,
      DominoClient.Encryption encryption,
      String title)
      throws Exception {
    String[] dest = ImportDesign.serverAndPath(target);
    String[] src = ImportDesign.serverAndPath(template);
    Database created = null;
    try {
      created = client.createDatabaseFromTemplate(src[0], src[1], dest[0], dest[1], encryption);
      if (created == null) {
        throw new KeepExceptionWrongDataRequest("createDatabaseFromTemplate returned null");
      }
      // Use the handle returned by create. Re-opening as the REST user fails when the template ACL
      // leaves that user at No Access.
      if (title != null) {
        created.setTitle(title);
      }
      DesignAcl.ensureApplicationAcl(
          created,
          client.getEffectiveUserName(),
          dest[0] == null || dest[0].isBlank() ? created.getServer() : dest[0]);
      DesignCatalog.mark(created);
      JsonObject out =
          ReplicaIds.put(
              new JsonObject()
                  .put("success", true)
                  .put("created", true)
                  .put("nsfPath", target)
                  .put("templateNsfPath", template),
              created);
      if (title != null) {
        out.put("dbTitle", title);
      }
      return out;
    } catch (Exception failed) {
      discardCreated(client, dest, created);
      if (failed instanceof KeepException keep) {
        throw keep;
      }
      if (ImportDesign.isMissingDatabase(failed)) {
        throw new KeepExceptionNotFound("Template not found: " + template);
      }
      throw failed;
    }
  }

  static void requireTemplate(KeepJnxSession session, String template)
      throws KeepExceptionNotFound {
    requireTemplate(session == null ? null : session.getClient(), template);
  }

  static void requireTemplate(DominoClient client, String template) throws KeepExceptionNotFound {
    try {
      if (client == null) {
        return;
      }
      String[] where = ImportDesign.serverAndPath(template);
      client.openDatabase(where[0], where[1]);
    } catch (Exception openFailed) {
      if (ImportDesign.isMissingDatabase(openFailed)) {
        throw new KeepExceptionNotFound("Template not found: " + template);
      }
      // The user may be unable to open the template even when the server can copy it.
    }
  }

  static void discardCreated(DominoClient client, String[] dest, Database created) {
    if (created != null) {
      try {
        created.close();
      } catch (Exception ignored) {
        // Delete still runs against the file path.
      }
    }
    if (client == null || dest == null) {
      return;
    }
    try {
      client.deleteDatabase(dest[0], dest[1]);
    } catch (Exception ignored) {
      // Best-effort cleanup after a failed fromTemplate.
    }
  }

  static String firstNonBlank(String a, String b) {
    if (a != null && !a.isBlank()) {
      return a;
    }
    if (b != null && !b.isBlank()) {
      return b;
    }
    return null;
  }

  static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
