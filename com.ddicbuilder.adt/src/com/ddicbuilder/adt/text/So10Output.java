package com.ddicbuilder.adt.text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the console answer of the helper class: lines DDICB|kind|key|a|b|c|d, free text as UTF-8 hex.
 * Anything else in the answer (SAP's own console lines, error texts) is kept in {@link #other}.
 */
public final class So10Output {

    /** What happened to one text. */
    public static final class TextResult {
        /** CREATED, UPDATED, EXISTS, NOAUTH, LOCKED, ERROR; empty if the class never reported this text. */
        public String status = "";
        public String message = "";
        /** SAP's one-letter language key, as stored. */
        public String sapLanguage = "";
        public String oldTitle = "";
        public String oldStyle = "";
        public boolean hadBackup;
        /** Backup run: the text was read completely (BD), did not exist (BN), or could not be read (BE). */
        public boolean backupDone;
        public boolean backupMissing;
        public String backupError = "";
        public final List<ItfLine> backup = new ArrayList<>();
        public final List<ItfLine> readBack = new ArrayList<>();
        public String readBackError = "";
        /** OK, ERROR, or empty when no transport was asked for. */
        public String transportStatus = "";
        public String transportText = "";
    }

    /** One text read in export mode. */
    public static final class Exported {
        public String name = "";
        public String id = "";
        public String language = "";
        public String title = "";
        public String style = "";
        public final List<ItfLine> lines = new ArrayList<>();
    }

    public final Map<String, TextResult> results = new LinkedHashMap<>();
    public final Map<String, Exported> exported = new LinkedHashMap<>();
    public String system = "";
    public String client = "";
    public String user = "";
    public boolean started;
    public boolean ended;
    public int exportCount = -1;
    public String exportError = "";
    public final List<String> other = new ArrayList<>();

    public static So10Output parse(String console) {
        So10Output o = new So10Output();
        if (console == null) return o;
        for (String raw : console.split("\r?\n")) {
            String line = raw.trim();
            int at = line.indexOf("DDICB|");
            if (at < 0) {
                if (!line.isEmpty()) o.other.add(line);
                continue;
            }
            String[] f = (line.substring(at) + "|||||||").split("\\|", -1);
            String kind = f[1], key = f[2], a = f[3], b = f[4], c = f[5], d = f[6];
            switch (kind) {
                case "START":
                    o.started = true;
                    o.system = a.trim();
                    o.client = b.trim();
                    o.user = c.trim();
                    break;
                case "END":
                    o.ended = true;
                    break;
                case "R": {
                    TextResult r = o.result(key);
                    r.status = a.trim();
                    if (r.status.equals("CREATED") || r.status.equals("UPDATED")) r.sapLanguage = unhex(b);
                    else r.message = unhex(b);
                    break;
                }
                case "BH": {
                    TextResult r = o.result(key);
                    r.hadBackup = true;
                    r.oldTitle = unhex(a);
                    r.oldStyle = unhex(b);
                    break;
                }
                case "B":
                    o.result(key).backup.add(new ItfLine(tag(unhex(a)), unhex(b)));
                    break;
                case "BD":
                    o.result(key).backupDone = true;
                    break;
                case "BN":
                    o.result(key).backupMissing = true;
                    break;
                case "BE":
                    o.result(key).backupError = unhex(a);
                    break;
                case "V":
                    o.result(key).readBack.add(new ItfLine(tag(unhex(a)), unhex(b)));
                    break;
                case "VE":
                    o.result(key).readBackError = unhex(a);
                    break;
                case "T": {
                    TextResult r = o.result(key);
                    r.transportStatus = a.trim();
                    r.transportText = unhex(b);
                    break;
                }
                case "XH": {
                    Exported e = o.exported.computeIfAbsent(key, k -> new Exported());
                    e.name = unhex(a);
                    e.id = unhex(b);
                    e.language = unhex(c);
                    e.title = unhex(d);
                    break;
                }
                case "XS":
                    o.exported.computeIfAbsent(key, k -> new Exported()).style = unhex(a);
                    break;
                case "XL":
                    o.exported.computeIfAbsent(key, k -> new Exported()).lines.add(new ItfLine(tag(unhex(a)), unhex(b)));
                    break;
                case "XN":
                    try {
                        o.exportCount = Integer.parseInt(a.trim());
                    } catch (NumberFormatException ignored) {
                        o.exportCount = -1;
                    }
                    break;
                case "XE":
                    o.exportError = unhex(a);
                    break;
                default:
                    o.other.add(line);
            }
        }
        return o;
    }

    private TextResult result(String key) {
        return results.computeIfAbsent(key, k -> new TextResult());
    }

    /** An empty tag means a continuation line (blank tag). */
    private static String tag(String t) {
        return t.isEmpty() ? " " : t;
    }

    /** UTF-8 hex (as ABAP writes an xstring into a string) back to text; anything unreadable is returned as is. */
    public static String unhex(String h) {
        String s = h == null ? "" : h.trim();
        if (s.isEmpty()) return "";
        if (s.length() % 2 != 0 || !s.matches("[0-9A-Fa-f]+")) return s;
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return new String(b, StandardCharsets.UTF_8);
    }

    /** First difference between what was sent and what SAP gives back; null if identical (trailing blanks ignored). */
    public static String difference(List<ItfLine> sent, List<ItfLine> back) {
        int n = Math.max(sent.size(), back.size());
        for (int i = 0; i < n; i++) {
            ItfLine s = i < sent.size() ? sent.get(i) : null;
            ItfLine b = i < back.size() ? back.get(i) : null;
            if (s == null) return "SAP has an extra line " + (i + 1) + ": [" + b + "]";
            if (b == null) return "SAP is missing line " + (i + 1) + ": [" + s + "]";
            if (!s.sameAs(b)) return "line " + (i + 1) + " sent [" + s + "] stored [" + b + "]";
        }
        return null;
    }
}
