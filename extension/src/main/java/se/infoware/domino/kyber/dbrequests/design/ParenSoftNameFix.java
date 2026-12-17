package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Domino view/folder/form/subform lookup soft-matches {@code (Name)} with {@code Name}
 * (case-insensitive). A source NSF can hold both; bulk DXL upsert collapses them onto one note.
 *
 * <p>For soft-colliding titles, import under a unique staging name, then rename in-place via {@code
 * $TITLE} (preserving {@code |} alias segments) so both final titles coexist.
 */
final class ParenSoftNameFix {

  /** Same field as {@link ImageSoftNameFix#FINAL_NAME} — ImportDesign finalizes either. */
  static final String FINAL_NAME = ImageSoftNameFix.FINAL_NAME;

  private static final Set<String> TYPES =
      Set.of("view", "folder", "form", "subform");

  private ParenSoftNameFix() {}

  /** Soft identity: strip one outer {@code (…)} pair, then lower-case. */
  static String softKey(String name) {
    if (name == null || name.isBlank()) {
      return "";
    }
    String t = name.trim();
    if (t.length() >= 2 && t.startsWith("(") && t.endsWith(")")) {
      t = t.substring(1, t.length() - 1).trim();
    }
    return t.toLowerCase(Locale.ROOT);
  }

  /**
   * Stage soft-colliding rows. Pass NSF soft claims so a later chunk cannot replace an earlier note
   * that only differs by parentheses / case.
   */
  static List<JsonObject> prepareBatch(
      List<JsonObject> elements, Map<String, String> softClaimsFromNsf) {
    if (elements == null || elements.isEmpty()) {
      return elements;
    }
    List<JsonObject> out = new ArrayList<>(elements.size());
    for (JsonObject el : elements) {
      out.add(el == null ? null : el.copy());
    }

    Map<String, String> softClaimed =
        softClaimsFromNsf == null || softClaimsFromNsf.isEmpty()
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(softClaimsFromNsf);

    // type\0soft → indexes
    Map<String, List<Integer>> bySoft = new LinkedHashMap<>();
    List<String> exactNames = new ArrayList<>(out.size());
    List<String> types = new ArrayList<>(out.size());

    for (int i = 0; i < out.size(); i++) {
      JsonObject el = out.get(i);
      if (el == null || el.getBoolean("delete", false)) {
        exactNames.add("");
        types.add("");
        continue;
      }
      String type = DesignBulkTypes.normalize(el.getString("type", ""));
      if (!TYPES.contains(type)) {
        exactNames.add("");
        types.add("");
        continue;
      }
      String dxl = el.getString("dxl", "");
      if (dxl == null || dxl.isBlank()) {
        exactNames.add("");
        types.add("");
        continue;
      }
      String name = DesignDxl.designName(dxl);
      if (name == null || name.isBlank()) {
        name = el.getString("name");
      }
      name = name == null ? "" : name.trim();
      exactNames.add(name);
      types.add(type);
      if (name.isEmpty()) {
        continue;
      }
      String soft = softKey(name);
      if (soft.isEmpty()) {
        continue;
      }
      bySoft.computeIfAbsent(type + "\0" + soft, k -> new ArrayList<>()).add(i);
    }

    int stagingSeq = 0;
    for (Map.Entry<String, List<Integer>> e : bySoft.entrySet()) {
      String key = e.getKey();
      List<Integer> idxs = e.getValue();
      int sep = key.indexOf('\0');
      String type = sep < 0 ? "" : key.substring(0, sep);
      String soft = sep < 0 ? key : key.substring(sep + 1);
      String claimKey = type + "\0" + soft;
      String nsfOwner = softClaimed.get(claimKey);
      // Exact duplicate titles (same name twice) share a soft key but are missingDup, not
      // paren soft-collapse — do not stage those (CREATE+rename crashes / confuses Domino).
      LinkedHashSet<String> distinctExact = new LinkedHashSet<>();
      for (int i : idxs) {
        String exact = exactNames.get(i);
        if (!exact.isEmpty()) {
          distinctExact.add(exact);
        }
      }
      boolean softCollisionInBatch = distinctExact.size() > 1;
      boolean conflictsWithNsf = false;
      if (nsfOwner != null) {
        for (int i : idxs) {
          String exact = exactNames.get(i);
          if (!exact.isEmpty() && !exact.equals(nsfOwner)) {
            conflictsWithNsf = true;
            break;
          }
        }
      }
      if (!softCollisionInBatch && !conflictsWithNsf) {
        if (!idxs.isEmpty()) {
          String exact = exactNames.get(idxs.get(0));
          if (!exact.isEmpty()) {
            softClaimed.putIfAbsent(claimKey, exact);
          }
        }
        continue;
      }

      for (int i : idxs) {
        String finalName = exactNames.get(i);
        if (finalName.isEmpty()) {
          continue;
        }
        stagingSeq++;
        String staging = stagingName(stagingSeq, finalName);
        JsonObject el = out.get(i);
        String dxl = el.getString("dxl", "");
        try {
          // Drop noteinfo/UNID so REPLACE_ELSE_CREATE cannot soft-merge onto a sibling mid-chunk.
          String renamed = DesignDxl.withName(DesignDxl.forNewNote(dxl), staging, dxlRoots(type));
          el.put("dxl", renamed);
        } catch (KeepExceptionWrongDataRequest ex) {
          continue;
        }
        el.put("name", staging);
        el.put(FINAL_NAME, finalName);
        softClaimed.put(claimKey, finalName);
      }
    }
    return out;
  }

  /** Soft claim key → exact title already in the NSF (first wins), scoped by type. */
  static Map<String, String> softClaimsFrom(Database db, Collection<String> types) {
    Map<String, String> claimed = new LinkedHashMap<>();
    if (db == null || types == null || types.isEmpty()) {
      return claimed;
    }
    Set<String> needed = new HashSet<>();
    for (String t : types) {
      String n = DesignBulkTypes.normalize(t == null ? "" : t);
      if (TYPES.contains(n)) {
        needed.add(n);
      }
    }
    if (needed.isEmpty()) {
      return claimed;
    }
    try {
      var design = db.getDesign();
      if (needed.contains("view")) {
        claimNamed(claimed, "view", design.getViews());
      }
      if (needed.contains("folder")) {
        claimNamed(claimed, "folder", design.getFolders());
      }
      if (needed.contains("form")) {
        claimNamed(claimed, "form", design.getForms());
      }
      if (needed.contains("subform")) {
        claimNamed(claimed, "subform", design.getSubforms());
      }
    } catch (RuntimeException ignored) {
      // Empty / half-created NSF.
    }
    return claimed;
  }

  static boolean needsFinalize(JsonObject el) {
    if (el == null) {
      return false;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if (!TYPES.contains(type)) {
      return false;
    }
    String finalName = el.getString(FINAL_NAME);
    return finalName != null && !finalName.isBlank();
  }

  static boolean isParenthesized(String name) {
    if (name == null) {
      return false;
    }
    String t = name.trim();
    return t.length() >= 2 && t.startsWith("(") && t.endsWith(")");
  }

  static void finalizeIfStaged(Database db, JsonObject el) throws KeepExceptionServer {
    if (db == null || el == null) {
      return;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if (!TYPES.contains(type)) {
      return;
    }
    String finalName = el.getString(FINAL_NAME);
    if (finalName == null || finalName.isBlank()) {
      return;
    }
    String staging = el.getString("name");
    if (staging == null || staging.isBlank()) {
      staging = DesignDxl.designName(el.getString("dxl", ""));
    }
    if (staging == null || staging.isBlank()) {
      throw new KeepExceptionServer(
          "staged %s missing staging name for finalize to %s", type, finalName);
    }
    if (staging.equals(finalName)) {
      return;
    }
    renameInPlace(db, type, staging.trim(), finalName.trim());
  }

  static void renameInPlace(Database db, String type, String fromName, String toName)
      throws KeepExceptionServer {
    // Prefer exact title scan — getView("(x)") / getView(staging) soft-match or miss.
    Optional<? extends DesignElement.NamedDesignElement> opt = findExactTitle(db, type, fromName);
    if (opt.isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing before in-place rename to %s", type, fromName, toName);
    }
    try {
      DesignElement.NamedDesignElement named = opt.get();
      // setTitle preserves alias segments when passed as varargs of the pipe-split title.
      String title = firstItemText(named.getDocument(), "$TITLE");
      if (title == null || title.isBlank()) {
        title = named.getTitle();
      }
      String newTitle = replaceTitleHead(title, fromName, toName);
      String[] titleParts = newTitle.split("\\|", -1);
      named.setTitle(titleParts);
      named.getDocument().save();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "In-place %s rename %s → %s failed: %s", type, fromName, toName, message);
    }
    if (findExactTitle(db, type, toName).isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing after in-place rename from %s", type, toName, fromName);
    }
  }

  private static Optional<? extends DesignElement.NamedDesignElement> findExactTitle(
      Database db, String type, String want) {
    Stream<? extends DesignElement.NamedDesignElement> stream = namedStream(db, type);
    if (stream == null || want == null) {
      return Optional.empty();
    }
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        String title = el.getTitle();
        if (title != null && title.trim().equals(want)) {
          return Optional.of(el);
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
    return Optional.empty();
  }

  private static Stream<? extends DesignElement.NamedDesignElement> namedStream(
      Database db, String type) {
    try {
      return switch (type) {
        case "view" -> db.getDesign().getViews();
        case "folder" -> db.getDesign().getFolders();
        case "form" -> db.getDesign().getForms();
        case "subform" -> db.getDesign().getSubforms();
        default -> null;
      };
    } catch (RuntimeException e) {
      return null;
    }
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
        if (name == null || name.isBlank()) {
          continue;
        }
        String owner = name.trim();
        String soft = softKey(owner);
        if (!soft.isEmpty()) {
          claimed.putIfAbsent(type + "\0" + soft, owner);
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
  }

  private static String[] dxlRoots(String type) {
    return switch (type) {
      case "view" -> new String[] {"view"};
      case "folder" -> new String[] {"folder"};
      case "form" -> new String[] {"form"};
      case "subform" -> new String[] {"subform"};
      default -> new String[] {type};
    };
  }

  /** Prefer preserving {@code Name|alias|…} when the head matches the staging title. */
  static String replaceTitleHead(String currentTitle, String fromName, String toName) {
    if (currentTitle == null || currentTitle.isBlank()) {
      return toName;
    }
    String title = currentTitle.trim();
    int pipe = title.indexOf('|');
    String head = pipe < 0 ? title : title.substring(0, pipe);
    String rest = pipe < 0 ? "" : title.substring(pipe);
    if (head.equals(fromName) || softKey(head).equals(softKey(fromName))) {
      return toName + rest;
    }
    return toName;
  }

  private static String firstItemText(Document doc, String item) {
    try {
      List<?> values = doc.getItemValue(item);
      if (values != null && !values.isEmpty() && values.get(0) != null) {
        String text = values.get(0).toString().trim();
        return text.isEmpty() ? null : text;
      }
    } catch (Exception ignored) {
      // missing
    }
    return null;
  }

  private static String stagingName(int seq, String finalName) {
    return "kyberparen" + seq + "x" + Integer.toHexString(finalName.hashCode());
  }
}
