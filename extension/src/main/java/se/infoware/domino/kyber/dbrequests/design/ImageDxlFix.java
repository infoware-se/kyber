package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.ImageResource;
import com.hcl.domino.dxl.DxlImporter;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Image DXL import drops {@code imagename} and omits {@code $MimeType} when the caller left it out.
 * HTTP then serves PNG bytes as {@code image/jpeg}.
 */
final class ImageDxlFix {

  private static final Pattern ROOT = Pattern.compile("(?is)<imageresource\\b([^>]*)>");
  private static final Pattern IMAGE_NAME = Pattern.compile("(?i)\\bimagename=(['\"])(.*?)\\1");
  private static final Pattern NAME_ATTR = Pattern.compile("(?i)\\bname=(['\"])(.*?)\\1");
  private static final Pattern MIME_ITEM =
      Pattern.compile("(?is)<item\\s+name=(['\"])\\$MimeType\\1");

  private ImageDxlFix() {}

  static String restoreExportedDxl(String dxl, String name) {
    if (dxl == null || dxl.isBlank() || name == null || name.isBlank()) {
      return dxl;
    }
    Matcher root = ROOT.matcher(dxl);
    if (!root.find() || IMAGE_NAME.matcher(root.group(1)).find()) {
      return dxl;
    }
    String quote = root.group(1).contains("\"") && !root.group(1).contains("'") ? "\"" : "'";
    String attrs = root.group(1) + " imagename=" + quote + name.replace(quote, "") + quote;
    return dxl.substring(0, root.start())
        + "<imageresource"
        + attrs
        + ">"
        + dxl.substring(root.end());
  }

  static String prepareIncomingDxl(String dxl) {
    if (dxl == null || dxl.isBlank() || !dxl.toLowerCase(Locale.ROOT).contains("<imageresource")) {
      return dxl;
    }
    String out = ensureImageName(dxl);
    return ensureMimeType(out);
  }

  static String applyAfterImport(DxlImporter importer, Database db, String name, String dxl) {
    if (name == null || name.isBlank()) {
      return null;
    }
    if (db == null) {
      return null;
    }
    try {
      Optional<ImageResource> found = db.getDesign().getImageResource(name);
      if (found.isEmpty()) {
        return "image not resolved for identity repair: " + name;
      }
      Document doc = found.get().getDocument();
      String mime = mimeOf(dxl, name);
      boolean changed = false;
      if (mime != null && !doc.hasItem("$MimeType")) {
        doc.replaceItemValue("$MimeType", mime);
        changed = true;
      }
      String imageName = imageNameOf(dxl, name);
      if (imageName != null && !imageName.isBlank()) {
        doc.replaceItemValue("$ImageName", imageName);
        changed = true;
      }
      if (changed) {
        doc.sign();
        doc.save();
      }
      if (importer != null && imageName != null && !imageName.isBlank()) {
        try {
          restoreImageNameAttribute(importer, db, found.get(), imageName);
        } catch (Exception ignored) {
          // Domino export may still omit imagename; $MimeType and $ImageName stay stamped.
        }
      }
      return null;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      return "image identity repair failed for " + name + ": " + message;
    }
  }

  static String mimeOf(String dxl, String name) {
    if (dxl != null) {
      String lower = dxl.toLowerCase(Locale.ROOT);
      if (lower.contains("<png")) {
        return "image/png";
      }
      if (lower.contains("<gif")) {
        return "image/gif";
      }
      if (lower.contains("<jpeg") || lower.contains("<jpg")) {
        return "image/jpeg";
      }
    }
    String leaf = name == null ? "" : name.toLowerCase(Locale.ROOT);
    if (leaf.endsWith(".png")) {
      return "image/png";
    }
    if (leaf.endsWith(".gif")) {
      return "image/gif";
    }
    if (leaf.endsWith(".jpg") || leaf.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    return null;
  }

  private static String ensureImageName(String dxl) {
    Matcher root = ROOT.matcher(dxl);
    if (!root.find()) {
      return dxl;
    }
    String attrs = root.group(1);
    if (IMAGE_NAME.matcher(attrs).find()) {
      return dxl;
    }
    Matcher name = NAME_ATTR.matcher(attrs);
    if (!name.find()) {
      return dxl;
    }
    String quote = name.group(1);
    String updated = attrs + " imagename=" + quote + name.group(2) + quote;
    return dxl.substring(0, root.start())
        + "<imageresource"
        + updated
        + ">"
        + dxl.substring(root.end());
  }

  private static String ensureMimeType(String dxl) {
    if (dxl == null || MIME_ITEM.matcher(dxl).find()) {
      return dxl;
    }
    String mime = mimeOf(dxl, imageNameOf(dxl, null));
    if (mime == null) {
      Matcher root = ROOT.matcher(dxl);
      if (root.find()) {
        Matcher name = NAME_ATTR.matcher(root.group(1));
        if (name.find()) {
          mime = mimeOf(dxl, name.group(2));
        }
      }
    }
    if (mime == null) {
      return dxl;
    }
    Matcher close = Pattern.compile("(?is)</imageresource\\s*>").matcher(dxl);
    if (!close.find()) {
      return dxl;
    }
    String item = "<item name='$MimeType'><text>" + mime + "</text></item>";
    return dxl.substring(0, close.start()) + item + dxl.substring(close.start());
  }

  private static String imageNameOf(String dxl, String fallback) {
    if (dxl != null) {
      Matcher root = ROOT.matcher(dxl);
      if (root.find()) {
        Matcher imageName = IMAGE_NAME.matcher(root.group(1));
        if (imageName.find() && !imageName.group(2).isBlank()) {
          return imageName.group(2);
        }
        Matcher name = NAME_ATTR.matcher(root.group(1));
        if (name.find() && !name.group(2).isBlank()) {
          return name.group(2);
        }
      }
    }
    return fallback;
  }

  private static void restoreImageNameAttribute(
      DxlImporter importer, Database db, ImageResource image, String imageName) throws Exception {
    String exported = DxlExportOptions.create(db).exportDocument(image.getDocument());
    if (exported == null || IMAGE_NAME.matcher(exported).find()) {
      return;
    }
    Matcher root = ROOT.matcher(exported);
    if (!root.find()) {
      return;
    }
    String attrs = root.group(1) + " imagename='" + imageName.replace("'", "&apos;") + "'";
    String patched =
        exported.substring(0, root.start())
            + "<imageresource"
            + attrs
            + ">"
            + exported.substring(root.end());
    String toImport = DesignUpsert.preserveIdentity(patched, exported);
    DxlDesignPatch.importDesign(importer, toImport, db, DxlDesignPatch.Mode.REPLACE);
    Document doc = image.getDocument();
    doc.replaceItemValue("$ImageName", imageName);
    doc.sign();
    doc.save();
  }
}
