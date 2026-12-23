package se.infoware.domino.kyber.dbrequests.design;

import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import se.infoware.domino.kyber.KyberLog;

/**
 * Templates sometimes ship a full note plus an empty shell with the same exact title. Domino UPSERT
 * can leave the empty note depending on import order.
 *
 * <p>Within each {@code type|name} group, drop only <em>empty shells</em> ({@code contentScore ==
 * 0}) when a richer sibling exists. Never collapse two non-empty notes — multilingual /
 * same-title variants (e.g. iwaredir agents) must all import. Groups with distinct client {@code
 * hide=} fingerprints are left alone for {@link HideVariantFix}. Distinct {@code $LANGUAGE} values
 * also skip the group.
 */
final class ExactTitleDedupFix {

  private static final Logger LOG = KyberLog.of(ExactTitleDedupFix.class);
  private static final Pattern ACTION_TAG = Pattern.compile("(?i)<action\\b");
  private static final Pattern OPEN_TAG = Pattern.compile("<(?![/?!])([a-zA-Z][a-zA-Z0-9]*)\\b");
  private static final Pattern LANGUAGE_ITEM =
      Pattern.compile(
          "(?is)<item\\s+name=(['\"])\\$LANGUAGE\\1[^>]*>\\s*<text>(.*?)</text>\\s*</item>");
  private static final Pattern ROOT_TAG =
      Pattern.compile("(?is)<([A-Za-z][\\w:.-]*)\\b([^>]*)>");
  private static final Pattern ROOT_LANGUAGE =
      Pattern.compile("(?i)\\blanguage=(['\"])(.*?)\\1");

  private ExactTitleDedupFix() {}

  /** Result of batch prep: kept elements plus rows describing dropped empty shells. */
  static final class Result {
    final List<JsonObject> elements;
    final List<JsonObject> deduped;

    Result(List<JsonObject> elements, List<JsonObject> deduped) {
      this.elements = elements;
      this.deduped = deduped;
    }
  }

  static List<JsonObject> prepareBatch(List<JsonObject> elements) {
    return prepare(elements).elements;
  }

  static Result prepare(List<JsonObject> elements) {
    if (elements == null || elements.isEmpty()) {
      return new Result(elements == null ? List.of() : elements, List.of());
    }

    List<String> keys = new ArrayList<>(elements.size());
    List<Integer> scores = new ArrayList<>(elements.size());
    List<Integer> lengths = new ArrayList<>(elements.size());
    List<String> hides = new ArrayList<>(elements.size());
    List<String> languages = new ArrayList<>(elements.size());
    Map<String, List<Integer>> byKey = new LinkedHashMap<>();

    for (int i = 0; i < elements.size(); i++) {
      JsonObject el = elements.get(i);
      if (el == null || el.getBoolean("delete", false)) {
        keys.add("");
        scores.add(0);
        lengths.add(0);
        hides.add("");
        languages.add("");
        continue;
      }
      String type = DesignBulkTypes.normalize(el.getString("type", ""));
      String dxl = el.getString("dxl", "");
      if (type.isEmpty()
          || (DesignBulkTypes.isSingleton(type) && !"dbicon".equals(type))
          || "acl".equals(type)) {
        keys.add("");
        scores.add(0);
        lengths.add(0);
        hides.add("");
        languages.add("");
        continue;
      }
      String name = resolveName(type, el, dxl);
      if (name == null || name.isBlank()) {
        keys.add("");
        scores.add(0);
        lengths.add(0);
        hides.add("");
        languages.add("");
        continue;
      }
      String key = type + '\0' + name.toLowerCase(Locale.ROOT);
      keys.add(key);
      scores.add(contentScore(type, dxl));
      lengths.add(dxl == null ? 0 : dxl.length());
      hides.add(HideVariantFix.hideKey(dxl));
      languages.add(languageKey(dxl));
      byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
    }

    Set<Integer> drop = new LinkedHashSet<>();
    List<JsonObject> deduped = new ArrayList<>();
    for (Map.Entry<String, List<Integer>> e : byKey.entrySet()) {
      List<Integer> idxs = e.getValue();
      if (idxs.size() < 2) {
        continue;
      }
      String type = e.getKey().substring(0, e.getKey().indexOf('\0'));
      if (HideVariantFix.supportsType(type) && distinctValues(idxs, hides) > 1) {
        // Leave hide client variants for HideVariantFix.
        continue;
      }
      if (distinctValues(idxs, languages) > 1) {
        // Multilingual same-title notes (e.g. iwaredir) — keep all.
        continue;
      }
      boolean anyRich = false;
      int bestRich = -1;
      for (int idx : idxs) {
        if (scores.get(idx) > 0) {
          anyRich = true;
          if (bestRich < 0 || richer(idx, bestRich, scores, lengths)) {
            bestRich = idx;
          }
        }
      }
      if (!anyRich) {
        // All empty shells — do not invent a winner.
        continue;
      }
      for (int idx : idxs) {
        if (scores.get(idx) != 0) {
          continue;
        }
        drop.add(idx);
        JsonObject el = elements.get(idx);
        String name = resolveName(type, el, el.getString("dxl", ""));
        KyberLog.info(
            LOG,
            "exact-title dedup drop empty-shell type="
                + type
                + " name="
                + name
                + " keepScore="
                + scores.get(bestRich));
        deduped.add(
            new JsonObject()
                .put("type", type)
                .put("name", name == null ? "" : name)
                .put("reason", "empty_shell")
                .put("score", 0)
                .put("keepScore", scores.get(bestRich)));
      }
    }

    if (drop.isEmpty()) {
      return new Result(elements, List.of());
    }
    List<JsonObject> out = new ArrayList<>(elements.size() - drop.size());
    for (int i = 0; i < elements.size(); i++) {
      if (drop.contains(i)) {
        continue;
      }
      JsonObject el = elements.get(i);
      if (el != null) {
        out.add(el);
      }
    }
    KyberLog.info(LOG, "exact-title dedup dropped=" + drop.size() + " kept=" + out.size());
    return new Result(out, deduped);
  }

  /** Shared Actions richness: number of {@code <action>} tags. */
  static int actionCount(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return 0;
    }
    Matcher m = ACTION_TAG.matcher(dxl);
    int n = 0;
    while (m.find()) {
      n++;
    }
    return n;
  }

  static int contentScore(String type, String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return 0;
    }
    if ("sharedactions".equals(type)) {
      return actionCount(dxl);
    }
    Matcher m = OPEN_TAG.matcher(dxl);
    int n = 0;
    while (m.find()) {
      n++;
    }
    // Exclude the root element itself.
    return Math.max(0, n - 1);
  }

  /** Package-visible for tests. Reads {@code $LANGUAGE} or the root {@code language=} attribute. */
  static String languageKey(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    Matcher m = LANGUAGE_ITEM.matcher(dxl);
    if (m.find()) {
      String lang = m.group(2);
      return lang == null ? "" : lang.trim().toLowerCase(Locale.ROOT);
    }
    Matcher root = ROOT_TAG.matcher(dxl);
    if (!root.find()) {
      return "";
    }
    Matcher langAttr = ROOT_LANGUAGE.matcher(root.group(2));
    if (!langAttr.find()) {
      return "";
    }
    String lang = langAttr.group(2);
    return lang == null ? "" : lang.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean richer(
      int cand, int best, List<Integer> scores, List<Integer> lengths) {
    int cs = scores.get(cand);
    int bs = scores.get(best);
    if (cs != bs) {
      return cs > bs;
    }
    return lengths.get(cand) > lengths.get(best);
  }

  private static int distinctValues(List<Integer> idxs, List<String> values) {
    Set<String> set = new LinkedHashSet<>();
    for (int i : idxs) {
      String v = values.get(i);
      set.add(v == null ? "" : v);
    }
    return set.size();
  }

  private static String resolveName(String type, JsonObject el, String dxl) {
    if ("sharedactions".equals(type)) {
      try {
        return DesignDxl.sharedActionsName(dxl, el.getString("name"));
      } catch (Exception e) {
        String preferred = el.getString("name");
        if (preferred != null && !preferred.isBlank()) {
          return preferred.trim();
        }
        return "$ACTIONS";
      }
    }
    String fromDxl = DesignDxl.designName(dxl);
    if (fromDxl != null && !fromDxl.isBlank()) {
      return fromDxl.trim();
    }
    String preferred = el.getString("name");
    return preferred == null ? "" : preferred.trim();
  }
}
