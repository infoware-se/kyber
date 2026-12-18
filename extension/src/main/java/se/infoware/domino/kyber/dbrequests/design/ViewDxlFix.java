package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.security.Acl;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * View/folder DXL repairs for round-trip.
 *
 * <p>{@code view_readers} (pre-import): Domino exports {@code $Readers} with ACL role names from
 * the source database. Import into a fresh NSF that lacks those roles often leaves the view
 * missing or unreachable ({@code getView} empty / Domino {@code 0x1}). Strip reader items when a
 * referenced role is absent on the target ACL; keep them when every bracketed role already exists
 * (ACL is imported first on a full round-trip).
 */
final class ViewDxlFix {

  private static final Pattern READERS_ITEM =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$Readers\\1[^>]*>.*?</item\\s*>\\s*");
  private static final Pattern TEXT_VALUE =
      Pattern.compile("(?is)<text\\b[^>]*>(.*?)</text>");

  private ViewDxlFix() {}

  /**
   * Strip every {@code $Readers} item. Prefer {@link #prepareIncomingDxl(Database, String)} when
   * the target ACL is known so roles that already exist are kept.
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
    if (dxl == null || dxl.isBlank() || !dxl.contains("$Readers")) {
      return dxl;
    }
    if (knownRoles == null) {
      return READERS_ITEM.matcher(dxl).replaceAll("");
    }
    Set<String> roles = normalizeRoleSet(knownRoles);
    Matcher item = READERS_ITEM.matcher(dxl);
    StringBuffer out = new StringBuffer(dxl.length());
    while (item.find()) {
      String block = item.group();
      if (readersNeedStrip(block, roles)) {
        item.appendReplacement(out, "");
      } else {
        item.appendReplacement(out, Matcher.quoteReplacement(block));
      }
    }
    item.appendTail(out);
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

  private static boolean readersNeedStrip(String itemXml, Set<String> knownRolesLower) {
    Matcher texts = TEXT_VALUE.matcher(itemXml);
    while (texts.find()) {
      String raw = texts.group(1) == null ? "" : texts.group(1).trim();
      if (raw.isEmpty()) {
        continue;
      }
      // Only bracketed entries are ACL roles; person/group names stay as-is.
      if (raw.length() < 2 || raw.charAt(0) != '[' || raw.charAt(raw.length() - 1) != ']') {
        continue;
      }
      String bare = stripRoleBrackets(raw).toLowerCase(Locale.ROOT);
      if (!bare.isEmpty() && !knownRolesLower.contains(bare)) {
        return true;
      }
    }
    return false;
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
