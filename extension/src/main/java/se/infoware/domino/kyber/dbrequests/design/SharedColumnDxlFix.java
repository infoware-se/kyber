package se.infoware.domino.kyber.dbrequests.design;

import com.hcl.domino.data.CollectionColumn;
import com.hcl.domino.data.Database;
import com.hcl.domino.data.Document;
import com.hcl.domino.design.CollectionDesignElement;
import com.hcl.domino.design.DesignElement;
import com.hcl.domino.design.SharedColumn;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domino stores a column whose formula equals {@code itemname} as a field column and then omits
 * {@code <code event='value'>} from DXL. Restore the incoming formula on the live column, and put
 * that formula back on export when the live column still has it.
 */
final class SharedColumnDxlFix {

  private static final Pattern VALUE_CODE =
      Pattern.compile("(?is)<code\\b[^>]*\\bevent=(['\"])value\\1[^>]*>.*?</code\\s*>");
  private static final Pattern FORMULA =
      Pattern.compile("(?is)<formula\\b[^>]*>(.*?)</formula\\s*>");
  private static final Pattern COLUMN = Pattern.compile("(?is)<column\\b[^>]*>.*?</column\\s*>");

  private SharedColumnDxlFix() {}

  static String applyAfterImport(Database db, String type, String name, String dxl) {
    if (name == null || name.isBlank() || dxl == null) {
      return null;
    }
    if (db == null) {
      return null;
    }
    List<String> formulas = incomingFormulas(dxl);
    if (formulas.isEmpty()) {
      return null;
    }
    try {
      Optional<? extends DesignElement> found = find(db, type, name);
      if (found.isEmpty()) {
        return type + " not resolved for column formula repair: " + name;
      }
      boolean changed = writeFormulas(found.get(), type, formulas);
      if (changed) {
        found.get().save();
        Document doc = found.get().getDocument();
        doc.sign();
        doc.save();
      }
      return null;
    } catch (Exception e) {
      String message = e.getMessage() == null ? e.toString() : e.getMessage();
      return type + " column formula repair failed for " + name + ": " + message;
    }
  }

  static String restoreExportedDxl(Database db, String type, String name, String dxl) {
    if (dxl == null || dxl.isBlank() || name == null || name.isBlank()) {
      return dxl;
    }
    if (db == null) {
      return dxl;
    }
    String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
    if (!"sharedcolumn".equals(t) && !"view".equals(t) && !"folder".equals(t)) {
      return dxl;
    }
    try {
      Optional<? extends DesignElement> found = find(db, t, name);
      if (found.isEmpty()) {
        return dxl;
      }
      List<String> formulas = liveFormulas(found.get(), t);
      if (formulas.isEmpty()) {
        return dxl;
      }
      return spliceMissingFormulas(dxl, formulas);
    } catch (Exception ignored) {
      return dxl;
    }
  }

  static String restoreFormulas(String exported, String incoming) {
    if (exported == null || incoming == null) {
      return exported;
    }
    return spliceMissingFormulas(exported, incomingFormulas(incoming));
  }

  static List<String> incomingFormulas(String dxl) {
    List<String> formulas = new ArrayList<>();
    if (dxl == null || dxl.isBlank()) {
      return formulas;
    }
    Matcher columns = COLUMN.matcher(dxl);
    while (columns.find()) {
      formulas.add(formulaText(columns.group()));
    }
    return formulas;
  }

  static boolean hasValueFormula(String dxl) {
    return dxl != null
        && VALUE_CODE.matcher(dxl).find()
        && dxl.toLowerCase(Locale.ROOT).contains("<formula");
  }

  private static boolean writeFormulas(DesignElement element, String type, List<String> formulas) {
    boolean changed = false;
    if ("sharedcolumn".equals(type) && element instanceof SharedColumn shared) {
      CollectionColumn column = shared.getColumn();
      if (column != null && needsFormula(column.getFormula(), formulas.get(0))) {
        column.setFormula(formulas.get(0));
        return true;
      }
      return false;
    }
    if (element instanceof CollectionDesignElement<?> collection) {
      List<CollectionColumn> columns = collection.getColumns();
      int n = Math.min(columns.size(), formulas.size());
      for (int i = 0; i < n; i++) {
        String wanted = formulas.get(i);
        if (wanted == null || wanted.isBlank()) {
          continue;
        }
        CollectionColumn column = columns.get(i);
        if (needsFormula(column.getFormula(), wanted)) {
          column.setFormula(wanted);
          changed = true;
        }
      }
    }
    return changed;
  }

  private static List<String> liveFormulas(DesignElement element, String type) {
    List<String> formulas = new ArrayList<>();
    if ("sharedcolumn".equals(type) && element instanceof SharedColumn shared) {
      CollectionColumn column = shared.getColumn();
      formulas.add(column == null ? "" : nullToEmpty(column.getFormula()));
      return formulas;
    }
    if (element instanceof CollectionDesignElement<?> collection) {
      for (CollectionColumn column : collection.getColumns()) {
        formulas.add(nullToEmpty(column.getFormula()));
      }
    }
    return formulas;
  }

  private static boolean needsFormula(String live, String wanted) {
    if (wanted == null || wanted.isBlank()) {
      return false;
    }
    return live == null || live.isBlank() || !wanted.equals(live.trim());
  }

  static String spliceMissingFormulas(String dxl, List<String> formulas) {
    if (dxl == null || formulas == null || formulas.isEmpty()) {
      return dxl;
    }
    Matcher columns = COLUMN.matcher(dxl);
    StringBuilder out = new StringBuilder(dxl.length() + 64);
    int index = 0;
    boolean changed = false;
    while (columns.find()) {
      String live = columns.group();
      String formula = index < formulas.size() ? formulas.get(index) : "";
      index++;
      if ((formula != null && !formula.isBlank()) && !hasValueFormula(live)) {
        columns.appendReplacement(
            out, Matcher.quoteReplacement(insertValueCode(live, valueCode(formula))));
        changed = true;
      } else {
        columns.appendReplacement(out, Matcher.quoteReplacement(live));
      }
    }
    if (!changed) {
      return dxl;
    }
    columns.appendTail(out);
    return out.toString();
  }

  private static String insertValueCode(String dxl, String formula) {
    Matcher close = Pattern.compile("(?is)</column\\s*>").matcher(dxl);
    if (!close.find()) {
      return dxl;
    }
    return dxl.substring(0, close.start()) + formula + dxl.substring(close.start());
  }

  private static String valueCode(String formula) {
    return "<code event='value'><formula>" + xmlText(formula) + "</formula></code>";
  }

  private static String formulaText(String columnDxl) {
    Matcher code = VALUE_CODE.matcher(columnDxl);
    if (!code.find()) {
      return "";
    }
    Matcher formula = FORMULA.matcher(code.group());
    if (!formula.find()) {
      return "";
    }
    return xmlUnescape(formula.group(1).trim());
  }

  private static String xmlText(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private static String xmlUnescape(String value) {
    return value
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value.trim();
  }

  private static Optional<? extends DesignElement> find(Database db, String type, String name) {
    if ("view".equals(type) || "folder".equals(type)) {
      Optional<? extends DesignElement> view = db.getDesign().getView(name);
      if (view.isEmpty() && "folder".equals(type)) {
        return db.getDesign().getFolder(name);
      }
      return view;
    }
    return db.getDesign().getSharedColumn(name);
  }
}
