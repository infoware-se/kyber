package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.security.Acl;
import com.hcl.domino.security.AclEntry;
import com.hcl.domino.security.AclFlag;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * ACL entries applied when this API creates a database, plus structured entry/role CRUD for {@code
 * GET|PUT|DELETE /acl/entries} and {@code /acl/roles}.
 *
 * <p>{@code kyber.nsf} gets the entries in {@link #createdAclEntries()}. Any other new database
 * matches the shape of the curated {@code kyber_blank.nsf} reference: {@code -Default-} and
 * Anonymous at No Access, LocalDomainAdmins / LocalDomainServers / creator as Manager, no ACL
 * roles and no administration server. An ACL imported later is left as imported.
 */
final class DesignAcl {

  private static final String LOCAL_DOMAIN_ADMINS = "LocalDomainAdmins";
  private static final String LOCAL_DOMAIN_SERVERS = "LocalDomainServers";
  static final String PROTECTED_DEFAULT = "-Default-";
  static final String PROTECTED_SERVERS = "LocalDomainServers";

  private DesignAcl() {}

  /**
   * Entries for a new database other than {@code kyber.nsf}. {@code creator} becomes Manager
   * (Person) when set. {@code server} is ignored for the entry list (LocalDomainServers covers
   * servers). No ACL roles — Designer {@code [Configuration]} is not created.
   */
  static List<StarterEntry> applicationAclEntries(String creator, String server) {
    String person = blankToNull(creator);
    List<StarterEntry> entries = new ArrayList<>();
    entries.add(entry("-Default-", AclLevel.NOACCESS, EnumSet.noneOf(AclFlag.class)));
    entries.add(entry("Anonymous", AclLevel.NOACCESS, EnumSet.noneOf(AclFlag.class)));
    entries.add(
        entry(
            "OtherDomainServers",
            AclLevel.NOACCESS,
            EnumSet.of(AclFlag.SERVER, AclFlag.GROUP)));
    if (person != null) {
      entries.add(entry(person, AclLevel.MANAGER, EnumSet.of(AclFlag.PERSON)));
    }
    entries.add(
        entry(
            LOCAL_DOMAIN_ADMINS,
            AclLevel.MANAGER,
            EnumSet.of(AclFlag.PERSON, AclFlag.GROUP)));
    entries.add(
        entry(
            LOCAL_DOMAIN_SERVERS,
            AclLevel.MANAGER,
            EnumSet.of(AclFlag.SERVER, AclFlag.GROUP)));
    return List.copyOf(entries);
  }

  /** Entries written when this API creates {@code kyber.nsf}. */
  static List<StarterEntry> createdAclEntries() {
    return List.of(
        entry("-Default-", AclLevel.NOACCESS, EnumSet.noneOf(AclFlag.class)),
        entry("Anonymous", AclLevel.NOACCESS, EnumSet.noneOf(AclFlag.class)),
        entry(
            "OtherDomainServers",
            AclLevel.NOACCESS,
            EnumSet.of(AclFlag.SERVER, AclFlag.GROUP)),
        entry("LocalKeepAdmins", AclLevel.MANAGER, EnumSet.of(AclFlag.GROUP)),
        entry(
            LOCAL_DOMAIN_ADMINS,
            AclLevel.MANAGER,
            EnumSet.of(AclFlag.PERSON, AclFlag.GROUP)),
        entry(LOCAL_DOMAIN_SERVERS, AclLevel.MANAGER, EnumSet.of(AclFlag.SERVER)));
  }

  static void ensureApplicationAcl(Database db, String creator, String server) {
    if (db == null) {
      return;
    }
    Acl acl = db.getACL();
    for (StarterEntry entry : applicationAclEntries(creator, server)) {
      upsert(acl, entry);
    }
    acl.save();
  }

  static void ensureCreatedAcl(Database db) {
    if (db == null) {
      return;
    }
    Acl acl = db.getACL();
    for (StarterEntry entry : createdAclEntries()) {
      upsert(acl, entry);
    }
    acl.save();
  }

  /**
   * Structured ACL for {@code GET /acl}. The DXL remains the write format; this is read-only JSON
   * beside it. Each entry has {@code name}, {@code level}, {@code flags}, and {@code roles}.
   */
  static JsonObject readJson(Database db) {
    JsonObject out = new JsonObject();
    if (db == null) {
      out.put("entries", new JsonArray());
      out.put("roles", new JsonArray());
      return out;
    }
    Acl acl = db.getACL();
    String admin = acl.getAdminServer();
    if (admin != null && !admin.isBlank()) {
      out.put("adminServer", admin.trim());
    }
    JsonArray roles = new JsonArray();
    for (String role : acl.getRoles()) {
      if (role != null && !role.isBlank()) {
        roles.add(stripRoleBrackets(role));
      }
    }
    out.put("roles", roles);
    JsonArray entries = new JsonArray();
    for (AclEntry entry : acl.getEntries()) {
      if (entry == null || entry.getName() == null || entry.getName().isBlank()) {
        continue;
      }
      JsonObject row = new JsonObject().put("name", entry.getName());
      if (entry.getAclLevel() != null) {
        row.put("level", entry.getAclLevel().name().toLowerCase(Locale.ROOT));
      }
      JsonArray flags = new JsonArray();
      if (entry.getAclFlags() != null) {
        for (AclFlag flag :
            entry.getAclFlags().stream()
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                .collect(Collectors.toList())) {
          flags.add(flag.name().toLowerCase(Locale.ROOT));
        }
      }
      row.put("flags", flags);
      JsonArray entryRoles = new JsonArray();
      if (entry.getRoles() != null) {
        for (String role : entry.getRoles()) {
          if (role != null && !role.isBlank()) {
            entryRoles.add(stripRoleBrackets(role));
          }
        }
      }
      row.put("roles", entryRoles);
      entries.add(row);
    }
    out.put("entries", entries);
    return out;
  }

  private static StarterEntry entry(String name, AclLevel level, Collection<AclFlag> flags) {
    return entry(name, level, flags, List.of());
  }

  private static StarterEntry entry(
      String name, AclLevel level, Collection<AclFlag> flags, List<String> roles) {
    return new StarterEntry(name, level, flags, roles);
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  record StarterEntry(
      String name, AclLevel level, Collection<AclFlag> flags, List<String> roles) {}

  /** {@code GET /acl/entries} — same entry rows as {@link #readJson}. */
  static JsonObject listEntries(Database db) {
    JsonArray entries = readJson(db).getJsonArray("entries");
    if (entries == null) {
      entries = new JsonArray();
    }
    return new JsonObject().put("count", entries.size()).put("entries", entries);
  }

  /** {@code GET /acl/entries/{name}}. */
  static JsonObject getEntry(Database db, String name) throws Exception {
    String n = requireEntryName(name);
    AclEntry entry =
        db.getACL()
            .getEntry(n)
            .orElseThrow(() -> new KeepExceptionNotFound("ACL entry not found: " + n));
    return entryToJson(entry);
  }

  /**
   * {@code PUT /acl/entries/{name}} — create or replace one entry. Body: {@code level} (required),
   * optional {@code flags}, {@code roles}. Assigned roles must already exist on the ACL.
   */
  static JsonObject putEntry(Database db, String name, JsonObject body) throws Exception {
    String n = requireEntryName(name);
    JsonObject in = body == null ? new JsonObject() : body;
    AclLevel level = parseLevel(in.getString("level"));
    Collection<AclFlag> flags = parseFlags(in.getJsonArray("flags"));
    List<String> roles = parseRoleList(in.getJsonArray("roles"));
    Acl acl = db.getACL();
    requireRolesExist(acl, roles);
    List<String> storedRoles = new ArrayList<>(roles.size());
    for (String role : roles) {
      storedRoles.add(rawRole(acl, role));
    }
    Optional<AclEntry> existing = acl.getEntry(n);
    boolean created = existing.isEmpty();
    if (created) {
      acl.addEntry(n, level, storedRoles, flags);
    } else {
      // Keep the path name; do not rename protected entries away via body.name.
      acl.updateEntry(n, n, level, storedRoles, flags);
    }
    acl.save();
    JsonObject out = getEntry(db, n).put("success", true).put("created", created);
    return out;
  }

  /** {@code DELETE /acl/entries/{name}} — refuses {@code -Default-} / {@code LocalDomainServers}. */
  static JsonObject deleteEntry(Database db, String name) throws Exception {
    String n = requireEntryName(name);
    refuseProtectedDelete(n);
    Acl acl = db.getACL();
    if (acl.getEntry(n).isEmpty()) {
      throw new KeepExceptionNotFound("ACL entry not found: " + n);
    }
    acl.removeEntry(n);
    acl.save();
    return new JsonObject().put("success", true).put("name", n);
  }

  /** {@code GET /acl/roles}. */
  static JsonObject listRoles(Database db) {
    JsonArray roles = readJson(db).getJsonArray("roles");
    if (roles == null) {
      roles = new JsonArray();
    }
    return new JsonObject().put("count", roles.size()).put("roles", roles);
  }

  /** {@code GET /acl/roles/{name}}. */
  static JsonObject getRole(Database db, String name) throws Exception {
    String n = requireRoleName(name);
    if (!roleExists(db.getACL(), n)) {
      throw new KeepExceptionNotFound("ACL role not found: " + n);
    }
    return new JsonObject().put("name", canonicalRole(db.getACL(), n));
  }

  /** {@code PUT /acl/roles/{name}} — create role (idempotent). */
  static JsonObject putRole(Database db, String name) throws Exception {
    String n = requireRoleName(name);
    Acl acl = db.getACL();
    boolean created = !roleExists(acl, n);
    if (created) {
      acl.addRole(n);
      acl.save();
    }
    return new JsonObject()
        .put("success", true)
        .put("created", created)
        .put("name", canonicalRole(acl, n));
  }

  /**
   * {@code DELETE /acl/roles/{name}} — refuses when any entry still assigns the role.
   */
  static JsonObject deleteRole(Database db, String name) throws Exception {
    String n = requireRoleName(name);
    Acl acl = db.getACL();
    if (!roleExists(acl, n)) {
      throw new KeepExceptionNotFound("ACL role not found: " + n);
    }
    String display = canonicalRole(acl, n);
    List<String> holders = entriesHoldingRole(acl, display);
    if (!holders.isEmpty()) {
      throw new KeepExceptionWrongDataRequest(
          "ACL role is still assigned to entries: " + String.join(", ", holders));
    }
    // removeRole needs the name Domino/JNX stored (often [Role]).
    acl.removeRole(rawRole(acl, n));
    acl.save();
    return new JsonObject().put("success", true).put("name", display);
  }

  static boolean isProtectedEntry(String name) {
    if (name == null || name.isBlank()) {
      return false;
    }
    String n = name.trim();
    return PROTECTED_DEFAULT.equalsIgnoreCase(n) || PROTECTED_SERVERS.equalsIgnoreCase(n);
  }

  /** Package-visible for unit tests. */
  static AclLevel parseLevel(String raw) throws KeepExceptionWrongDataRequest {
    if (raw == null || raw.isBlank()) {
      throw new KeepExceptionWrongDataRequest("level is required");
    }
    String key =
        raw.trim().toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "").replace("_", "");
    // Accept noaccess / NOACCESS / No Access
    if ("NOACCESS".equals(key)) {
      return AclLevel.NOACCESS;
    }
    try {
      return AclLevel.valueOf(key);
    } catch (IllegalArgumentException e) {
      throw new KeepExceptionWrongDataRequest("Unknown ACL level: " + raw);
    }
  }

  /** Package-visible for unit tests. */
  static Collection<AclFlag> parseFlags(JsonArray raw) throws KeepExceptionWrongDataRequest {
    if (raw == null || raw.isEmpty()) {
      return EnumSet.noneOf(AclFlag.class);
    }
    EnumSet<AclFlag> flags = EnumSet.noneOf(AclFlag.class);
    for (int i = 0; i < raw.size(); i++) {
      Object v = raw.getValue(i);
      if (v == null) {
        continue;
      }
      String key =
          String.valueOf(v)
              .trim()
              .toUpperCase(Locale.ROOT)
              .replace("-", "_")
              .replace(" ", "_");
      if (key.isEmpty()) {
        continue;
      }
      AclFlag flag = resolveFlag(key);
      if (flag == null) {
        throw new KeepExceptionWrongDataRequest("Unknown ACL flag: " + v);
      }
      flags.add(flag);
    }
    return flags;
  }

  /** Exact enum name, or compact form ({@code no-delete} → {@code NODELETE}). */
  private static AclFlag resolveFlag(String key) {
    try {
      return AclFlag.valueOf(key);
    } catch (IllegalArgumentException ignored) {
      // fall through
    }
    String compact = key.replace("_", "");
    for (AclFlag flag : AclFlag.values()) {
      if (flag.name().replace("_", "").equals(compact)) {
        return flag;
      }
    }
    return null;
  }

  private static void upsert(Acl acl, StarterEntry entry) {
    List<String> roles = entry.roles() == null ? List.of() : entry.roles();
    Optional<AclEntry> existing = acl.getEntry(entry.name());
    if (existing.isPresent()) {
      acl.updateEntry(entry.name(), entry.name(), entry.level(), roles, entry.flags());
    } else {
      acl.addEntry(entry.name(), entry.level(), roles, entry.flags());
    }
  }

  private static JsonObject entryToJson(AclEntry entry) {
    JsonObject row = new JsonObject().put("name", entry.getName());
    if (entry.getAclLevel() != null) {
      row.put("level", entry.getAclLevel().name().toLowerCase(Locale.ROOT));
    }
    JsonArray flags = new JsonArray();
    if (entry.getAclFlags() != null) {
      for (AclFlag flag :
          entry.getAclFlags().stream()
              .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
              .collect(Collectors.toList())) {
        flags.add(flag.name().toLowerCase(Locale.ROOT));
      }
    }
    row.put("flags", flags);
    JsonArray entryRoles = new JsonArray();
    if (entry.getRoles() != null) {
      for (String role : entry.getRoles()) {
        if (role != null && !role.isBlank()) {
          entryRoles.add(stripRoleBrackets(role));
        }
      }
    }
    row.put("roles", entryRoles);
    return row;
  }

  private static String requireEntryName(String name) throws KeepExceptionWrongDataRequest {
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest("name is required");
    }
    return name.trim();
  }

  private static String requireRoleName(String name) throws KeepExceptionWrongDataRequest {
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest("role name is required");
    }
    String n = stripRoleBrackets(name.trim());
    if (n.isEmpty()) {
      throw new KeepExceptionWrongDataRequest("role name is required");
    }
    return n;
  }

  /** Domino / JNX may return {@code [Role]} while the API path uses {@code Role}. */
  private static String stripRoleBrackets(String name) {
    if (name == null) {
      return "";
    }
    String n = name.trim();
    if (n.length() >= 2 && n.charAt(0) == '[' && n.charAt(n.length() - 1) == ']') {
      return n.substring(1, n.length() - 1).trim();
    }
    return n;
  }

  private static void refuseProtectedDelete(String name) throws KeepExceptionWrongDataRequest {
    if (PROTECTED_DEFAULT.equalsIgnoreCase(name)) {
      throw new KeepExceptionWrongDataRequest("ACL entry -Default- cannot be removed");
    }
    if (PROTECTED_SERVERS.equalsIgnoreCase(name)) {
      throw new KeepExceptionWrongDataRequest("ACL entry LocalDomainServers cannot be removed");
    }
  }

  private static List<String> parseRoleList(JsonArray raw) throws KeepExceptionWrongDataRequest {
    if (raw == null || raw.isEmpty()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (int i = 0; i < raw.size(); i++) {
      Object v = raw.getValue(i);
      if (v == null) {
        continue;
      }
      String role = requireRoleName(String.valueOf(v));
      out.add(role);
    }
    return out;
  }

  private static void requireRolesExist(Acl acl, List<String> roles)
      throws KeepExceptionWrongDataRequest {
    if (roles == null || roles.isEmpty()) {
      return;
    }
    for (String role : roles) {
      if (!roleExists(acl, role)) {
        throw new KeepExceptionWrongDataRequest("ACL role does not exist: " + role);
      }
    }
  }

  private static boolean roleExists(Acl acl, String name) {
    if (acl == null || name == null) {
      return false;
    }
    String want = stripRoleBrackets(name);
    for (String role : acl.getRoles()) {
      if (role != null && stripRoleBrackets(role).equalsIgnoreCase(want)) {
        return true;
      }
    }
    return false;
  }

  /** Role name without brackets for JSON responses. */
  private static String canonicalRole(Acl acl, String name) {
    return stripRoleBrackets(rawRole(acl, name));
  }

  /** Role name as stored by Domino/JNX (may include brackets). */
  private static String rawRole(Acl acl, String name) {
    String want = stripRoleBrackets(name);
    if (acl != null) {
      for (String role : acl.getRoles()) {
        if (role != null && stripRoleBrackets(role).equalsIgnoreCase(want)) {
          return role;
        }
      }
    }
    return want;
  }

  private static List<String> entriesHoldingRole(Acl acl, String role) {
    List<String> holders = new ArrayList<>();
    String want = stripRoleBrackets(role);
    for (AclEntry entry : acl.getEntries()) {
      if (entry == null || entry.getRoles() == null) {
        continue;
      }
      for (String assigned : entry.getRoles()) {
        if (assigned != null && stripRoleBrackets(assigned).equalsIgnoreCase(want)) {
          holders.add(entry.getName());
          break;
        }
      }
    }
    return holders;
  }
}
