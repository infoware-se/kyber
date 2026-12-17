package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.DesignElement;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Domino DXL import matches design notes by name <em>or</em> any alias token. Two notes that share
 * an alias (e.g. framesets {@code MainFrameset Notes} and {@code MainFramesetWeb} both {@code
 * alias='MainFrameset'}, or mail forms {@code (wMemo)} {@code AlternateMemo|Memo} vs {@code
 * Message} {@code Memo}) collapse to one note even when import reports success for each row.
 *
 * <p>Before a bulk import, rewrite colliding aliases so each note stays distinct. Prefer keeping
 * the colliding token on at most one note per (type, token) group — the one whose name already
 * equals that token when present. Remaining aliases on other notes are preserved when they do not
 * collide.
 *
 * <p>Chunked clients send one HTTP body at a time; tokens already present in the target NSF are
 * treated as claimed so a later chunk cannot overwrite an earlier note via a shared alias.
 */
final class AliasCollisionFix {

  private AliasCollisionFix() {}

  /** Returns a new list; elements without DXL / delete rows are left unchanged. */
  static List<JsonObject> prepareBatch(List<JsonObject> elements) {
    return prepareBatch(elements, Map.of());
  }

  /**
   * @param claimedTokens type + {@code \0} + lower-case identity token → owner design name already
   *     in the NSF (from {@link #claimsFrom}); empty when the target has no design yet
   */
  static List<JsonObject> prepareBatch(
      List<JsonObject> elements, Map<String, String> claimedTokens) {
    if (elements == null || elements.isEmpty()) {
      return elements;
    }
    List<JsonObject> out = new ArrayList<>(elements.size());
    for (JsonObject el : elements) {
      out.add(el == null ? null : el.copy());
    }

    Map<String, String> claimed =
        claimedTokens == null || claimedTokens.isEmpty()
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(claimedTokens);

    // type|tokenLower → batch indexes that claim that token via alias (name-only claims use
    // claimed map / keeper selection below)
    Map<String, List<Integer>> aliasClaimers = new LinkedHashMap<>();
    List<String> names = new ArrayList<>(out.size());
    List<List<String>> aliasTokens = new ArrayList<>(out.size());
    List<String> types = new ArrayList<>(out.size());

    for (int i = 0; i < out.size(); i++) {
      JsonObject el = out.get(i);
      if (el == null || el.getBoolean("delete", false)) {
        names.add("");
        aliasTokens.add(List.of());
        types.add("");
        continue;
      }
      String type = DesignBulkTypes.normalize(el.getString("type", ""));
      String dxl = el.getString("dxl", "");
      if (type.isEmpty() || dxl == null || dxl.isBlank()) {
        names.add("");
        aliasTokens.add(List.of());
        types.add("");
        continue;
      }
      String name = DesignDxl.designName(dxl);
      if (name == null || name.isBlank()) {
        name = el.getString("name");
      }
      name = name == null ? "" : name.trim();
      List<String> tokens = DesignDxl.rootAliasTokens(dxl);
      names.add(name);
      aliasTokens.add(tokens);
      types.add(type);

      if (!name.isEmpty()) {
        claimed.putIfAbsent(claimKey(type, name), name);
      }
      for (String token : tokens) {
        aliasClaimers
            .computeIfAbsent(claimKey(type, token), k -> new ArrayList<>())
            .add(i);
      }
    }

    // Per batch index: alias tokens to drop
    List<Set<String>> drop = new ArrayList<>(out.size());
    for (int i = 0; i < out.size(); i++) {
      drop.add(new LinkedHashSet<>());
    }

    for (Map.Entry<String, List<Integer>> e : aliasClaimers.entrySet()) {
      String key = e.getKey();
      List<Integer> idxs = e.getValue();
      int sep = key.indexOf('\0');
      String type = sep < 0 ? "" : key.substring(0, sep);
      String tokenLower = sep < 0 ? key : key.substring(sep + 1);
      String tokenDisplay = null;
      for (int i : idxs) {
        for (String t : aliasTokens.get(i)) {
          if (t.toLowerCase(Locale.ROOT).equals(tokenLower)) {
            tokenDisplay = t;
            break;
          }
        }
        if (tokenDisplay != null) {
          break;
        }
      }
      if (tokenDisplay == null) {
        continue;
      }

      String dbOwner = claimed.get(key);
      int keep = indexToKeepAliasToken(names, idxs, tokenDisplay, dbOwner);

      for (int i : idxs) {
        if (i == keep) {
          continue;
        }
        drop.get(i).add(tokenDisplay);
      }

      // Later chunk / NSF already owns this token under a different design name: strip even the
      // within-batch keeper when it is not that owner.
      if (dbOwner != null && keep >= 0) {
        String keepName = names.get(keep);
        if (keepName.isEmpty() || !keepName.equalsIgnoreCase(dbOwner)) {
          drop.get(keep).add(tokenDisplay);
          keep = -1;
        }
      }

      if (keep >= 0 && !names.get(keep).isEmpty()) {
        claimed.put(key, names.get(keep));
      }
    }

    // Strip aliases that collide with an NSF note we are not updating (name match = same note).
    for (int i = 0; i < out.size(); i++) {
      String type = types.get(i);
      if (type.isEmpty()) {
        continue;
      }
      String name = names.get(i);
      for (String token : aliasTokens.get(i)) {
        String owner = claimed.get(claimKey(type, token));
        if (owner != null && (name.isEmpty() || !name.equalsIgnoreCase(owner))) {
          drop.get(i).add(token);
        }
      }
    }

    for (int i = 0; i < out.size(); i++) {
      if (drop.get(i).isEmpty()) {
        continue;
      }
      JsonObject el = out.get(i);
      String dxl = el.getString("dxl", "");
      List<String> remaining = new ArrayList<>();
      Set<String> dropLower = new HashSet<>();
      for (String d : drop.get(i)) {
        dropLower.add(d.toLowerCase(Locale.ROOT));
      }
      for (String token : aliasTokens.get(i)) {
        if (!dropLower.contains(token.toLowerCase(Locale.ROOT))) {
          remaining.add(token);
        }
      }
      String name = names.get(i);
      if (remaining.isEmpty()) {
        // Prefer name as a secondary key only when it does not reintroduce a dropped token
        // (same-title Notes/Web hide pairs often share name==alias; putting name back collapses).
        String fallback = null;
        if (!name.isEmpty() && !dropLower.contains(name.toLowerCase(Locale.ROOT))) {
          fallback = name;
        }
        el.put("dxl", DesignDxl.withAlias(dxl, fallback));
      } else {
        el.put("dxl", DesignDxl.withAlias(dxl, String.join("|", remaining)));
      }
    }
    return out;
  }

  /**
   * Identity tokens (name + aliases) already present in {@code db} for the design types about to
   * be imported. Used so chunked PUT /import does not collapse notes across requests.
   */
  static Map<String, String> claimsFrom(Database db, Collection<String> types) {
    Map<String, String> claimed = new LinkedHashMap<>();
    if (db == null || types == null || types.isEmpty()) {
      return claimed;
    }
    Set<String> needed = new HashSet<>();
    for (String t : types) {
      String n = DesignBulkTypes.normalize(t == null ? "" : t);
      if (!n.isEmpty()) {
        needed.add(n);
      }
    }
    try {
      var design = db.getDesign();
      if (needed.contains("form")) {
        claimNamed(claimed, "form", design.getForms());
      }
      if (needed.contains("subform")) {
        claimNamed(claimed, "subform", design.getSubforms());
      }
      if (needed.contains("frameset")) {
        claimNamed(claimed, "frameset", design.getFramesets());
      }
      if (needed.contains("view")) {
        claimNamed(claimed, "view", design.getViews());
      }
      if (needed.contains("folder")) {
        claimNamed(claimed, "folder", design.getFolders());
      }
      if (needed.contains("page")) {
        claimNamed(claimed, "page", design.getPages());
      }
      if (needed.contains("outline")) {
        claimNamed(claimed, "outline", design.getOutlines());
      }
      if (needed.contains("agent")) {
        claimNamed(claimed, "agent", design.getAgents());
      }
      if (needed.contains("image")) {
        claimNamed(claimed, "image", design.getImageResources());
      }
    } catch (RuntimeException ignored) {
      // Empty / half-created NSF — treat as no claims.
    }
    return claimed;
  }

  private static void claimNamed(
      Map<String, String> claimed,
      String type,
      Stream<? extends DesignElement.NamedDesignElement> stream) {
    if (stream == null) {
      return;
    }
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        String name = el.getTitle();
        if ("agent".equals(type)) {
          name = DesignDxl.unwrapAgentTitle(name);
        }
        if (name == null || name.isBlank()) {
          continue;
        }
        String owner = name.trim();
        claimed.putIfAbsent(claimKey(type, owner), owner);
        List<String> aliases;
        try {
          aliases = el.getAliases();
        } catch (RuntimeException ex) {
          continue;
        }
        if (aliases == null) {
          continue;
        }
        for (String alias : aliases) {
          if (alias == null || alias.isBlank()) {
            continue;
          }
          claimed.putIfAbsent(claimKey(type, alias.trim()), owner);
        }
      } catch (RuntimeException skipped) {
        // JNX can throw on one frameset and still return the rest.
      }
    }
  }

  private static int indexToKeepAliasToken(
      List<String> names, List<Integer> idxs, String token, String dbOwner) {
    if (dbOwner != null) {
      for (int i : idxs) {
        if (dbOwner.equalsIgnoreCase(names.get(i))) {
          return i;
        }
      }
    }
    for (int i : idxs) {
      String name = names.get(i);
      if (!name.isEmpty() && name.equalsIgnoreCase(token)) {
        return i;
      }
    }
    return idxs.get(0);
  }

  private static String claimKey(String type, String token) {
    return type + "\0" + token.toLowerCase(Locale.ROOT);
  }
}
