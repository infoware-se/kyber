package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.security.Acl;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import se.infoware.domino.kyber.KyberLog;

/**
 * View/folder DXL repairs for round-trip.
 *
 * <p>{@code view_readers} (pre-import): Domino exports {@code $Readers} with ACL role names from
 * the source database. Import into a fresh NSF that lacks those roles often leaves the view missing
 * or unreachable ({@code getView} empty / Domino {@code 0x1}). Strip reader items when a referenced
 * role is absent on the target ACL; keep them when every bracketed role already exists (ACL is
 * imported first on a full round-trip). Strips are logged via {@link KyberLog}.
 *
 * <p>{@code view_readable_defaults} (pre-import): view or folder DXL that omits color attributes is
 * stored as {@code bgcolor='black'} and {@code headerlinecount='0'}. Fill those from the starter.
 */
final class ViewDxlFix {

  private static final Logger LOG = KyberLog.of(ViewDxlFix.class);

  private static final Pattern READERS_ITEM =
      Pattern.compile("(?is)<item\\s+name=(['\"])\\$Readers\\1[^>]*>.*?</item\\s*>\\s*");
  private static final Pattern TEXT_VALUE = Pattern.compile("(?is)<text\\b[^>]*>(.*?)</text>");

  private ViewDxlFix() {}

  /**
   * Strip every {@code $Readers} item and fill omitted view display defaults. Prefer {@link
   * #prepareIncomingDxl(Database, String)} when the target ACL is known so roles that already exist
   * are kept.
   */
  static String prepareIncomingDxl(String dxl) {
    return prepareIncomingDxl(dxl, null);
  }

  /** Keep {@code $Readers} when every bracketed role is on {@code db}'s ACL; otherwise strip. */
  static String prepareIncomingDxl(Database db, String dxl) {
    return prepareIncomingDxl(dxl, roleNames(db));
  }

  /**
   * @param knownRoles role names without brackets (case-insensitive). {@code null} strips all
   *     {@code $Readers} items (unknown ACL). An empty set strips when any bracketed role appears.
   */
  static String prepareIncomingDxl(String dxl, Set<String> knownRoles) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    String stripped = dxl;
    if (dxl.contains("$Readers")) {
      stripped = stripMissingReaders(dxl, knownRoles);
    }
    return withReadableDefaults(stripped);
  }

  /**
   * Domino stores omitted view or folder colors as {@code bgcolor='black'} and {@code
   * headerlinecount='0'}. Fill those attributes from the starter when the caller left them out.
   */
  static String withReadableDefaults(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    Matcher root = Pattern.compile("(?is)<(view|folder)\\b([^>]*)>").matcher(dxl);
    if (!root.find()) {
      return dxl;
    }
    String tag = root.group(1);
    String attrs = root.group(2);
    String updated = attrs;
    updated = ensureAttr(updated, "bgcolor", "white");
    updated = ensureAttr(updated, "headerlinecount", "1");
    updated = ensureAttr(updated, "unreadcolor", "#0066b0");
    updated = ensureAttr(updated, "headers", "flat");
    updated = ensureAttr(updated, "altrowcolor", "#f7f7f7");
    updated = ensureAttr(updated, "headerbgcolor", "#0066b0");
    updated = ensureAttr(updated, "totalscolor", "#0066b0");
    if (updated.equals(attrs)) {
      return dxl;
    }
    return dxl.substring(0, root.start()) + "<" + tag + updated + ">" + dxl.substring(root.end());
  }

  private static String ensureAttr(String attrs, String name, String value) {
    if (Pattern.compile("(?i)\\b" + Pattern.quote(name) + "\\s*=").matcher(attrs).find()) {
      return attrs;
    }
    return attrs + " " + name + "='" + value + "'";
  }

  private static String stripMissingReaders(String dxl, Set<String> knownRoles) {
    if (knownRoles == null) {
      List<String> roles = missingBracketedRoles(dxl, Set.of());
      String out = READERS_ITEM.matcher(dxl).replaceAll("");
      if (!out.equals(dxl)) {
        reportStrip(roles.isEmpty() ? List.of("(all $Readers)") : roles);
      }
      return out;
    }
    Set<String> roles = normalizeRoleSet(knownRoles);
    Matcher item = READERS_ITEM.matcher(dxl);
    StringBuffer out = new StringBuffer(dxl.length());
    List<String> stripped = new ArrayList<>();
    while (item.find()) {
      String block = item.group();
      List<String> missing = missingBracketedRoles(block, roles);
      if (!missing.isEmpty()) {
        stripped.addAll(missing);
        item.appendReplacement(out, "");
      } else {
        item.appendReplacement(out, Matcher.quoteReplacement(block));
      }
    }
    item.appendTail(out);
    if (!stripped.isEmpty()) {
      reportStrip(stripped);
    }
    return out.toString();
  }

  /** ACL role names without brackets; empty when {@code db} is null or the ACL cannot be read. */
  static Set<String> roleNames(Database db) {
    if (db == null) {
      return Set.of();
    }
    try {
      Acl acl = db.getACL();
      if (acl == null || acl.getRoles() == null) {
        return Set.of();
      }
      Set<String> out = new HashSet<>();
      for (String role : acl.getRoles()) {
        String bare = stripRoleBrackets(role);
        if (!bare.isEmpty()) {
          out.add(bare.toLowerCase(Locale.ROOT));
        }
      }
      return Collections.unmodifiableSet(out);
    } catch (RuntimeException ignored) {
      return Set.of();
    }
  }

  private static void reportStrip(List<String> roles) {
    Set<String> uniq = new HashSet<>();
    List<String> ordered = new ArrayList<>();
    for (String r : roles) {
      if (r == null || r.isBlank()) {
        continue;
      }
      String key = r.toLowerCase(Locale.ROOT);
      if (uniq.add(key)) {
        ordered.add(r);
      }
    }
    KyberLog.info(
        LOG, "view_readers strip $Readers missingRoles=[" + String.join(", ", ordered) + "]");
  }

  /**
   * Bracketed role names in {@code xml} that are absent from {@code knownRolesLower}. When {@code
   * knownRolesLower} is empty, every bracketed role is "missing".
   */
  private static List<String> missingBracketedRoles(String xml, Set<String> knownRolesLower) {
    List<String> missing = new ArrayList<>();
    Matcher texts = TEXT_VALUE.matcher(xml);
    while (texts.find()) {
      String raw = texts.group(1) == null ? "" : texts.group(1).trim();
      if (raw.length() < 2 || raw.charAt(0) != '[' || raw.charAt(raw.length() - 1) != ']') {
        continue;
      }
      String bare = stripRoleBrackets(raw);
      if (bare.isEmpty()) {
        continue;
      }
      if (!knownRolesLower.contains(bare.toLowerCase(Locale.ROOT))) {
        missing.add(bare);
      }
    }
    return missing;
  }

  private static Set<String> normalizeRoleSet(Set<String> knownRoles) {
    if (knownRoles.isEmpty()) {
      return Set.of();
    }
    Set<String> out = new HashSet<>(knownRoles.size());
    for (String role : knownRoles) {
      String bare = stripRoleBrackets(role);
      if (!bare.isEmpty()) {
        out.add(bare.toLowerCase(Locale.ROOT));
      }
    }
    return out;
  }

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
}
