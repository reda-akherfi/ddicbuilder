package com.ddicbuilder.adt.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ddicbuilder.adt.adt.SqlTable;
import com.ddicbuilder.adt.ddic.Builder;
import com.ddicbuilder.adt.ddic.SqlChecks;
import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.PlanItem.Kind;
import com.ddicbuilder.adt.model.PlanItem.Status;
import com.ddicbuilder.adt.model.TextSpec;

/**
 * The Check step for SO10 texts: read-only SQL, nothing is created in SAP.
 * <ul>
 * <li>T002: is the ISO language known (LAISO)?</li>
 * <li>TTXID: is the text ID defined for object TEXT?</li>
 * <li>STXH (object STYLE): does the style exist?</li>
 * <li>STXH joined with T002: does the text exist already, in which language, changed by whom and when?</li>
 * <li>E070: does the transport exist and is it still modifiable?</li>
 * </ul>
 * Language keys in STXH are SAP's one-letter keys; joining T002 gives the ISO code, so nothing depends on how the
 * SQL console displays language fields.
 */
public final class TextChecks {
    private TextChecks() {}

    private static final int CHUNK = 50;

    public static void check(List<PlanItem> items, SqlChecks.Runner sql, Builder.Listener out) throws Exception {
        List<PlanItem> texts = new ArrayList<>();
        for (PlanItem it : items) if (it.kind == Kind.TEXT) texts.add(it);
        if (texts.isEmpty()) return;

        Set<String> languages = new LinkedHashSet<>();
        Set<String> ids = new LinkedHashSet<>();
        Set<String> styles = new LinkedHashSet<>();
        Set<String> names = new LinkedHashSet<>();
        Set<String> transports = new LinkedHashSet<>();
        for (PlanItem it : texts) {
            TextSpec t = it.text;
            if (t.language.matches("[A-Z]{2}")) languages.add(t.language);
            if (!t.textId.isEmpty()) ids.add(t.textId);
            if (!t.style.isEmpty()) styles.add(t.style);
            if (!t.name.isEmpty() && t.name.length() <= 70) names.add(t.name);
            if (!it.transport.isEmpty()) transports.add(it.transport);
        }
        out.log("Checking " + texts.size() + " SO10 text(s): " + languages.size() + " language(s), " + ids.size()
                + " text ID(s), " + styles.size() + " style(s), " + transports.size() + " transport(s)...");

        Set<String> knownLanguages = new LinkedHashSet<>();
        for (List<String> c : chunks(languages)) {
            SqlTable t = sql.run("SELECT laiso, spras\nFROM t002\nWHERE laiso IN (\n" + list(c) + "\n)", c.size() + 10);
            for (String[] r : t.rows) knownLanguages.add(t.get(r, "LAISO").toUpperCase());
        }
        Set<String> knownIds = new LinkedHashSet<>();
        for (List<String> c : chunks(ids)) {
            SqlTable t = sql.run("SELECT tdid\nFROM ttxid\nWHERE tdobject = 'TEXT'\nAND tdid IN (\n" + list(c) + "\n)", c.size() + 10);
            for (String[] r : t.rows) knownIds.add(t.get(r, "TDID").toUpperCase());
        }
        Set<String> knownStyles = new LinkedHashSet<>();
        for (List<String> c : chunks(styles)) {
            SqlTable t = sql.run("SELECT DISTINCT tdname\nFROM stxh\nWHERE tdobject = 'STYLE'\nAND tdname IN (\n" + list(c) + "\n)",
                    c.size() * 20 + 10);
            for (String[] r : t.rows) knownStyles.add(t.get(r, "TDNAME").toUpperCase());
        }
        // ID|NAME|ISO -> who/when
        Map<String, String[]> existing = new HashMap<>();
        for (List<String> c : chunks(names)) {
            SqlTable t = textHeaders(sql, "h~tdtitle, h~tdluser, h~tdldate", c);
            for (String[] r : t.rows) {
                String key = t.get(r, "TDID").toUpperCase() + "|" + t.get(r, "TDNAME") + "|" + t.get(r, "LAISO").toUpperCase();
                existing.put(key, new String[] { t.get(r, "TDLUSER"), t.get(r, "TDLDATE"), t.get(r, "TDTITLE"), t.get(r, "TDTXTLINES") });
            }
        }
        Map<String, String[]> trs = SqlChecks.transports(sql, transports);

        for (PlanItem it : texts) {
            if (it.status == Status.INVALID) continue;
            TextSpec t = it.text;
            if (!knownLanguages.contains(t.language)) {
                it.errors.add("Language " + t.language + " is not defined in this system (table T002).");
            }
            if (!knownIds.contains(t.textId)) {
                it.errors.add("Text ID " + t.textId + " is not defined for object TEXT in this system (table TTXID). "
                        + "Standard texts normally use ST.");
            }
            if (!t.style.isEmpty() && !knownStyles.contains(t.style)) {
                it.warnings.add("Style " + t.style + " was not found (SE72). SAP stores the name anyway, but the text "
                        + "will print with the default formats.");
            }
            if (!it.transport.isEmpty()) {
                String[] tr = trs.get(it.transport);
                if (tr == null) {
                    it.errors.add("Transport " + it.transport + " does not exist in this system.");
                } else if (!"D".equals(tr[0]) && !"L".equals(tr[0])) {
                    it.errors.add("Transport " + it.transport + " is not modifiable (status " + tr[0] + ", probably released).");
                } else if (!"K".equals(tr[1]) && !"W".equals(tr[1]) && !"S".equals(tr[1]) && !"Q".equals(tr[1]) && !"X".equals(tr[1])) {
                    it.warnings.add("Transport " + it.transport + " has type " + tr[1] + "; texts normally go on a workbench (K) "
                            + "or customizing (W) request.");
                }
            }
            if (!it.errors.isEmpty()) {
                it.status = Status.INVALID;
                continue;
            }
            String[] ex = existing.get(t.key());
            it.replaces = false;
            if (ex == null) {
                it.message = "New text: will be created.";
            } else if (t.overwrite) {
                it.replaces = true;
                it.message = "Exists (last changed by " + ex[0] + " on " + date(ex[1]) + (ex[3].isEmpty() ? "" : ", " + ex[3].replaceFirst("^0+(?=.)", "") + " lines") + "): will be "
                        + "REPLACED. The current version is saved to a backup workbook first.";
            } else {
                it.status = Status.EXISTS;
                it.message = "Already exists (last changed by " + ex[0] + " on " + date(ex[1]) + "); left unchanged. "
                        + "Set IfExists to OVERWRITE to replace it.";
            }
        }
    }

    /** STXH lines of these texts after a run: ID|NAME|ISO -> {user, date, time, lines}. */
    public static Map<String, String[]> headers(SqlChecks.Runner sql, Set<String> names) throws Exception {
        Map<String, String[]> out = new HashMap<>();
        for (List<String> c : chunks(names)) {
            SqlTable t = textHeaders(sql, "h~tdluser, h~tdldate, h~tdltime", c);
            for (String[] r : t.rows) {
                String key = t.get(r, "TDID").toUpperCase() + "|" + t.get(r, "TDNAME") + "|" + t.get(r, "LAISO").toUpperCase();
                out.put(key, new String[] { t.get(r, "TDLUSER"), t.get(r, "TDLDATE"), t.get(r, "TDLTIME"), t.get(r, "TDTXTLINES") });
            }
        }
        return out;
    }

    /** E071 entries R3TR TEXT with these object names -> task numbers. */
    public static Map<String, String> transportEntries(SqlChecks.Runner sql, Set<String> objNames) throws Exception {
        Map<String, String> out = new HashMap<>();
        for (List<String> c : chunks(objNames)) {
            SqlTable t = sql.run("SELECT trkorr, obj_name\nFROM e071\nWHERE pgmid = 'R3TR'\nAND object = 'TEXT'\nAND obj_name IN (\n"
                    + list(c) + "\n)", c.size() * 10 + 10);
            for (String[] r : t.rows) out.merge(t.get(r, "OBJ_NAME"), t.get(r, "TRKORR"), (a, b) -> a + ", " + b);
        }
        return out;
    }

    /** STXH headers with ISO language; with the line count TDTXTLINES if the system has that column. */
    private static SqlTable textHeaders(SqlChecks.Runner sql, String fields, List<String> names) throws Exception {
        String from = "\nFROM stxh AS h\nINNER JOIN t002 AS l\nON l~spras = h~tdspras\nWHERE h~tdobject = 'TEXT'\n"
                + "AND h~tdname IN (\n" + list(names) + "\n)";
        int rows = names.size() * 60 + 10;
        try {
            return sql.run("SELECT h~tdname, h~tdid, l~laiso,\n" + fields + ", h~tdtxtlines" + from, rows);
        } catch (Exception e) {
            return sql.run("SELECT h~tdname, h~tdid, l~laiso,\n" + fields + from, rows);
        }
    }

    static String date(String yyyymmdd) {
        String d = yyyymmdd.replace("-", "");
        return d.length() == 8 && d.matches("\\d{8}") ? d.substring(6) + "." + d.substring(4, 6) + "." + d.substring(0, 4) : yyyymmdd;
    }

    private static List<List<String>> chunks(Set<String> values) {
        List<List<String>> out = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (String v : values) {
            cur.add(v);
            if (cur.size() == CHUNK) {
                out.add(cur);
                cur = new ArrayList<>();
            }
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    /** 'A', 'B', two per line: names can be 70 long and the SQL console breaks lines of more than 255. */
    private static String list(List<String> v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.size(); i++) {
            if (i > 0) sb.append(i % 2 == 0 ? ",\n" : ", ");
            sb.append('\'').append(v.get(i).replace("'", "''")).append('\'');
        }
        return sb.toString();
    }
}
