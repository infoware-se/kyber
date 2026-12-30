package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.keep.exceptions.ErrorClassification;
import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionNotFound;
import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Same-title Notes/Web/Mobile hide siblings. {@code getForm(name)} and the other Domino name
 * lookups return one note; CRUD uses UNID, then title+{@code hide=}.
 */
final class HideSiblings {

  private HideSiblings() {}

  static boolean supports(String type) {
    return HideVariantFix.supportsType(type);
  }

  static String hintDxl(String type, String name, String hide) {
    String t = DesignBulkTypes.normalize(type);
    if ("frameset".equals(t)) {
      return FramesetDxlFix.hintDxl(name, hide);
    }
    String root = rootTag(t);
    String n = name == null ? "" : name.trim();
    StringBuilder out = new StringBuilder("<").append(root).append(" name=");
    out.append(quoteAttr(n));
    if (hide != null) {
      out.append(" hide=").append(quoteAttr(HideClient.normalizeHide(hide)));
    }
    out.append("/>");
    return out.toString();
  }

  /** DXL UNID or a non-empty {@code hide=} picks one sibling. */
  static boolean hasSelector(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return false;
    }
    String unid = NoteIds.unidFromDxl(dxl);
    if (unid != null && !unid.isBlank()) {
      return true;
    }
    return !HideClient.hideKey(dxl).isEmpty();
  }

  /**
   * Several notes share the title and their hide keys are not all the same. Same-title copies with
   * one hide stay a drainable group for import delete and export internals.
   */
  static boolean ambiguousHideGroup(int titleCount, int distinctHides) {
    return titleCount > 1 && distinctHides > 1;
  }

  /**
   * Named GET/PUT/DELETE cannot pick one note when the title is shared, unless UNID or {@code
   * hide=} identifies exactly one sibling.
   */
  static boolean duplicateTitleNeedsSelector(
      int titleCount, boolean unidSelector, boolean hideSpecified, int hideMatches) {
    if (titleCount <= 1) {
      return false;
    }
    if (unidSelector) {
      return false;
    }
    return !(hideSpecified && hideMatches == 1);
  }

  static boolean ambiguous(Database db, String type, String name) {
    TitleGroup group = titleGroup(db, type, name);
    return ambiguousHideGroup(group.count, group.distinctHides);
  }

  static int countByTitle(Database db, String type, String name) {
    if (db == null || name == null || name.isBlank()) {
      return 0;
    }
    String t = DesignBulkTypes.normalize(type);
    if ("frameset".equals(t)) {
      return FramesetDxlFix.countByTitle(db, name);
    }
    Stream<? extends DesignElement.NamedDesignElement> stream = HideVariantFix.namedStream(db, t);
    if (stream == null) {
      return 0;
    }
    String want = name.trim();
    int n = 0;
    var it = stream.iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          break;
        }
        DesignElement.NamedDesignElement el = it.next();
        if (el != null && HideVariantFix.titleMatches(t, el.getTitle(), want)) {
          n++;
        }
      } catch (RuntimeException skipped) {
        // continue
      }
    }
    return n;
  }

  private static TitleGroup titleGroup(Database db, String type, String name) {
    if (db == null || name == null || name.isBlank()) {
      return new TitleGroup(0, 0);
    }
    String t = DesignBulkTypes.normalize(type);
    String want = name.trim();
    int count = 0;
    Set<String> hides = new HashSet<>();
    Stream<? extends DesignElement.NamedDesignElement> stream = HideVariantFix.namedStream(db, t);
    if (stream == null) {
      return new TitleGroup(0, 0);
    }
    var it = stream.iterator();
    while (true) {
      DesignElement.NamedDesignElement el;
      try {
        if (!it.hasNext()) {
          break;
        }
        el = it.next();
      } catch (RuntimeException skipped) {
        continue;
      }
      if (el == null || !HideVariantFix.titleMatches(t, el.getTitle(), want)) {
        continue;
      }
      count++;
      hides.add(hideFromFlags(el));
    }
    return new TitleGroup(count, hides.size());
  }

  /** Client hide from {@code $Flags}, without a DXL export on the delete path. */
  private static String hideFromFlags(DesignElement.NamedDesignElement el) {
    try {
      var doc = el.getDocument();
      if (doc == null) {
        return "";
      }
      var values = doc.getItemValue("$Flags");
      if (values == null || values.isEmpty() || values.get(0) == null) {
        return "";
      }
      return HideClient.hideFromFlags(values.get(0).toString());
    } catch (Exception ignored) {
      return "";
    }
  }

  private record TitleGroup(int count, int distinctHides) {}

  static Optional<DesignElement> find(Database db, String type, String name, String dxl) {
    if (db == null || name == null || name.isBlank()) {
      return Optional.empty();
    }
    String t = DesignBulkTypes.normalize(type);
    String want = name.trim();
    if ("frameset".equals(t)) {
      return FramesetDxlFix.findImported(db, want, dxl).map(fs -> (DesignElement) fs);
    }
    String unid = NoteIds.unidFromDxl(dxl);
    if (unid != null && !unid.isBlank()) {
      try {
        Optional<DesignElement> byUnid = db.getDesign().getDesignElementByUNID(unid);
        if (byUnid.isPresent()
            && byUnid.get() instanceof DesignElement.NamedDesignElement named
            && HideVariantFix.titleMatches(t, named.getTitle(), want)) {
          return byUnid;
        }
      } catch (RuntimeException ignored) {
        // Fall through to title+hide.
      }
    }
    String wantHide = HideClient.hideKey(dxl);
    boolean hideSpecified = !wantHide.isEmpty();
    DesignElement uniqueTitle = null;
    int titleMatches = 0;
    DesignElement hideMatch = null;
    int hideMatches = 0;
    Set<String> hides = new HashSet<>();
    Stream<? extends DesignElement.NamedDesignElement> stream = HideVariantFix.namedStream(db, t);
    if (stream == null) {
      return Optional.empty();
    }
    DxlExporter exporter = null;
    var it = stream.iterator();
    while (true) {
      DesignElement.NamedDesignElement el;
      try {
        if (!it.hasNext()) {
          break;
        }
        el = it.next();
      } catch (RuntimeException skipped) {
        continue;
      }
      if (el == null || !HideVariantFix.titleMatches(t, el.getTitle(), want)) {
        continue;
      }
      titleMatches++;
      uniqueTitle = el;
      String liveHide = "";
      try {
        if (exporter == null) {
          exporter = DxlExportOptions.create(db);
        }
        liveHide = HideClient.hideKey(exporter.exportDocument(el.getDocument()));
      } catch (Exception ignored) {
        liveHide = "";
      }
      hides.add(liveHide);
      if (wantHide.equals(liveHide)) {
        hideMatches++;
        hideMatch = el;
      }
    }
    if (hideMatches == 1) {
      return Optional.of(hideMatch);
    }
    if (titleMatches == 1) {
      return Optional.of(uniqueTitle);
    }
    // Same-title copies that share one hide are not Notes/Web siblings. Domino's name
    // getter returns one of them; requiring hide= here 409s a reused import NSF.
    if (!hideSpecified && titleMatches > 1 && hides.size() == 1) {
      return Optional.of(uniqueTitle);
    }
    if (hideSpecified && hideMatches > 1) {
      return Optional.of(hideMatch);
    }
    return Optional.empty();
  }

  static DesignElement require(Database db, String type, String name, String hide, String dxl)
      throws Exception {
    if (name == null || name.isBlank()) {
      throw new KeepExceptionWrongDataRequest(
          DesignElementLookup.typeLabel(type) + " name is required");
    }
    String t = DesignBulkTypes.normalize(type);
    String n = name.trim();
    String hint = dxl;
    if (hint == null || hint.isBlank()) {
      hint = hintDxl(t, n, hide);
    } else if (hide != null
        && HideClient.hideKey(hint).isEmpty()
        && NoteIds.unidFromDxl(hint) == null) {
      hint = hintDxl(t, n, hide);
    }
    String unid = NoteIds.unidFromDxl(hint);
    if (unid != null && !unid.isBlank()) {
      try {
        Optional<DesignElement> byUnid = db.getDesign().getDesignElementByUNID(unid);
        if (byUnid.isPresent()
            && byUnid.get() instanceof DesignElement.NamedDesignElement named
            && HideVariantFix.titleMatches(t, named.getTitle(), n)) {
          return byUnid.get();
        }
      } catch (RuntimeException ignored) {
        // Fall through to title uniqueness.
      }
    }
    int titles = countByTitle(db, t, n);
    boolean hideSpecified = hide != null || (hint != null && !HideClient.hideKey(hint).isEmpty());
    String hideKey = hide != null ? HideClient.normalizeHide(hide) : HideClient.hideKey(hint);
    int hideMatches = hideSpecified ? countHideMatches(db, t, n, hideKey) : 0;
    if (duplicateTitleNeedsSelector(titles, false, hideSpecified, hideMatches)) {
      throw KeepException.status(
          DesignElementLookup.typeLabel(t)
              + " name is shared by more than one note; pass hide= or a DXL UNID: "
              + n,
          ErrorClassification.CONFLICT);
    }
    Optional<DesignElement> found = find(db, t, n, hint);
    if (found.isPresent()) {
      return found.get();
    }
    throw new KeepExceptionNotFound(DesignElementLookup.typeLabel(t) + " not found: " + n);
  }

  static int countHideMatches(Database db, String type, String name, String hide) {
    if (db == null || name == null || name.isBlank()) {
      return 0;
    }
    String t = DesignBulkTypes.normalize(type);
    String want = name.trim();
    String wantHide = HideClient.normalizeHide(hide);
    int n = 0;
    Stream<? extends DesignElement.NamedDesignElement> stream = HideVariantFix.namedStream(db, t);
    if (stream == null) {
      return 0;
    }
    DxlExporter exporter = null;
    var it = stream.iterator();
    while (true) {
      DesignElement.NamedDesignElement el;
      try {
        if (!it.hasNext()) {
          break;
        }
        el = it.next();
      } catch (RuntimeException skipped) {
        continue;
      }
      if (el == null || !HideVariantFix.titleMatches(t, el.getTitle(), want)) {
        continue;
      }
      String liveHide = "";
      try {
        if (exporter == null) {
          exporter = DxlExportOptions.create(db);
        }
        liveHide = HideClient.hideKey(exporter.exportDocument(el.getDocument()));
      } catch (Exception ignored) {
        liveHide = "";
      }
      if (wantHide.equals(liveHide)) {
        n++;
      }
    }
    return n;
  }

  private static String rootTag(String type) {
    return switch (type) {
      case "image" -> "imageresource";
      case "navigator" -> "navigator";
      default -> type;
    };
  }

  private static String quoteAttr(String value) {
    String v = value == null ? "" : value;
    if (v.indexOf('\'') >= 0 && v.indexOf('"') < 0) {
      return "\"" + v + "\"";
    }
    return "'" + v.replace("'", "") + "'";
  }
}
