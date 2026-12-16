package com.ddicbuilder.adt.ddic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ddicbuilder.adt.adt.SqlTable;

/**
 * Read-only SQL (ADT SQL console syntax) used before and after creating: what already exists,
 * whether packages and transports are usable, and whether the objects ended up active.
 * Lines are kept short because the console breaks literals on very long lines.
 */
public final class SqlChecks {
    private SqlChecks() {}

    /** Runs one SELECT and returns its rows. */
    public interface Runner {
        SqlTable run(String sql, int maxRows) throws Exception;
    }

    private static final int CHUNK = 60;

    /** Domain name -> versions present in DD01L ("A", "N", "AN"...). */
    public static Map<String, String> domainVersions(Runner r, Collection<String> names) throws Exception {
        return versions(r, "dd01l", "domname", names);
    }

    /** Data element name -> versions present in DD04L. */
    public static Map<String, String> dataElementVersions(Runner r, Collection<String> names) throws Exception {
        return versions(r, "dd04l", "rollname", names);
    }

    private static Map<String, String> versions(Runner r, String table, String key, Collection<String> names) throws Exception {
        Map<String, String> out = new HashMap<>();
        for (List<String> chunk : chunks(names)) {
            String sql = "SELECT " + key + ", as4local\nFROM " + table + "\nWHERE " + key + " IN (\n" + list(chunk) + "\n)";
            SqlTable t = r.run(sql, chunk.size() * 4 + 10);
            for (String[] row : t.rows) {
                String n = t.get(row, key.toUpperCase());
                String v = t.get(row, "AS4LOCAL");
                out.merge(n, v, (a, b) -> a.contains(b) ? a : a + b);
            }
        }
        return out;
    }

    /** "R3TR DOMA ZNAME" -> package, for objects that already have a directory entry. */
    public static Map<String, String> directory(Runner r, Collection<String> names) throws Exception {
        Map<String, String> out = new HashMap<>();
        for (List<String> chunk : chunks(names)) {
            String sql = "SELECT object, obj_name, devclass\nFROM tadir\nWHERE pgmid = 'R3TR'\nAND object IN ( 'DOMA', 'DTEL' )\n"
                    + "AND obj_name IN (\n" + list(chunk) + "\n)";
            SqlTable t = r.run(sql, chunk.size() * 2 + 10);
            for (String[] row : t.rows) {
                out.put(t.get(row, "OBJECT") + " " + t.get(row, "OBJ_NAME"), t.get(row, "DEVCLASS"));
            }
        }
        return out;
    }

    /** Packages that exist (TDEVC). */
    public static List<String> existingPackages(Runner r, Collection<String> packages) throws Exception {
        List<String> out = new ArrayList<>();
        for (List<String> chunk : chunks(packages)) {
            SqlTable t = r.run("SELECT devclass\nFROM tdevc\nWHERE devclass IN (\n" + list(chunk) + "\n)", chunk.size() + 10);
            for (String[] row : t.rows) out.add(t.get(row, "DEVCLASS"));
        }
        return out;
    }

    /** Transport -> {trstatus, trfunction, strkorr, as4user}. */
    public static Map<String, String[]> transports(Runner r, Collection<String> trs) throws Exception {
        Map<String, String[]> out = new HashMap<>();
        for (List<String> chunk : chunks(trs)) {
            SqlTable t = r.run("SELECT trkorr, trstatus, trfunction, strkorr, as4user\nFROM e070\nWHERE trkorr IN (\n"
                    + list(chunk) + "\n)", chunk.size() + 10);
            for (String[] row : t.rows) {
                out.put(t.get(row, "TRKORR"), new String[] { t.get(row, "TRSTATUS"), t.get(row, "TRFUNCTION"),
                        t.get(row, "STRKORR"), t.get(row, "AS4USER") });
            }
        }
        return out;
    }

    static List<List<String>> chunks(Collection<String> names) {
        List<List<String>> out = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (String n : names) {
            if (n == null || n.isEmpty()) continue;
            cur.add(n);
            if (cur.size() == CHUNK) {
                out.add(cur);
                cur = new ArrayList<>();
            }
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    /** 'A', 'B', 'C', four per line. */
    static String list(List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append(i % 4 == 0 ? ",\n" : ", ");
            sb.append('\'').append(names.get(i).replace("'", "''")).append('\'');
        }
        return sb.toString();
    }
}
