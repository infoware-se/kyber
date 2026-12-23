package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.FrameContent;
import com.hcl.domino.design.Frameset;
import com.hcl.domino.design.FramesetLayout;
import com.hcl.domino.design.FramesetLayout.FrameSizeUnit;
import com.hcl.domino.dxl.DxlExporter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import se.infoware.domino.kyber.KyberLog;

/**
 * Frameset DXL repairs for round-trip.
 *
 * <ul>
 *   <li>{@code frameset_empty_cells} (pre-import): Domino sometimes exports nested {@code <frameset
 *       …/>} with no children; the importer then rejects the note (error 6925). Expand to N empty
 *       {@code <frame/>} children from {@code columns}/{@code rows}.
 *   <li>{@code frameset_columns_rows} (post-import, {@link DxlImportFixes}): re-apply sizes via JNX
 *       {@link FramesetLayout} after Domino mis-builds {@code $FrameSet}.
 * </ul>
 */
final class FramesetDxlFix {

  /** Allow {@code >} inside quoted attrs, e.g. {@code name='$fsLaunch>=190'}. */
  private static final String TAG_INSIDE = "(?:[^>\"']|\"[^\"]*\"|'[^']*')*";

  private static final Pattern FRAMESET_OPEN =
      Pattern.compile(
          "<frameset\\b(" + TAG_INSIDE + ")>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern EMPTY_FRAMESET =
      Pattern.compile(
          "<frameset\\b(" + TAG_INSIDE + "?)\\s*(?:/>|>\\s*</frameset>)",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern COLUMNS =
      Pattern.compile("\\bcolumns\\s*=\\s*['\"]([^'\"]*)['\"]", Pattern.CASE_INSENSITIVE);
  private static final Pattern ROWS =
      Pattern.compile("\\brows\\s*=\\s*['\"]([^'\"]*)['\"]", Pattern.CASE_INSENSITIVE);
  private static final Pattern NEST_TOKEN =
      Pattern.compile(
          "(?is)</frameset\\s*>|<frameset\\b(?:"
              + TAG_INSIDE
              + ")(/?)>|</frame\\s*>|<frame\\b(?:"
              + TAG_INSIDE
              + ")(/?)>");

  private static final Logger LOG = KyberLog.of(FramesetDxlFix.class);

  private FramesetDxlFix() {}

  /**
   * Expand empty / self-closing nested {@code <frameset>} tags so Domino's importer accepts the
   * DXL. Call before {@code DxlImporter}. Idempotent when every frameset already has children.
   */
  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return dxl;
    }
    Matcher m = EMPTY_FRAMESET.matcher(dxl);
    StringBuilder out = new StringBuilder(dxl.length() + 64);
    while (m.find()) {
      String attrs = m.group(1) == null ? "" : m.group(1).trim();
      if (attrs.endsWith("/")) {
        attrs = attrs.substring(0, attrs.length() - 1).trim();
      }
      int n = cellCountFromAttrs(attrs);
      if (n < 1) {
        n = 1;
      }
      StringBuilder repl = new StringBuilder();
      repl.append("<frameset");
      if (!attrs.isEmpty()) {
        repl.append(' ').append(attrs);
      }
      repl.append('>');
      for (int i = 0; i < n; i++) {
        repl.append("<frame/>");
      }
      repl.append("</frameset>");
      m.appendReplacement(out, Matcher.quoteReplacement(repl.toString()));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static int cellCountFromAttrs(String attrs) {
    if (attrs == null || attrs.isBlank()) {
      return 0;
    }
    Matcher cols = COLUMNS.matcher(attrs);
    if (cols.find()) {
      return parseSizes(cols.group(1)).size();
    }
    Matcher rows = ROWS.matcher(attrs);
    if (rows.find()) {
      return parseSizes(rows.group(1)).size();
    }
    return 0;
  }

  /**
   * After a frameset DXL import, push {@code columns}/{@code rows} from the DXL onto the live
   * layout (root and nested framesets in document order). No-op when JNX cannot open the frameset.
   *
   * <p>Looks up the note that was just written (UNID, then title+{@code hide=}). {@code
   * getFrameset(name)} returns one sibling when Notes/Web variants share a title, and repairing
   * that sibling stamps the other variant's sizes onto it.
   */
  /**
   * @return warning when the live note cannot be resolved or JNX layout repair throws; {@code null}
   *     when repair ran or was skipped because the layout tree does not match the DXL nest
   */
  static String applyAfterImport(Database db, String name, String dxl) {
    if (db == null || name == null || name.isBlank() || dxl == null || dxl.isBlank()) {
      return null;
    }
    try {
      Optional<Frameset> found = findImported(db, name, dxl);
      if (found.isEmpty()) {
        String warn = "frameset not resolved for size repair: " + name;
        KyberLog.warn(LOG, warn);
        return warn;
      }
      String liveDxl = exportDxl(db, found.get());
      // JNX Frameset.save() flattens nested <frameset> children into siblings. Skip the
      // size walk when export already has the DXL columns/rows; nest restore is a DXL REPLACE.
      if (liveDxl != null && sizeFingerprint(liveDxl).equals(sizeFingerprint(dxl))) {
        return null;
      }
      applyTo(found.get(), dxl);
      return null;
    } catch (RuntimeException e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String warn = "frameset size repair failed for " + name + ": " + message;
      KyberLog.warn(LOG, warn);
      return warn;
    }
  }

  static void applyTo(Frameset frameset, String dxl) {
    if (frameset == null || dxl == null || dxl.isBlank()) {
      return;
    }
    FramesetLayout root = frameset.getLayout();
    List<SizeList> lists = sizeListsFromDxl(dxl);
    if (lists.isEmpty()) {
      return;
    }
    // Hide-variant REPLACE can leave a layout tree that does not match the DXL nest. Walking
    // that tree and saving flattens nested <frameset> notes (ddm $fsMainInnerLeftFixedCaption web).
    if (layoutNodeCount(root) != lists.size()) {
      return;
    }
    // DXL lists every <frameset> open tag in document order; walk the layout tree the same way.
    applyTree(root, lists, new int[] {0});
    saveAllowingResign(frameset);
  }

  /**
   * DXL import can leave inconsistent field signatures after a comment or {@code $Comment} change.
   * {@code save()} then throws 0x2dc until the note is signed again.
   */
  static void saveAllowingResign(Frameset frameset) {
    if (frameset == null) {
      return;
    }
    try {
      frameset.save();
    } catch (RuntimeException e) {
      if (!isInvalidSignature(e)) {
        throw e;
      }
      frameset.sign();
      frameset.save();
    }
  }

  static void saveAllowingResign(Document doc) {
    if (doc == null) {
      return;
    }
    try {
      doc.save();
    } catch (RuntimeException e) {
      if (!isInvalidSignature(e)) {
        throw e;
      }
      doc.sign();
      doc.save();
    }
  }

  static boolean isInvalidSignature(Throwable e) {
    return e != null && isInvalidSignatureMessage(e.getMessage());
  }

  static boolean isInvalidSignatureMessage(String message) {
    if (message == null || message.isBlank()) {
      return false;
    }
    String lower = message.toLowerCase(Locale.ROOT);
    return lower.contains("signature") || lower.contains("0x2dc") || lower.contains("2dc");
  }

  /**
   * Drop 0x2dc fragments so a recovered signature does not fail the frameset import. Other repair
   * text stays.
   */
  static String withoutSignatureWarnings(String warning) {
    if (warning == null || warning.isBlank()) {
      return null;
    }
    StringBuilder kept = new StringBuilder();
    for (String part : warning.split(";")) {
      String trimmed = part.trim();
      if (trimmed.isEmpty() || isInvalidSignatureMessage(trimmed)) {
        continue;
      }
      if (kept.length() > 0) {
        kept.append("; ");
      }
      kept.append(trimmed);
    }
    return kept.length() == 0 ? null : kept.toString();
  }

  static int layoutNodeCount(FramesetLayout layout) {
    if (layout == null) {
      return 0;
    }
    int n = 1;
    for (int i = 0; i < layout.getCount(); i++) {
      FrameContent<?> content = layout.getContent(i);
      if (content instanceof FramesetLayout child) {
        n += layoutNodeCount(child);
      }
    }
    return n;
  }

  /**
   * Live frameset for this import. Prefer DXL UNID when that note exists in {@code db}
   * (hide-variant REPLACE keeps the clone UNID). Otherwise match title and {@code hide=}. A unique
   * title is enough when only one sibling exists. Empty when several siblings share the title and
   * hide cannot pick one — do not fall back to {@code getFrameset(name)}.
   */
  static Optional<Frameset> findImported(Database db, String name, String dxl) {
    if (db == null || name == null || name.isBlank()) {
      return Optional.empty();
    }
    String want = name.trim();
    return findImported(db, name, dxl, NoteIds.unidFromDxl(dxl));
  }

  static Optional<Frameset> findImported(Database db, String name, String dxl, String unid) {
    if (db == null || name == null || name.isBlank()) {
      return Optional.empty();
    }
    String want = name.trim();
    if (unid != null && !unid.isBlank()) {
      try {
        Optional<DesignElement> byUnid = db.getDesign().getDesignElementByUNID(unid);
        if (byUnid.isPresent() && byUnid.get() instanceof Frameset fs) {
          return Optional.of(fs);
        }
      } catch (RuntimeException ignored) {
        // Fall through to title+hide.
      }
    }
    String wantHide = HideClient.hideKey(dxl);
    boolean hideSpecified = !wantHide.isEmpty();
    Frameset uniqueTitle = null;
    int titleMatches = 0;
    Frameset hideMatch = null;
    int hideMatches = 0;
    Set<String> hides = new HashSet<>();
    DxlExporter exporter = null;
    try {
      var it = db.getDesign().getFramesets().iterator();
      while (true) {
        Frameset fs;
        try {
          if (!it.hasNext()) {
            break;
          }
          fs = it.next();
        } catch (RuntimeException skipped) {
          continue;
        }
        if (fs == null || !titleMatches(fs.getTitle(), want)) {
          continue;
        }
        titleMatches++;
        uniqueTitle = fs;
        String liveHide = "";
        try {
          if (exporter == null) {
            exporter = DxlExportOptions.create(db);
          }
          liveHide = HideClient.hideKey(exporter.exportDocument(fs.getDocument()));
        } catch (Exception ignored) {
          liveHide = "";
        }
        hides.add(liveHide);
        if (wantHide.equals(liveHide)) {
          hideMatches++;
          hideMatch = fs;
        }
      }
    } catch (RuntimeException ignored) {
      return Optional.empty();
    }
    if (hideMatches == 1) {
      return Optional.of(hideMatch);
    }
    if (titleMatches == 1) {
      return Optional.of(uniqueTitle);
    }
    if (!hideSpecified && titleMatches > 1 && hides.size() == 1) {
      return Optional.of(uniqueTitle);
    }
    if (hideSpecified && hideMatches > 1) {
      return Optional.of(hideMatch);
    }
    return Optional.empty();
  }

  /** Same-title frameset notes, including Notes/Web/Mobile hide siblings. */
  static int countByTitle(Database db, String name) {
    if (db == null || name == null || name.isBlank()) {
      return 0;
    }
    String want = name.trim();
    int n = 0;
    try {
      var it = db.getDesign().getFramesets().iterator();
      while (true) {
        Frameset fs;
        try {
          if (!it.hasNext()) {
            break;
          }
          fs = it.next();
        } catch (RuntimeException skipped) {
          continue;
        }
        if (fs != null && titleMatches(fs.getTitle(), want)) {
          n++;
        }
      }
    } catch (RuntimeException ignored) {
      return n;
    }
    return n;
  }

  /**
   * Minimal DXL used to resolve a live frameset by title and optional {@code hide=}. {@code hide}
   * {@code null} omits the attribute so a unique title can still match.
   */
  static String hintDxl(String name, String hide) {
    String n = name == null ? "" : name.trim();
    StringBuilder out = new StringBuilder("<frameset name=");
    out.append(quoteAttr(n));
    if (hide != null) {
      out.append(" hide=").append(quoteAttr(HideClient.normalizeHide(hide)));
    }
    out.append("/>");
    return out.toString();
  }

  private static String quoteAttr(String value) {
    String v = value == null ? "" : value;
    if (v.indexOf('\'') >= 0 && v.indexOf('"') < 0) {
      return "\"" + v + "\"";
    }
    return "'" + v.replace("'", "") + "'";
  }

  /**
   * Domino DXL import drops frameset {@code hide='mobile'} (ias_servers {@code $ViewFrameset}).
   * Re-apply {@code $Flags} client bits from the incoming DXL after the last REPLACE.
   *
   * @return warning when the live note cannot be resolved or hide still differs after save
   */
  static String restoreClientHide(Database db, String name, String dxl) {
    if (db == null || name == null || name.isBlank() || dxl == null || dxl.isBlank()) {
      return null;
    }
    try {
      Optional<Frameset> found = findImported(db, name, dxl);
      if (found.isEmpty()) {
        String warn = "frameset not resolved for hide restore: " + name;
        KyberLog.warn(LOG, warn);
        return warn;
      }
      Document doc = found.get().getDocument();
      String flags = doc.getFirstItem("$Flags").map(item -> item.get(String.class, "")).orElse("");
      String wantFlags = HideClient.flagsWithClientHide(flags, HideClient.hideKey(dxl));
      if (!wantFlags.equals(flags == null ? "" : flags)) {
        doc.replaceItemValue("$Flags", wantFlags);
        saveAllowingResign(doc);
      }
      String liveHide = HideClient.hideKey(exportDxl(db, found.get()));
      String wantHide = HideClient.hideKey(dxl);
      if (!wantHide.equals(liveHide)) {
        String warn =
            "frameset hide restore failed for "
                + name
                + ": want hide="
                + wantHide
                + " live hide="
                + liveHide;
        KyberLog.warn(LOG, warn);
        return warn;
      }
      return null;
    } catch (RuntimeException e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      String warn = "frameset hide restore failed for " + name + ": " + message;
      KyberLog.warn(LOG, warn);
      return warn;
    }
  }

  static String sizeFingerprint(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    for (SizeList list : sizeListsFromDxl(dxl)) {
      if (out.length() > 0) {
        out.append('|');
      }
      out.append(list.columns() ? "c:" : "r:");
      for (int i = 0; i < list.sizes().size(); i++) {
        if (i > 0) {
          out.append(' ');
        }
        Size size = list.sizes().get(i);
        out.append(size.value());
        out.append(
            switch (size.unit()) {
              case PIXELS -> "px";
              case PERCENTAGE -> "%";
              default -> "";
            });
      }
    }
    return out.toString();
  }

  /**
   * Nesting of {@code frameset}/{@code frame} tags, ignoring attributes. Flattened Domino export
   * turns a nested {@code <frameset>…</frameset>} into {@code <frameset/>} plus sibling frames.
   */
  static String nestShape(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    Matcher m = NEST_TOKEN.matcher(dxl);
    while (m.find()) {
      String token = m.group();
      if (token.regionMatches(true, 0, "</frameset", 0, 10)) {
        out.append('}');
      } else if (token.regionMatches(true, 0, "<frameset", 0, 9)) {
        out.append(token.trim().endsWith("/>") ? "E" : "{");
      } else if (token.regionMatches(true, 0, "</frame", 0, 7)) {
        out.append(']');
      } else {
        out.append(token.trim().endsWith("/>") ? "f" : "[");
      }
    }
    return out.toString();
  }

  static boolean nestMatches(String liveDxl, String wantDxl) {
    return nestShape(liveDxl).equals(nestShape(wantDxl));
  }

  static String exportDxl(Database db, Frameset frameset) {
    if (db == null || frameset == null) {
      return null;
    }
    try {
      return DxlExportOptions.create(db).exportDocument(frameset.getDocument());
    } catch (Exception e) {
      return null;
    }
  }

  private static boolean titleMatches(String title, String want) {
    if (title == null || want == null) {
      return false;
    }
    return title.trim().equals(want);
  }

  /** Parse every {@code <frameset ...>} open tag's columns or rows list, root first. */
  static List<SizeList> sizeListsFromDxl(String dxl) {
    List<SizeList> out = new ArrayList<>();
    Matcher open = FRAMESET_OPEN.matcher(dxl);
    while (open.find()) {
      String attrs = open.group(1);
      Matcher cols = COLUMNS.matcher(attrs);
      if (cols.find()) {
        out.add(new SizeList(parseSizes(cols.group(1)), true));
        continue;
      }
      Matcher rows = ROWS.matcher(attrs);
      if (rows.find()) {
        out.add(new SizeList(parseSizes(rows.group(1)), false));
      }
    }
    return out;
  }

  static List<Size> parseSizes(String raw) {
    List<Size> out = new ArrayList<>();
    if (raw == null || raw.isBlank()) {
      return out;
    }
    for (String token : raw.trim().split("\\s+")) {
      parseSize(token).ifPresent(out::add);
    }
    return out;
  }

  static Optional<Size> parseSize(String token) {
    if (token == null || token.isBlank()) {
      return Optional.empty();
    }
    String t = token.trim().toLowerCase(Locale.ROOT);
    try {
      if (t.endsWith("px")) {
        return Optional.of(
            new Size(Integer.parseInt(t.substring(0, t.length() - 2)), FrameSizeUnit.PIXELS));
      }
      if (t.endsWith("%")) {
        return Optional.of(
            new Size(Integer.parseInt(t.substring(0, t.length() - 1)), FrameSizeUnit.PERCENTAGE));
      }
      return Optional.of(new Size(Integer.parseInt(t), FrameSizeUnit.RELATIVE));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private static void applyTree(FramesetLayout layout, List<SizeList> lists, int[] index) {
    if (layout == null || lists == null || index[0] >= lists.size()) {
      return;
    }
    applySizeList(layout, lists.get(index[0]++));
    for (int i = 0; i < layout.getCount(); i++) {
      FrameContent<?> content = layout.getContent(i);
      if (content instanceof FramesetLayout child) {
        applyTree(child, lists, index);
      }
    }
  }

  private static void applySizeList(FramesetLayout layout, SizeList list) {
    if (layout == null || list == null || list.sizes().isEmpty()) {
      return;
    }
    // DXL uses columns= vs rows=; JNX needs matching orientation or setSize lands on the wrong
    // axis.
    layout.setOrientation(
        list.columns()
            ? FramesetLayout.FramesetOrientation.LEFT_TO_RIGHT
            : FramesetLayout.FramesetOrientation.TOP_TO_BOTTOM);
    int n = Math.min(layout.getCount(), list.sizes().size());
    for (int i = 0; i < n; i++) {
      Size size = list.sizes().get(i);
      layout.getContent(i).setSize(size.value(), size.unit());
    }
  }

  record Size(int value, FrameSizeUnit unit) {}

  record SizeList(List<Size> sizes, boolean columns) {}
}
