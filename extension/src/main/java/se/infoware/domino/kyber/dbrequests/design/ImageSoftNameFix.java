package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Domino image / file-resource lookup soft-matches titles case-insensitively after underscores are
 * removed ({@code V14Folder_Grey.png} vs {@code V14foldergrey.png}; {@code dijit/_Calendar.js} vs
 * {@code dijit/Calendar.js}). A source NSF can hold both; bulk DXL upsert collapses them.
 *
 * <p>For soft-colliding rows, import under unique staging names, then rename in-place via {@code
 * $TITLE} (no DxlImporter) so both final titles coexist.
 */
final class ImageSoftNameFix {

  /** JSON field: final design name after staging import. */
  static final String FINAL_NAME = "kyberFinalName";

  private ImageSoftNameFix() {}

  /** Domino soft identity for image / file-resource titles. */
  static String softKey(String name) {
    if (name == null || name.isBlank()) {
      return "";
    }
    return name.trim().toLowerCase(Locale.ROOT).replace("_", "");
  }

  /**
   * Rewrite soft-colliding image / fileresource rows to staging names. Pass NSF soft claims so a
   * later chunk cannot replace an earlier note that only differs by case/underscores.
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

    // type\0soft → indexes (image and fileresource soft-keys must not mix)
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
      if (!"image".equals(type) && !"fileresource".equals(type)) {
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
      bySoft.computeIfAbsent(type + "\0" + soft, k -> new ArrayList<>()).add(i);
    }

    int stagingSeq = 0;
    for (Map.Entry<String, List<Integer>> e : bySoft.entrySet()) {
      String key = e.getKey();
      List<Integer> idxs = e.getValue();
      String nsfOwner = softClaimed.get(key);
      boolean multiInBatch = idxs.size() > 1;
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
      boolean sameExactTitle = true;
      String firstExact = null;
      for (int i : idxs) {
        String exact = exactNames.get(i);
        if (exact == null || exact.isEmpty()) {
          continue;
        }
        if (firstExact == null) {
          firstExact = exact;
        } else if (!firstExact.equals(exact)) {
          sameExactTitle = false;
          break;
        }
      }
      if (sameExactTitle && !conflictsWithNsf) {
        // Same exact title is not a soft-name collision. HideVariantFix and
        // SameTitleDupFix own Notes/Web siblings and same-title copies.
        if (firstExact != null && !firstExact.isEmpty()) {
          softClaimed.putIfAbsent(key, firstExact);
        }
        continue;
      }
      if (!multiInBatch && !conflictsWithNsf) {
        // Unique soft key and either absent in NSF or exact same title — normal upsert.
        if (!idxs.isEmpty()) {
          String exact = exactNames.get(idxs.get(0));
          if (!exact.isEmpty()) {
            softClaimed.putIfAbsent(key, exact);
          }
        }
        continue;
      }

      for (int i : idxs) {
        String finalName = exactNames.get(i);
        if (finalName.isEmpty()) {
          continue;
        }
        String type = types.get(i);
        stagingSeq++;
        String staging = stagingName(stagingSeq, finalName);
        JsonObject el = out.get(i);
        String dxl = el.getString("dxl", "");
        try {
          el.put(
              "dxl",
              DesignDxl.withName(DesignDxl.forNewNote(dxl), staging, dxlRoots(type)));
        } catch (KeepExceptionWrongDataRequest ex) {
          continue;
        }
        el.put("name", staging);
        el.put(FINAL_NAME, finalName);
        softClaimed.put(key, finalName);
      }
    }
    return out;
  }

  /**
   * Soft key → exact title already in the NSF (first wins). Keys are {@code type\0soft} when both
   * image and fileresource may be present; legacy image-only callers still work via {@link
   * #softClaimsFrom(Database)}.
   */
  static Map<String, String> softClaimsFrom(Database db) {
    return softClaimsFrom(db, true, true);
  }

  static Map<String, String> softClaimsFrom(
      Database db, boolean includeImages, boolean includeFileResources) {
    Map<String, String> claimed = new LinkedHashMap<>();
    if (db == null) {
      return claimed;
    }
    try {
      var design = db.getDesign();
      if (includeImages) {
        claimNamed(claimed, "image", design.getImageResources());
      }
      if (includeFileResources) {
        claimNamed(claimed, "fileresource", design.getFileResources());
      }
    } catch (RuntimeException ignored) {
      // Empty / half-created NSF.
    }
    return claimed;
  }

  /**
   * After a staged import, set {@code $TITLE} to the real name without going through DXL import
   * (which would soft-match a sibling).
   */
  static void finalizeIfStaged(Database db, JsonObject el) throws KeepExceptionServer {
    if (db == null || el == null) {
      return;
    }
    String type = DesignBulkTypes.normalize(el.getString("type", ""));
    if (!"image".equals(type) && !"fileresource".equals(type)) {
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

  static void renameImageInPlace(Database db, String fromName, String toName)
      throws KeepExceptionServer {
    renameInPlace(db, "image", fromName, toName);
  }

  static void renameInPlace(Database db, String type, String fromName, String toName)
      throws KeepExceptionServer {
    Optional<? extends DesignElement> opt = lookup(db, type, fromName);
    if (opt.isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing before in-place rename to %s", type, fromName, toName);
    }
    try {
      Document doc = opt.get().getDocument();
      doc.replaceItemValue("$TITLE", toName);
      if (doc.hasItem("$FileNames")) {
        doc.replaceItemValue("$FileNames", toName);
      }
      doc.sign();
      doc.save();
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      throw new KeepExceptionServer(
          "In-place %s rename %s → %s failed: %s", type, fromName, toName, message);
    }
    if (lookup(db, type, toName).isEmpty()) {
      throw new KeepExceptionServer(
          "%s %s missing after in-place rename from %s", type, toName, fromName);
    }
  }

  private static Optional<? extends DesignElement> lookup(Database db, String type, String name) {
    try {
      return switch (type) {
        case "image" -> db.getDesign().getImageResource(name);
        case "fileresource" -> db.getDesign().getFileResource(name);
        default -> Optional.empty();
      };
    } catch (RuntimeException e) {
      return Optional.empty();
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
        claimed.putIfAbsent(type + "\0" + softKey(name), name.trim());
      } catch (RuntimeException skipped) {
        // continue
      }
    }
  }

  private static String[] dxlRoots(String type) {
    return "fileresource".equals(type)
        ? new String[] {"fileresource", "note"}
        : new String[] {"imageresource"};
  }

  /** Staging title that cannot soft-collide with normal names (no underscores needed). */
  private static String stagingName(int seq, String finalName) {
    String ext = "";
    int dot = finalName.lastIndexOf('.');
    if (dot > 0 && dot < finalName.length() - 1) {
      ext = finalName.substring(dot);
    }
    return "kyberimg" + seq + "x" + Integer.toHexString(finalName.hashCode()) + ext;
  }
}
