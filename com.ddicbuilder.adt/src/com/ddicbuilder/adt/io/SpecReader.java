package com.ddicbuilder.adt.io;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.ddicbuilder.adt.model.DataElementSpec;
import com.ddicbuilder.adt.model.DomainSpec;
import com.ddicbuilder.adt.model.TextSpec;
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
        // texts are read after Settings, whatever the sheet order, because their defaults come from there
        Map<String, List<List<String>>> texts = new java.util.LinkedHashMap<>();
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
                case "texts":
                case "text":
                case "so10":
                case "so10texts":
                case "standardtexts":
                    texts.put(e.getKey(), e.getValue());
                    anything = true;
                    break;
                default:
                    // Instructions, notes, lookups...: ignored
            }
        }
        for (Map.Entry<String, List<List<String>>> e : texts.entrySet()) texts(wb, e.getKey(), e.getValue());
        if (!anything) {
            wb.readProblems.add("No sheet named Domains, DataElements or Texts found. Sheets in the file: "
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
                case "textid":
                    if (!val.isEmpty()) wb.textId = val.toUpperCase(Locale.ROOT);
                    break;
                case "textifexists":
                    if (!val.isEmpty()) wb.textIfExists = val.toUpperCase(Locale.ROOT);
                    break;
                case "textformat":
                    if (!val.isEmpty()) wb.textFormat = val.toUpperCase(Locale.ROOT);
                    break;
                case "textlinebreak":
                    if (!val.isEmpty()) wb.textLineBreak = val.toUpperCase(Locale.ROOT);
                    break;
                case "textsymbols":
                    if (!val.isEmpty()) wb.textSymbols = val.toUpperCase(Locale.ROOT);
                    break;
                case "textparagraph":
                    if (!val.isEmpty()) wb.textParagraph = val.toUpperCase(Locale.ROOT);
                    break;
                case "textstyle":
                    wb.textStyle = val.toUpperCase(Locale.ROOT);
                    break;
                case "textlinewidth":
                case "textwidth":
                    if (!val.isEmpty()) {
                        try {
                            wb.textLineWidth = (int) Double.parseDouble(val);
                        } catch (NumberFormatException ex) {
                            wb.readProblems.add("Settings: TextLineWidth \"" + val + "\" is not a number.");
                        }
                    }
                    break;
                case "texttransport":
                    wb.textTransport = val.toUpperCase(Locale.ROOT);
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

    /**
     * One row per text and language. A text too long for one cell (32,767 characters) or easier to write in pieces
     * can use several rows with the same Name, Language and TextID, numbered 1, 2, 3... in the Part column;
     * the parts are joined with a line break. Without Part numbers a repeated key is an error, never silently merged.
     */
    private static void texts(Workbook wb, String sheet, List<List<String>> rows) {
        Header h = header(rows, "name", "textname", "tdname");
        if (h == null) {
            wb.readProblems.add(sheet + ": no header row with a Name column found.");
            return;
        }
        final class Part {
            int row;
            int part;
            TextSpec spec;
        }
        Map<String, List<Part>> byKey = new java.util.LinkedHashMap<>();
        for (int i = h.index + 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            String rawName = h.get(r, "name", "textname", "tdname");
            String name = up(rawName);
            if (name.isEmpty() || name.startsWith("#")) continue;
            TextSpec t = new TextSpec();
            t.row = i + 1;
            t.rows.add(i + 1);
            t.name = name;
            if (!rawName.equals(name)) t.notes.add("Name written in upper case (" + name + "), as SO10 does.");
            t.language = up(h.get(r, "language", "lang", "languagekey", "spras", "tdspras"));
            t.textId = up(h.get(r, "textid", "id", "tdid"));
            if (t.textId.isEmpty()) t.textId = wb.textId;
            t.title = h.get(r, "title", "description", "tdtitle", "shorttext");
            t.text = h.raw(r, "text", "content", "lines", "body");
            t.format = up(h.get(r, "format", "textformat"));
            t.ifExists = up(h.get(r, "ifexists", "existing", "mode"));
            t.style = up(h.get(r, "style", "tdstyle"));
            t.paragraph = up(h.get(r, "paragraph", "paragraphformat", "tag"));
            t.lineBreak = up(h.get(r, "linebreak", "linebreaks", "newline"));
            t.symbols = up(h.get(r, "symbols", "ampersand"));
            t.transport = up(h.get(r, "transport", "transportrequest", "request", "corrnr"));
            Part p = new Part();
            p.row = i + 1;
            p.spec = t;
            String partText = h.get(r, "part", "partno", "sequence");
            if (!partText.isEmpty()) {
                try {
                    double d = Double.parseDouble(partText.replace(',', '.'));
                    if (d != Math.rint(d) || d < 1) throw new NumberFormatException();
                    p.part = (int) d;
                } catch (NumberFormatException ex) {
                    t.problems.add("Part \"" + partText + "\" must be a whole number from 1.");
                }
            }
            byKey.computeIfAbsent(t.key(), k -> new ArrayList<>()).add(p);
        }
        for (List<Part> parts : byKey.values()) {
            if (parts.size() == 1) {
                wb.texts.add(parts.get(0).spec);
                continue;
            }
            TextSpec first = parts.get(0).spec;
            List<String> rowList = new ArrayList<>();
            for (Part p : parts) rowList.add(String.valueOf(p.row));
            boolean numbered = true;
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (Part p : parts) {
                if (p.part <= 0 || !seen.add(p.part)) numbered = false;
            }
            if (!numbered) {
                first.problems.add(first.label() + " (ID " + first.textId + ") appears on rows " + String.join(", ", rowList)
                        + ". To split one text over several rows, number them 1, 2, 3... in the Part column; otherwise "
                        + "remove the duplicates.");
                wb.texts.add(first);
                continue;
            }
            parts.sort((a, b) -> Integer.compare(a.part, b.part));
            TextSpec merged = parts.get(0).spec;
            StringBuilder text = new StringBuilder(merged.text);
            merged.rows.clear();
            for (Part p : parts) merged.rows.add(p.row);
            merged.row = merged.rows.get(0);
            for (int k = 1; k < parts.size(); k++) {
                TextSpec t = parts.get(k).spec;
                text.append('\n').append(t.text);
                if (!t.title.isEmpty() && !t.title.equals(merged.title)
                        || !t.format.isEmpty() && !t.format.equals(merged.format)
                        || !t.ifExists.isEmpty() && !t.ifExists.equals(merged.ifExists)
                        || !t.transport.isEmpty() && !t.transport.equals(merged.transport)) {
                    merged.notes.add("Part " + parts.get(k).part + " (row " + parts.get(k).row + ") has other settings than part "
                            + parts.get(0).part + "; the settings of part " + parts.get(0).part + " are used.");
                }
                merged.problems.addAll(t.problems);
            }
            merged.text = text.toString();
            merged.notes.add("Joined from " + parts.size() + " parts (rows " + String.join(", ", rowList) + ").");
            wb.texts.add(merged);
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

        /** Like get, but the value exactly as in the cell (leading blanks and line breaks matter in texts). */
        String raw(List<String> row, String... names) {
            for (String n : names) {
                Integer c = cols.get(norm(n));
                if (c != null) return c < row.size() ? row.get(c) : "";
            }
            return "";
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
