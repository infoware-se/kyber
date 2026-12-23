package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.data.DocumentClass;
import com.hcl.domino.dxl.DxlExporter;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepExceptionServer;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Notes workspace icon is the icon note, separate from the {@code $DBIcon} image resource. The
 * note also holds the launch settings. A write of {@code $DBIcon} copies the picture onto that
 * note and leaves every other part of the note, including the launch settings, as it was.
 */
final class WorkspaceIcon {

  private static final Pattern IMAGE =
      Pattern.compile("(?is)<(png|gif|jpeg)\\b[^>]*>.*?</\\1>");
  private static final Pattern LAUNCH =
      Pattern.compile("(?is)<launchsettings\\b[^>]*>.*?</launchsettings>|<launchsettings\\b[^>]*/>");
  private static final Pattern ROOT_CLOSE =
      Pattern.compile("(?is)</(iconnote|note)\\s*>\\s*$");

  private WorkspaceIcon() {}

  /**
   * Copy the picture from an image-resource DXL onto the icon note. Does nothing when the DXL has
   * no {@code png}, {@code gif}, or {@code jpeg} element, or when the database has no icon note.
   */
  static void sync(Database db, DxlImporter importer, String imageResourceDxl) throws Exception {
    String image = imageElement(imageResourceDxl);
    if (image == null || db == null) {
      return;
    }
    int noteId = db.getSpecialNoteId(DocumentClass.ICON);
    if (noteId == 0) {
      return;
    }
    Optional<Document> note = db.getDocumentById(noteId);
    if (note.isEmpty()) {
      return;
    }
    DxlExporter exporter = DxlExportOptions.create(db);
    String current = exporter.exportDocument(note.get());
    String updated = withImage(current, image);
    String launch = launchSettings(current);
    if (!launch.isEmpty() && !updated.contains(launch)) {
      throw new KeepExceptionServer("Icon note launch settings were not preserved");
    }
    DxlDesignPatch.importIconNote(importer, updated, db);
  }

  /** The first {@code png}, {@code gif}, or {@code jpeg} element, or null. */
  static String imageElement(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return null;
    }
    Matcher match = IMAGE.matcher(dxl);
    return match.find() ? match.group() : null;
  }

  /**
   * Icon-note DXL with {@code imageElement} in place of the existing picture. Launch settings and
   * the rest of the note stay. When the note has no picture element yet, the image is inserted
   * before the closing root tag.
   */
  static String withImage(String iconDxl, String imageElement) {
    if (iconDxl == null || iconDxl.isBlank() || imageElement == null || imageElement.isBlank()) {
      return iconDxl;
    }
    Matcher picture = IMAGE.matcher(iconDxl);
    if (picture.find()) {
      return picture.replaceFirst(Matcher.quoteReplacement(imageElement));
    }
    Matcher close = ROOT_CLOSE.matcher(iconDxl);
    if (!close.find()) {
      return iconDxl;
    }
    return iconDxl.substring(0, close.start()) + imageElement + iconDxl.substring(close.start());
  }

  static String launchSettings(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    Matcher match = LAUNCH.matcher(dxl);
    return match.find() ? match.group() : "";
  }

  /**
   * Database DXL that {@link DxlDesignPatch#importLaunchSettings} can apply. Empty when the icon
   * note has no {@code launchsettings} element.
   */
  static String launchSettingsDxl(String iconDxl) {
    return wrapLaunchSettings(launchSettings(iconDxl));
  }

  /**
   * Live icon notes store launch as {@code $Flags} plus items such as {@code $DefaultFrameset}.
   * DXL export of that note does not include a {@code launchsettings} element, so rebuild one.
   */
  static String launchSettingsDxl(Document icon) {
    if (icon == null) {
      return "";
    }
    return wrapLaunchSettings(launchSettingsFromIcon(icon));
  }

  static String launchSettingsFromIcon(Document icon) {
    if (icon == null) {
      return "";
    }
    String flags = itemText(icon, "$Flags");
    if (flags == null) {
      flags = "";
    }
    return launchSettingsFromItems(flags, name -> itemText(icon, name));
  }

  static String launchSettingsFromItems(String flags, Function<String, String> items) {
    if (flags == null) {
      flags = "";
    }
    StringBuilder launch = new StringBuilder("<launchsettings>");
    launch.append(notesLaunch(flags, items));
    String web = webLaunch(flags, items);
    if (!web.isEmpty()) {
      launch.append(web);
    }
    launch.append("</launchsettings>");
    return launch.toString();
  }

  static String notesLaunch(String flags, Function<String, String> items) {
    StringBuilder out = new StringBuilder("<noteslaunch");
    if (flags.indexOf('F') >= 0) {
      out.append(" whenopened='openframeset'");
      appendAttr(out, "frameset", items.apply("$DefaultFrameset"));
      if (flags.indexOf('K') >= 0) {
        out.append(" restorelastview='true'");
      }
    } else if (flags.indexOf('l') >= 0 || flags.indexOf('o') >= 0) {
      out.append(" whenopened='opennavigator'");
      appendAttr(out, "navigator", items.apply("$DefaultNavigator"));
    } else if (flags.indexOf('?') >= 0) {
      out.append(" whenopened='openxpage'");
      String xpage = items.apply("$DefaultClientXPage");
      if (xpage == null) {
        xpage = items.apply("$DefaultXPage");
      }
      appendAttr(out, "xpage", xpage);
    } else {
      out.append(" whenopened='openaboutdocument'");
    }
    if (flags.indexOf('n') >= 0) {
      out.append(" showaboutdocument='never'");
    } else if (flags.indexOf('p') >= 0 && flags.indexOf('F') >= 0) {
      out.append(" showaboutdocument='always'");
    }
    out.append("/>");
    return out.toString();
  }

  static String webLaunch(String flags, Function<String, String> items) {
    StringBuilder out = new StringBuilder("<weblaunch");
    if (flags.indexOf('S') >= 0) {
      out.append(" whenopened='openframeset'");
      appendAttr(out, "frameset", items.apply("$DefaultWebFrameset"));
    } else if (flags.indexOf('!') >= 0) {
      out.append(" whenopened='openxpage'");
      appendAttr(out, "xpage", items.apply("$DefaultXPage"));
    } else if (flags.indexOf('E') >= 0) {
      out.append(" whenopened='openpage'");
      String page = items.apply("$DefaultWebLaunchPage");
      if (page == null) {
        page = items.apply("$DefaultWebPage");
      }
      appendAttr(out, "page", page);
    } else if (flags.indexOf('L') >= 0) {
      out.append(" whenopened='opennavigator'");
      appendAttr(out, "navigator", items.apply("$DefaultWebNavigator"));
    } else {
      return "";
    }
    out.append("/>");
    return out.toString();
  }

  private static String wrapLaunchSettings(String launch) {
    if (launch == null || launch.isBlank()) {
      return "";
    }
    return "<?xml version='1.0' encoding='utf-8'?>"
        + "<database xmlns='http://www.lotus.com/dxl' version='14.5'>"
        + launch
        + "</database>";
  }

  private static void appendAttr(StringBuilder out, String name, String value) {
    if (value == null || value.isBlank()) {
      return;
    }
    out.append(' ').append(name).append("='").append(xmlAttr(value)).append("'");
  }

  private static String xmlAttr(String value) {
    return value.replace("&", "&amp;").replace("'", "&apos;").replace("<", "&lt;");
  }

  private static String itemText(Document doc, String itemName) {
    try {
      List<?> values = doc.getItemValue(itemName);
      if (values != null && !values.isEmpty() && values.get(0) != null) {
        String text = values.get(0).toString().trim();
        return text.isEmpty() ? null : text;
      }
    } catch (Exception ignored) {
      // missing
    }
    return null;
  }

  static Optional<Document> iconNote(Database db) {
    if (db == null) {
      return Optional.empty();
    }
    try {
      int noteId = db.getSpecialNoteId(DocumentClass.ICON);
      if (noteId == 0) {
        return Optional.empty();
      }
      return db.getDocumentById(noteId);
    } catch (Exception ignored) {
      return Optional.empty();
    }
  }
}
