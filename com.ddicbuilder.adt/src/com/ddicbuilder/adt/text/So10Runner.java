package com.ddicbuilder.adt.text;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import com.ddicbuilder.adt.ddic.Builder;
import com.ddicbuilder.adt.ddic.SqlChecks;
import com.ddicbuilder.adt.io.XlsxWriter;
import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.PlanItem.Kind;
import com.ddicbuilder.adt.model.PlanItem.Status;
import com.ddicbuilder.adt.model.TextSpec;

/**
 * Saves the READY SO10 texts: creates the helper class in $TMP, writes and activates its source, runs it, reads its
 * answer, and deletes it again (also after errors). Then checks STXH (and E071 for transports) with SQL, because a
 * run that stops halfway can't report what it already saved.
 *
 * Texts that will be replaced are first written, as SAP had them, to a backup workbook in the logs folder. Running
 * that workbook (it is set to OVERWRITE, format ITF) puts the old versions back.
 */
public final class So10Runner {

    /** The ADT calls, so the run can be tested without SAP. */
    public interface Ops {
        void createClass(String name, String description) throws Exception;

        void writeSource(String name, String source) throws Exception;

        /** SAP's error messages; empty = active. */
        List<String> activate(String name) throws Exception;

        String run(String name) throws Exception;

        void deleteClass(String name) throws Exception;

        String describe(Throwable t);
    }

    /** At most this many texts / lines per helper class run, so one source stays a reasonable size. */
    static final int MAX_TEXTS = 100;
    static final int MAX_LINES = 3000;

    private final Ops ops;
    private final SqlChecks.Runner sql;
    private final Builder.Listener out;
    private final File logDir;
    private final String systemLabel;
    private final int lineSize;
    /** Set after the run: the backup workbook, if texts were replaced. */
    public File backupFile;
    /** Set after the run: the class name, and whether it is gone again. */
    public String className = "";
    public boolean classDeleted = true;

    public So10Runner(Ops ops, SqlChecks.Runner sql, Builder.Listener out, File logDir, String systemLabel, int lineSize) {
        this.ops = ops;
        this.sql = sql;
        this.out = out;
        this.logDir = logDir;
        this.systemLabel = systemLabel;
        this.lineSize = lineSize;
    }

    public void run(List<PlanItem> items, BooleanSupplier cancelled) {
        List<PlanItem> texts = new ArrayList<>();
        for (PlanItem it : items) if (it.kind == Kind.TEXT && it.status == Status.READY) texts.add(it);
        if (texts.isEmpty()) return;

        String runId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        out.log("SO10: saving " + texts.size() + " text(s) through a temporary helper class in $TMP...");

        Map<PlanItem, So10Output.TextResult> answers = new java.util.HashMap<>();
        boolean created = false;
        try {
            className = createHelper();
            created = true;
            classDeleted = false;

            // 1. texts that will be replaced: read and save their current version to disk first
            List<PlanItem> replacing = new ArrayList<>();
            for (PlanItem it : texts) if (it.replaces) replacing.add(it);
            if (!replacing.isEmpty() && !cancelled.getAsBoolean()) backup(replacing, runId);

            // 2. save
            List<PlanItem> toSave = new ArrayList<>();
            for (PlanItem it : texts) if (it.status == Status.READY) toSave.add(it);
            int n = 0;
            for (List<PlanItem> chunk : chunks(toSave)) {
                n++;
                if (cancelled.getAsBoolean()) {
                    for (PlanItem it : chunk) {
                        it.message = "Cancelled before it was sent.";
                        out.changed(it);
                    }
                    continue;
                }
                List<String> keys = keys(chunk, "T" + n + "_");
                List<TextSpec> specs = new ArrayList<>();
                List<String> trs = new ArrayList<>();
                for (PlanItem it : chunk) {
                    specs.add(it.text);
                    trs.add(it.transport);
                }
                So10Output o = execute(So10Abap.saveClass(className, runId + "-" + n, specs, keys, trs, lineSize),
                        runId + "_save" + n, chunk);
                if (o == null) continue;
                for (int i = 0; i < chunk.size(); i++) {
                    PlanItem it = chunk.get(i);
                    So10Output.TextResult r = o.results.get(keys.get(i));
                    apply(it, r);
                    if (r != null) answers.put(it, r);
                }
            }
        } catch (Exception e) {
            String msg = "SO10 run failed: " + ops.describe(e);
            out.log(msg);
            for (PlanItem it : texts) if (it.status == Status.READY) fail(it, msg);
        } finally {
            if (created) deleteHelper();
        }
        verify(texts, answers);
    }

    /**
     * Reads the current version of the texts about to be replaced and writes them to the backup workbook. A text
     * whose backup can't be made is not replaced. A text that no longer exists is simply created.
     */
    private void backup(List<PlanItem> replacing, String runId) throws Exception {
        out.log("SO10: reading the current version of " + replacing.size() + " text(s) that will be replaced (backup)...");
        Map<PlanItem, So10Output.TextResult> saved = new java.util.LinkedHashMap<>();
        int n = 0;
        for (List<PlanItem> chunk : chunks(replacing)) {
            n++;
            List<String> keys = keys(chunk, "B" + n + "_");
            List<TextSpec> specs = new ArrayList<>();
            for (PlanItem it : chunk) specs.add(it.text);
            So10Output o = execute(So10Abap.backupClass(className, runId + "-B" + n, specs, keys), runId + "_backup" + n, chunk);
            if (o == null) continue; // execute marked them FAILED
            for (int i = 0; i < chunk.size(); i++) {
                PlanItem it = chunk.get(i);
                So10Output.TextResult r = o.results.get(keys.get(i));
                if (r != null && r.backupMissing) {
                    it.replaces = false;
                    it.warnings.add("It no longer exists in SAP, so it is created instead of replaced.");
                } else if (r != null && r.backupDone && r.hadBackup) {
                    saved.put(it, r);
                } else {
                    fail(it, "Its current version could not be read for the backup"
                            + (r != null && !r.backupError.isEmpty() ? " (" + r.backupError + ")" : "") + ", so it was NOT replaced.");
                }
            }
        }
        if (saved.isEmpty()) return;
        if (!writeBackup(saved)) {
            for (PlanItem it : saved.keySet()) fail(it, "The backup workbook could not be written, so it was NOT replaced.");
        }
    }

    /** Writes the source, activates, runs; null (and the chunk marked FAILED) if any of that fails. */
    private So10Output execute(String source, String fileTag, List<PlanItem> chunk) throws Exception {
        File sourceFile = writeFile(fileTag + "_helper.abap", source);
        ops.writeSource(className, source);
        List<String> errors = ops.activate(className);
        if (!errors.isEmpty()) {
            String msg = "The helper class did not activate, so nothing was changed: " + String.join(" / ", errors)
                    + (sourceFile != null ? " (source: " + sourceFile.getAbsolutePath() + ")" : "");
            out.log("SO10: " + msg);
            for (PlanItem it : chunk) fail(it, msg);
            return null;
        }
        String console;
        try {
            console = ops.run(className);
        } catch (Exception e) {
            String msg = "The helper class stopped with an error: " + ops.describe(e)
                    + ". Texts it saved before stopping are found by the check that follows.";
            out.log("SO10: " + msg);
            for (PlanItem it : chunk) fail(it, msg);
            return null;
        }
        writeFile(fileTag + "_answer.txt", console);
        So10Output o = So10Output.parse(console);
        if (!o.started) {
            String msg = "The helper class gave no usable answer: " + (o.other.isEmpty() ? "(empty)" : String.join(" ", o.other));
            out.log("SO10: " + msg);
            for (PlanItem it : chunk) fail(it, msg);
            return null;
        }
        if (!systemLabel.isEmpty() && !o.system.isEmpty() && !systemLabel.startsWith(o.system)) {
            out.log("SO10: WARNING the helper class ran on " + o.system + "/" + o.client + ", not on " + systemLabel + ".");
        }
        if (!o.ended) out.log("SO10: the answer ends early; texts without a result are checked afterwards.");
        return o;
    }

    private static List<String> keys(List<PlanItem> chunk, String prefix) {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < chunk.size(); i++) keys.add(prefix + (i + 1));
        return keys;
    }

    // ------------------------------------------------------------------ helper class

    private String createHelper() throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            String name = So10Abap.className(suffix());
            try {
                ops.createClass(name, "DDIC Builder: temporary SO10 helper (deleted after the run)");
                out.log("SO10: created helper class " + name + " in $TMP.");
                return name;
            } catch (Exception e) {
                last = e;
                String d = ops.describe(e).toLowerCase();
                if (!d.contains("exist")) break;
            }
        }
        throw new Exception("could not create the helper class in $TMP: " + ops.describe(last)
                + " (developer authorization for $TMP is needed)", last);
    }

    private void deleteHelper() {
        try {
            ops.deleteClass(className);
            classDeleted = true;
            out.log("SO10: deleted helper class " + className + ".");
        } catch (Exception e) {
            classDeleted = false;
            out.log("SO10: WARNING could not delete helper class " + className + " (" + ops.describe(e)
                    + "). Delete it in Eclipse: Project Explorer > Local Objects ($TMP) > Source Code Library > Classes.");
        }
    }

    private static String suffix() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    static List<List<PlanItem>> chunks(List<PlanItem> texts) {
        List<List<PlanItem>> out = new ArrayList<>();
        List<PlanItem> cur = new ArrayList<>();
        int lines = 0;
        for (PlanItem it : texts) {
            int n = it.text.itf.size();
            if (!cur.isEmpty() && (cur.size() >= MAX_TEXTS || lines + n > MAX_LINES)) {
                out.add(cur);
                cur = new ArrayList<>();
                lines = 0;
            }
            cur.add(it);
            lines += n;
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    // ------------------------------------------------------------------ results

    private void apply(PlanItem it, So10Output.TextResult r) {
        if (r == null || r.status.isEmpty()) {
            fail(it, "No result was reported for this text (the run stopped early?). See the check below.");
            return;
        }
        switch (r.status) {
            case "CREATED":
            case "UPDATED": {
                it.status = r.status.equals("CREATED") ? Status.SAVED : Status.UPDATED;
                String diff = r.readBackError.isEmpty() ? So10Output.difference(it.text.itf, r.readBack) : null;
                StringBuilder m = new StringBuilder(r.status.equals("CREATED") ? "Saved as a new text" : "Replaced (old version in the backup workbook)");
                if (!r.readBackError.isEmpty()) {
                    m.append("; it could not be read back to compare (").append(r.readBackError).append(")");
                } else if (diff != null) {
                    m.append("; BUT SAP stores it differently: ").append(diff);
                    it.warnings.add("Read back differs from what was sent: " + diff);
                } else {
                    m.append(", read back identical (").append(r.readBack.size()).append(" lines)");
                }
                if (r.transportStatus.equals("OK")) {
                    String task = r.transportText.length() >= 10 ? r.transportText.substring(0, 10) : r.transportText;
                    String note = r.transportText.length() > 10 ? r.transportText.substring(10) : "";
                    m.append("; on transport ").append(it.transport)
                            .append(task.isEmpty() || task.equals(it.transport) ? "" : " (task " + task + ")").append(note);
                } else if (r.transportStatus.equals("ERROR")) {
                    m.append("; NOT on the transport: ").append(r.transportText);
                    it.warnings.add("Saved, but not added to the transport: " + r.transportText);
                }
                it.message = m.append('.').toString();
                out.log("SO10 " + r.status.toLowerCase() + " " + it.text.label() + (diff != null ? " (differs!)" : ""));
                out.event(r.status.toLowerCase(), it, it.message);
                break;
            }
            case "EXISTS":
                it.status = Status.EXISTS;
                it.message = "Exists in SAP (created since the check?); left unchanged.";
                out.event("exists", it, it.message);
                break;
            case "NOAUTH":
            case "LOCKED":
            case "ERROR":
            default:
                fail(it, r.message.isEmpty() ? r.status : r.message);
        }
        out.changed(it);
    }

    private void fail(PlanItem it, String msg) {
        it.status = Status.FAILED;
        it.message = msg;
        out.changed(it);
        out.event("text-failed", it, msg);
    }

    /** STXH (and E071) after the run: the truth, also for texts whose result got lost. */
    private void verify(List<PlanItem> texts, Map<PlanItem, So10Output.TextResult> answers) {
        Set<String> names = new LinkedHashSet<>();
        for (PlanItem it : texts) names.add(it.text.name);
        try {
            Map<String, String[]> heads = TextChecks.headers(sql, names);
            String today = LocalDateTime.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            Set<String> objNames = new LinkedHashSet<>();
            for (PlanItem it : texts) {
                String[] h = heads.get(it.text.key());
                So10Output.TextResult r = answers.get(it);
                if (r != null && !r.sapLanguage.isEmpty()) {
                    objNames.add("TEXT," + it.text.name + "," + it.text.textId + "," + r.sapLanguage);
                }
                if (it.status == Status.FAILED && h != null && h[1].replace("-", "").equals(today)) {
                    it.status = it.replaces ? Status.UPDATED : Status.SAVED;
                    it.message = "Saved (STXH shows a change today by " + h[0] + "), but its result was not reported: "
                            + "check it in SO10. " + it.message;
                    out.changed(it);
                } else if ((it.status == Status.SAVED || it.status == Status.UPDATED) && h == null) {
                    it.status = Status.FAILED;
                    it.message = "Reported as saved, but STXH has no such text. " + it.message;
                    out.changed(it);
                } else if (h != null && !h[3].isEmpty() && (it.status == Status.SAVED || it.status == Status.UPDATED)) {
                    try {
                        int stored = Integer.parseInt(h[3].trim());
                        if (stored != it.text.itf.size()) {
                            it.warnings.add("STXH counts " + stored + " lines, " + it.text.itf.size() + " were sent.");
                            out.changed(it);
                        }
                    } catch (NumberFormatException ignored) {
                        // no count
                    }
                }
            }
            if (!objNames.isEmpty()) {
                Map<String, String> onTr = TextChecks.transportEntries(sql, objNames);
                for (PlanItem it : texts) {
                    So10Output.TextResult r = answers.get(it);
                    if (r == null || !"OK".equals(r.transportStatus)) continue;
                    String key = "TEXT," + it.text.name + "," + it.text.textId + "," + r.sapLanguage;
                    if (!onTr.containsKey(key)) {
                        it.warnings.add("E071 shows no entry R3TR TEXT " + key + "; add it to the transport by hand (SE09).");
                        out.changed(it);
                    }
                }
            }
            out.log("SO10: verified in STXH.");
        } catch (Exception e) {
            out.log("SO10: could not verify in STXH: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ files

    private File writeFile(String name, String content) {
        try {
            // runId_save1_helper.abap -> runId_ACA-900_SO10_save1_helper.abap
            int cut = name.indexOf('_');
            File f = new File(logDir, name.substring(0, cut) + "_" + systemLabel.replaceAll("[^A-Za-z0-9]+", "-")
                    + "_SO10" + name.substring(cut));
            Files.writeString(f.toPath(), content, StandardCharsets.UTF_8);
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    /** The texts as they were, set to OVERWRITE and format ITF: running this workbook restores them. */
    private boolean writeBackup(Map<PlanItem, So10Output.TextResult> saved) {
        try {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            File f = new File(logDir, stamp + "_" + systemLabel.replaceAll("[^A-Za-z0-9]+", "-") + "_SO10_backup.xlsx");
            XlsxWriter w = new XlsxWriter();
            w.sheet("Settings").widths(18, 22, 90)
                    .row("Setting", "Value", "Notes")
                    .row("System", systemLabel, "Backup of SO10 texts taken by DDIC Builder just before it replaced them.")
                    .row("TextIfExists", "OVERWRITE", "Running this workbook in DDIC Builder puts these versions back.")
                    .row("TextFormat", "ITF", "Lines exactly as SAP stored them: tag|content. Do not edit unless you know ITF.");
            XlsxWriter.Sheet t = w.sheet("Texts").widths(32, 10, 40, 100, 8, 10, 8)
                    .row("Name", "Language", "Title", "Text", "TextID", "Style", "Format");
            for (Map.Entry<PlanItem, So10Output.TextResult> e : saved.entrySet()) {
                PlanItem it = e.getKey();
                So10Output.TextResult r = e.getValue();
                t.row(it.text.name, it.text.language, r.oldTitle, ItfConverter.toItfCell(r.backup), it.text.textId, r.oldStyle, "ITF");
            }
            w.write(f);
            backupFile = f;
            out.log("SO10: backup of " + saved.size() + " text(s) before replacing them: " + f.getAbsolutePath());
            return true;
        } catch (Exception e) {
            out.log("SO10: could not write the backup workbook: " + e.getMessage());
            return false;
        }
    }
}
