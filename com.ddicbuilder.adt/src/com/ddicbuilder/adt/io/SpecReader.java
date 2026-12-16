package com.ddicbuilder.adt.io;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.ddicbuilder.adt.model.DataElementSpec;
import com.ddicbuilder.adt.model.DomainSpec;
import com.ddicbuilder.adt.model.Workbook;

/**
 * Turns the workbook's sheets into specs. Sheets and columns are found by name (case, spaces and
 * punctuation ignored), so columns may be in any order and extra columns or sheets are ignored.
 * The header row is the first row that contains a "Name" column; rows above it are free text.
 * A row whose name is empty or starts with # is skipped.
 */
public final class SpecReader {
    private SpecReader() {}

    public static Workbook read(File file) throws IOException {
        return read(XlsxReader.read(file));
    }

    public static Workbook read(Map<String, List<List<String>>> sheets) {
        Workbook wb = new Workbook();
        boolean anything = false;
        for (Map.Entry<String, List<List<String>>> e : sheets.entrySet()) {
            String n = norm(e.getKey());
            switch (n) {
                case "settings":
                case "setting":
                    settings(wb, e.getValue());
                    break;
                case "domains":
                case "domain":
                    domains(wb, e.getKey(), e.getValue());
                    anything = true;
                    break;
                case "fixedvalues":
                case "fixedvalue":
                case "domainvalues":
                case "values":
                    fixedValues(wb, e.getKey(), e.getValue());
                    break;
                case "dataelements":
                case "dataelement":
                case "dtel":
                    dataElements(wb, e.getKey(), e.getValue());
                    anything = true;
                    break;
                default:
                    // Instructions, notes, lookups...: ignored
            }
        }
        if (!anything) {
            wb.readProblems.add("No sheet named Domains or DataElements found. Sheets in the file: "
                    + String.join(", ", sheets.keySet()) + ". Start from the template (Template… button).");
        }
        return wb;
    }

    // ------------------------------------------------------------------ sheets

    private static void settings(Workbook wb, List<List<String>> rows) {
        for (List<String> r : rows) {
            if (r.size() < 2) continue;
            String key = norm(r.get(0));
            String val = r.get(1).trim();
            switch (key) {
                case "package":
                case "devclass":
                    wb.packageName = val.toUpperCase(Locale.ROOT);
                    break;
                case "transport":
                case "transportrequest":
                case "request":
                case "corrnr":
                    wb.transport = val.toUpperCase(Locale.ROOT);
                    break;
                case "language":
                case "masterlanguage":
                    if (!val.isEmpty()) wb.language = val.toUpperCase(Locale.ROOT);
                    break;
                case "system":
                case "targetsystem":
                    wb.system = val.toUpperCase(Locale.ROOT).replace(" ", "");
                    break;
                case "ifexists":
                case "existing":
                    if (!val.isEmpty()) wb.ifExists = val.toUpperCase(Locale.ROOT);
                    break;
                default:
                    break;
            }
        }
    }

    private static void domains(Workbook wb, String sheet, List<List<String>> rows) {
        Header h = header(rows, "name", "domain", "domainname", "domname");
        if (h == null) {
            wb.readProblems.add(sheet + ": no header row with a Name column found.");
            return;
        }
        for (int i = h.index + 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            String name = up(h.get(r, "name", "domain", "domainname", "domname"));
            if (name.isEmpty() || name.startsWith("#")) continue;
            DomainSpec d = new DomainSpec();
            d.row = i + 1;
            d.name = name;
            d.description = h.get(r, "description", "shortdescription", "shorttext", "text", "ddtext");
            d.dataType = up(h.get(r, "datatype", "type", "datatyp"));
            d.length = num(wb, sheet, d.row, "Length", h.get(r, "length", "len", "leng", "nooofcharacters", "characters"));
            d.decimals = num(wb, sheet, d.row, "Decimals", h.get(r, "decimals", "decimalplaces", "decim"));
            d.outputLength = num(wb, sheet, d.row, "OutputLength", h.get(r, "outputlength", "outputlen", "outputleng"));
            d.lowercase = bool(h.get(r, "lowercase", "lowercaseletters", "lowercaseallowed"));
            d.signed = bool(h.get(r, "signed", "sign", "signexists", "negativevalues"));
            d.conversionExit = up(h.get(r, "conversionexit", "convexit", "conversionroutine", "convexi"));
            d.valueTable = up(h.get(r, "valuetable", "entitytab"));
            d.packageName = up(h.get(r, "package", "devclass"));
            d.transport = up(h.get(r, "transport", "transportrequest", "request", "corrnr"));
            wb.domains.add(d);
        }
    }

    private static void fixedValues(Workbook wb, String sheet, List<List<String>> rows) {
        Header h = header(rows, "domain", "domainname", "domname");
        if (h == null) {
            wb.readProblems.add(sheet + ": no header row with a Domain column found.");
            return;
        }
        Map<String, DomainSpec> byName = new HashMap<>();
        for (DomainSpec d : wb.domains) byName.putIfAbsent(d.name, d);
        for (int i = h.index + 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            String dom = up(h.get(r, "domain", "domainname", "domname"));
            if (dom.isEmpty() || dom.startsWith("#")) continue;
            DomainSpec.FixedValue v = new DomainSpec.FixedValue();
            v.row = i + 1;
            v.low = h.get(r, "low", "value", "fixedvalue", "lowvalue", "domvaluel");
            v.high = h.get(r, "high", "highvalue", "upperlimit", "domvalueh");
            v.text = h.get(r, "text", "description", "shorttext", "ddtext");
            DomainSpec d = byName.get(dom);
            if (d == null) {
                wb.readProblems.add(sheet + " row " + v.row + ": domain " + dom
                        + " is not on the Domains sheet (fixed values can only be given for domains created here).");
                continue;
            }
            d.fixedValues.add(v);
        }
    }

    private static void dataElements(Workbook wb, String sheet, List<List<String>> rows) {
        Header h = header(rows, "name", "dataelement", "rollname");
        if (h == null) {
            wb.readProblems.add(sheet + ": no header row with a Name column found.");
            return;
        }
        for (int i = h.index + 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            String name = up(h.get(r, "name", "dataelement", "rollname"));
            if (name.isEmpty() || name.startsWith("#")) continue;
            DataElementSpec e = new DataElementSpec();
            e.row = i + 1;
            e.name = name;
            e.description = h.get(r, "description", "shortdescription", "shorttext", "text", "ddtext");
            e.domain = up(h.get(r, "domain", "domname", "domainname"));
            e.dataType = up(h.get(r, "datatype", "type", "predefinedtype", "builtintype"));
            e.length = num(wb, sheet, e.row, "Length", h.get(r, "length", "len", "leng"));
            e.decimals = num(wb, sheet, e.row, "Decimals", h.get(r, "decimals", "decimalplaces"));
            e.shortLabel = h.get(r, "shortlabel", "short", "shortfieldlabel", "scrtext_s", "scrtexts");
            e.mediumLabel = h.get(r, "mediumlabel", "medium", "mediumfieldlabel", "scrtext_m", "scrtextm");
            e.longLabel = h.get(r, "longlabel", "long", "longfieldlabel", "scrtext_l", "scrtextl");
            e.headingLabel = h.get(r, "headinglabel", "heading", "headingfieldlabel", "reptext");
            e.searchHelp = up(h.get(r, "searchhelp", "shlpname"));
            e.parameterId = up(h.get(r, "parameterid", "setgetparameter", "memoryid", "memoryid", "parameter"));
            e.changeDocument = bool(h.get(r, "changedocument", "changedoc", "logflag"));
            e.packageName = up(h.get(r, "package", "devclass"));
            e.transport = up(h.get(r, "transport", "transportrequest", "request", "corrnr"));
            wb.dataElements.add(e);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Column positions of a header row, by normalized name. */
    static final class Header {
        final int index;
        final Map<String, Integer> cols = new HashMap<>();

        Header(int index, List<String> row) {
            this.index = index;
            for (int c = 0; c < row.size(); c++) cols.putIfAbsent(norm(row.get(c)), c);
        }

        /** Value of the first column found under any of the names; "" if none. */
        String get(List<String> row, String... names) {
            for (String n : names) {
                Integer c = cols.get(norm(n));
                if (c != null) return c < row.size() ? row.get(c).trim() : "";
            }
            return "";
        }
    }

    private static Header header(List<List<String>> rows, String... keyNames) {
        for (int i = 0; i < rows.size() && i < 30; i++) {
            List<String> r = rows.get(i);
            for (String cell : r) {
                String n = norm(cell);
                for (String k : keyNames) {
                    if (n.equals(norm(k))) return new Header(i, r);
                }
            }
        }
        return null;
    }

    /** Lower case, letters and digits only: "Output Length" -> "outputlength". */
    static String norm(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(ch)) sb.append(ch);
        }
        return sb.toString();
    }

    private static String up(String s) { return s.trim().toUpperCase(Locale.ROOT); }

    static boolean bool(String s) {
        switch (s.trim().toUpperCase(Locale.ROOT)) {
            case "X":
            case "TRUE":
            case "YES":
            case "Y":
            case "1":
            case "JA":
            case "OUI":
            case "WAHR":
            case "VRAI":
                return true;
            default:
                return false;
        }
    }

    private static int num(Workbook wb, String sheet, int row, String col, String s) {
        String t = s.trim();
        if (t.isEmpty()) return 0;
        try {
            double d = Double.parseDouble(t.replace(',', '.'));
            if (d != Math.rint(d) || d < 0) throw new NumberFormatException();
            return (int) d;
        } catch (NumberFormatException e) {
            wb.readProblems.add(sheet + " row " + row + ": " + col + " \"" + t + "\" is not a whole number.");
            return 0;
        }
    }
}
