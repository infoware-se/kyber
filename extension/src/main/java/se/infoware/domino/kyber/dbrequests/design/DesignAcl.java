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
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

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
   * Replace the live ACL from DXL {@code <acl>} using JNX. Domino's DXL importer accepts the
   * payload and leaves the ACL unchanged, so {@code PUT /acl} and bulk import apply entries here.
   * JNX {@link Acl} has no max-internet setter, so {@code maxinternetaccess} is written afterwards
   * with {@code NSFSetMaxPasswordAccess}.
   */
  static void replaceFromDxl(Database db, String dxl) throws Exception {
    if (db == null) {
      throw new KeepExceptionWrongDataRequest("database is required");
    }
    DesignDxl.requireProtectedAclEntries(dxl);
    Element root = DesignDxl.parseAclRoot(dxl);
    List<StarterEntry> wanted = parseDxlEntries(root);
    Acl acl = db.getACL();
    List<String> remove = new ArrayList<>();
    for (AclEntry existing : acl.getEntries()) {
      if (existing == null || existing.getName() == null || existing.getName().isBlank()) {
        continue;
      }
      String name = existing.getName().trim();
      // Drop extras, and drop rewriteable entries so they can be re-added in DXL order.
      if (!isProtectedEntry(name)) {
        remove.add(name);
      }
    }
    for (String name : remove) {
      acl.removeEntry(name);
    }
    for (String role : parseDxlRoles(root)) {
      if (!roleExists(acl, role)) {
        acl.addRole(role);
      }
    }
    for (StarterEntry entry : wanted) {
      upsert(acl, entry);
    }
    String admin = root.getAttribute("adminserver");
    if (admin != null && !admin.isBlank()) {
      acl.setAdminServer(admin.trim());
    }
    if (root.hasAttribute("uniformaccess")) {
      acl.setUniformAccess(truthy(root.getAttribute("uniformaccess")));
    }
    acl.save();
    AclLevel maxInternet = parseMaxInternetAccess(root);
    if (maxInternet != null) {
      setMaxInternetAccess(db, maxInternet);
    }
    if (root.hasAttribute("adminservermaymodify")) {
      setAdminServerMayModify(db, root.getAttribute("adminservermaymodify"));
    }
  }

  /** DXL {@code maxinternetaccess} on the {@code <acl>} root, or null when the attribute is absent. */
  static AclLevel parseMaxInternetAccess(Element root) throws KeepExceptionWrongDataRequest {
    if (root == null || !root.hasAttribute("maxinternetaccess")) {
      return null;
    }
    String raw = root.getAttribute("maxinternetaccess");
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return parseLevel(raw);
  }

  /**
   * JNX cannot set ACL max internet access. Domino C API {@code NSFSetMaxPasswordAccess} writes the
   * same value Notes exposes as {@code InternetLevel}.
   */
  static void setMaxInternetAccess(Database db, AclLevel level) throws Exception {
    if (db == null || level == null) {
      return;
    }
    int dbHandle = databaseHandle(db);
    short status = invokeSetMaxPasswordAccess(dbHandle, level.getValue().shortValue());
    if (status != 0) {
      throw new KeepExceptionWrongDataRequest(
          "ACL maxinternetaccess was not updated (status " + (status & 0xffff) + ")");
    }
  }

  private static int databaseHandle(Database db) throws Exception {
    Object jnaDb = db;
    try {
      Class<?> jnaClass = Class.forName("com.hcl.domino.jna.data.JNADatabase");
      Object adapted = db.getAdapter(jnaClass);
      if (adapted != null) {
        jnaDb = adapted;
      }
    } catch (ClassNotFoundException ignored) {
      // Hosted unit tests have the JNX API only.
    }
    Method getAllocations = findMethod(jnaDb.getClass(), "getAllocations");
    if (getAllocations == null) {
      throw new KeepExceptionWrongDataRequest("ACL database handle is not available");
    }
    getAllocations.setAccessible(true);
    Object allocations = getAllocations.invoke(jnaDb);
    if (allocations == null) {
      throw new KeepExceptionWrongDataRequest("ACL database handle is not available");
    }
    Object handle = allocations.getClass().getMethod("getDBHandle").invoke(allocations);
    if (handle == null) {
      throw new KeepExceptionWrongDataRequest("ACL database handle is not available");
    }
    Object value = handle.getClass().getMethod("getValue").invoke(handle);
    if (!(value instanceof Number number) || number.longValue() == 0L) {
      throw new KeepExceptionWrongDataRequest("ACL database handle is not available");
    }
    return number.intValue();
  }

  /**
   * DXL {@code adminservermaymodify='authorreaderfields'} is ACL flag {@code
   * ADMIN_READERAUTHOR}. JNX {@link Acl} has no getter/setter for ACL-wide flags.
   */
  static void setAdminServerMayModify(Database db, String raw) throws Exception {
    if (db == null) {
      return;
    }
    boolean allow =
        raw != null && raw.trim().toLowerCase(Locale.ROOT).contains("authorreaderfields");
    int dbHandle = databaseHandle(db);
    int aclHandle = aclHandle(db);
    int flags = invokeAclGetFlags(aclHandle);
    int bit = AclFlag.ADMIN_READERAUTHOR.getValue().intValue();
    int next = allow ? (flags | bit) : (flags & ~bit);
    if (next != flags) {
      short status = invokeAclSetFlags(aclHandle, next);
      if (status != 0) {
        throw new KeepExceptionWrongDataRequest(
            "ACL adminservermaymodify was not updated (status " + (status & 0xffff) + ")");
      }
      status = invokeDbStoreAcl(dbHandle, aclHandle);
      if (status != 0) {
        throw new KeepExceptionWrongDataRequest(
            "ACL adminservermaymodify was not stored (status " + (status & 0xffff) + ")");
      }
    }
  }

  private static int aclHandle(Database db) throws Exception {
    Object acl = db.getACL();
    try {
      Class<?> jnaClass = Class.forName("com.hcl.domino.jna.data.JNAAcl");
      if (acl instanceof com.hcl.domino.data.IAdaptable adaptable) {
        Object adapted = adaptable.getAdapter(jnaClass);
        if (adapted != null) {
          acl = adapted;
        }
      }
    } catch (ClassNotFoundException ignored) {
      // Hosted unit tests have the JNX API only.
    }
    Method getAllocations = findMethod(acl.getClass(), "getAllocations");
    if (getAllocations == null) {
      throw new KeepExceptionWrongDataRequest("ACL handle is not available");
    }
    getAllocations.setAccessible(true);
    Object allocations = getAllocations.invoke(acl);
    if (allocations == null) {
      throw new KeepExceptionWrongDataRequest("ACL handle is not available");
    }
    Object handle = allocations.getClass().getMethod("getAclHandle").invoke(allocations);
    if (handle == null) {
      throw new KeepExceptionWrongDataRequest("ACL handle is not available");
    }
    Object value = handle.getClass().getMethod("getValue").invoke(handle);
    if (!(value instanceof Number number) || number.longValue() == 0L) {
      throw new KeepExceptionWrongDataRequest("ACL handle is not available");
    }
    return number.intValue();
  }

  private static int invokeAclGetFlags(int aclHandle) throws Exception {
    Class<?> nativeLibrary = Class.forName("com.sun.jna.NativeLibrary");
    Object library = nativeLibrary.getMethod("getInstance", String.class).invoke(null, "nnotes");
    Object function =
        library.getClass().getMethod("getFunction", String.class).invoke(library, "ACLGetFlags");
    Class<?> intByRefClass = Class.forName("com.sun.jna.ptr.IntByReference");
    Object flagsRef = intByRefClass.getConstructor().newInstance();
    Object status =
        function
            .getClass()
            .getMethod("invoke", Class.class, Object[].class)
            .invoke(function, short.class, new Object[] {aclHandle, flagsRef});
    if (!(status instanceof Number number) || number.shortValue() != 0) {
      throw new KeepExceptionWrongDataRequest("ACL flags could not be read");
    }
    Object value = intByRefClass.getMethod("getValue").invoke(flagsRef);
    if (!(value instanceof Number flags)) {
      throw new KeepExceptionWrongDataRequest("ACL flags could not be read");
    }
    return flags.intValue();
  }

  private static short invokeAclSetFlags(int aclHandle, int flags) throws Exception {
    Class<?> nativeLibrary = Class.forName("com.sun.jna.NativeLibrary");
    Object library = nativeLibrary.getMethod("getInstance", String.class).invoke(null, "nnotes");
    Object function =
        library.getClass().getMethod("getFunction", String.class).invoke(library, "ACLSetFlags");
    Object status =
        function
            .getClass()
            .getMethod("invoke", Class.class, Object[].class)
            .invoke(function, short.class, new Object[] {aclHandle, flags});
    if (!(status instanceof Number number)) {
      throw new KeepExceptionWrongDataRequest("ACL flags setter returned no status");
    }
    return number.shortValue();
  }

  private static short invokeDbStoreAcl(int dbHandle, int aclHandle) throws Exception {
    Class<?> nativeLibrary = Class.forName("com.sun.jna.NativeLibrary");
    Object library = nativeLibrary.getMethod("getInstance", String.class).invoke(null, "nnotes");
    Object function =
        library.getClass().getMethod("getFunction", String.class).invoke(library, "NSFDbStoreACL");
    Object status =
        function
            .getClass()
            .getMethod("invoke", Class.class, Object[].class)
            .invoke(function, short.class, new Object[] {dbHandle, aclHandle, 0, (short) 0});
    if (!(status instanceof Number number)) {
      throw new KeepExceptionWrongDataRequest("ACL store returned no status");
    }
    return number.shortValue();
  }

  private static short invokeSetMaxPasswordAccess(int dbHandle, short level) throws Exception {
    Class<?> nativeLibrary = Class.forName("com.sun.jna.NativeLibrary");
    Object library = nativeLibrary.getMethod("getInstance", String.class).invoke(null, "nnotes");
    Object function = library.getClass().getMethod("getFunction", String.class).invoke(library, "NSFSetMaxPasswordAccess");
    Object status =
        function
            .getClass()
            .getMethod("invoke", Class.class, Object[].class)
            .invoke(function, short.class, new Object[] {dbHandle, level});
    if (!(status instanceof Number number)) {
      throw new KeepExceptionWrongDataRequest("ACL maxinternetaccess setter returned no status");
    }
    return number.shortValue();
  }

  private static Method findMethod(Class<?> type, String name) {
    Class<?> current = type;
    while (current != null) {
      try {
        return current.getDeclaredMethod(name);
      } catch (NoSuchMethodException ignored) {
        current = current.getSuperclass();
      }
    }
    return null;
  }

  static List<StarterEntry> parseDxlEntries(Element root) throws KeepExceptionWrongDataRequest {
    NodeList nodes = root.getElementsByTagNameNS("*", "aclentry");
    if (nodes.getLength() == 0) {
      nodes = root.getElementsByTagName("aclentry");
    }
    List<StarterEntry> out = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      Node node = nodes.item(i);
      if (!(node instanceof Element entry)) {
        continue;
      }
      String name = entry.getAttribute("name");
      if (name == null || name.isBlank()) {
        continue;
      }
      AclLevel level = parseLevel(entry.getAttribute("level"));
      EnumSet<AclFlag> flags = flagsFromDxl(entry);
      List<String> roles = new ArrayList<>();
      NodeList children = entry.getChildNodes();
      for (int c = 0; c < children.getLength(); c++) {
        Node child = children.item(c);
        if (!(child instanceof Element roleEl)) {
          continue;
        }
        String local = roleEl.getLocalName() != null ? roleEl.getLocalName() : roleEl.getTagName();
        if (!"role".equalsIgnoreCase(local)) {
          continue;
        }
        String role = roleEl.getTextContent();
        if (role != null && !role.isBlank()) {
          roles.add(stripRoleBrackets(role));
        }
      }
      out.add(entry(name.trim(), level, flags, roles));
    }
    return out;
  }

  private static List<String> parseDxlRoles(Element root) {
    NodeList nodes = root.getElementsByTagNameNS("*", "role");
    if (nodes.getLength() == 0) {
      nodes = root.getElementsByTagName("role");
    }
    LinkedHashSet<String> roles = new LinkedHashSet<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      Node node = nodes.item(i);
      if (!(node instanceof Element roleEl)) {
        continue;
      }
      Node parent = roleEl.getParentNode();
      if (parent instanceof Element parentEl) {
        String parentName =
            parentEl.getLocalName() != null ? parentEl.getLocalName() : parentEl.getTagName();
        if ("aclentry".equalsIgnoreCase(parentName)) {
          continue;
        }
      }
      String role = roleEl.getTextContent();
      if (role != null && !role.isBlank()) {
        roles.add(stripRoleBrackets(role));
      }
    }
    return new ArrayList<>(roles);
  }

  private static EnumSet<AclFlag> flagsFromDxl(Element entry) {
    EnumSet<AclFlag> flags = EnumSet.noneOf(AclFlag.class);
    String type = entry.getAttribute("type");
    if (type != null) {
      String t = type.trim().toLowerCase(Locale.ROOT);
      if (t.contains("person")) {
        flags.add(AclFlag.PERSON);
      }
      if (t.contains("server")) {
        flags.add(AclFlag.SERVER);
      }
      if (t.contains("group")) {
        flags.add(AclFlag.GROUP);
      }
    }
    if (!truthy(entry.getAttribute("deletedocs"))) {
      flags.add(AclFlag.NODELETE);
    }
    if (truthy(entry.getAttribute("readpublicdocs"))) {
      flags.add(AclFlag.PUBLICREADER);
    }
    if (truthy(entry.getAttribute("writepublicdocs"))) {
      flags.add(AclFlag.PUBLICWRITER);
    }
    if (truthy(entry.getAttribute("noreplicate"))) {
      flags.add(AclFlag.NOREPLICATE);
    }
    if (hasAttr(entry, "createdocs") && !truthy(entry.getAttribute("createdocs"))) {
      flags.add(AclFlag.AUTHOR_NOCREATE);
    }
    if (truthy(entry.getAttribute("createpersonalagents"))) {
      flags.add(AclFlag.CREATE_PRAGENT);
    }
    if (truthy(entry.getAttribute("createpersonalviews"))
        || truthy(entry.getAttribute("createpersonalfolders"))) {
      flags.add(AclFlag.CREATE_PRFOLDER);
    }
    if (truthy(entry.getAttribute("createsharedviews"))
        || truthy(entry.getAttribute("createsharedfolders"))
        || truthy(entry.getAttribute("createfolder"))) {
      flags.add(AclFlag.CREATE_FOLDER);
    }
    if (truthy(entry.getAttribute("createlsjavaagents"))) {
      flags.add(AclFlag.CREATE_LOTUSSCRIPT);
    }
    return flags;
  }

  private static boolean hasAttr(Element entry, String name) {
    return entry.hasAttribute(name);
  }

  private static boolean truthy(String raw) {
    if (raw == null) {
      return false;
    }
    String v = raw.trim();
    return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
  }

  private static boolean falsey(String raw) {
    if (raw == null || raw.isBlank()) {
      return false;
    }
    String v = raw.trim();
    return "false".equalsIgnoreCase(v) || "0".equals(v) || "no".equalsIgnoreCase(v);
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
