package com.ddicbuilder.adt.text;

import java.io.File;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import com.ddicbuilder.adt.io.XlsxWriter;

/**
 * Reads existing SO10 texts into a workbook in the plug-in's own format: Texts sheet with Format ITF (the lines
 * exactly as stored, so a re-import is lossless) and a readable column next to it. Useful to see how SO10 stores
 * a text, to edit texts in Excel, or to copy them from one client or system to another.
 * Uses the same temporary helper class as saving, in read-only mode.
 */
public final class So10Export {
    private So10Export() {}

    public static final int MAX = 500;

    /** Number of texts written to the file. */
    public static int export(So10Runner.Ops ops, String systemLabel, String pattern, String textId, String language,
            File target, StringBuilder log) throws Exception {
        String runId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String cls = null;
        String console;
        try {
            cls = create(ops);
            log.append("Created helper class ").append(cls).append(" in $TMP.\n");
            ops.writeSource(cls, So10Abap.exportClass(cls, runId, pattern, textId, language, MAX));
            List<String> errors = ops.activate(cls);
            if (!errors.isEmpty()) throw new Exception("The helper class did not activate: " + String.join(" / ", errors));
            console = ops.run(cls);
        } finally {
            if (cls != null) {
                try {
                    ops.deleteClass(cls);
                    log.append("Deleted helper class ").append(cls).append(".\n");
                } catch (Exception e) {
                    log.append("WARNING could not delete helper class ").append(cls).append(" (").append(ops.describe(e))
                            .append("): delete it in Project Explorer > Local Objects ($TMP).\n");
                }
            }
        }
        So10Output o = So10Output.parse(console);
        if (!o.started) throw new Exception("No usable answer: " + String.join(" ", o.other));
        if (!o.exportError.isEmpty()) throw new Exception(o.exportError);

        XlsxWriter w = new XlsxWriter();
        w.sheet("Settings").widths(18, 22, 90)
                .row("Setting", "Value", "Notes")
                .row("System", "", "Exported from " + systemLabel + " (" + o.system + "/" + o.client + "). Fill in the target system before running it.")
                .row("TextIfExists", "SKIP", "SKIP: existing texts are left alone. OVERWRITE: they are replaced (after a backup).")
                .row("TextFormat", "ITF", "The Text column holds SAP's lines as tag|content; Readable is for reading only.")
                .row("TextTransport", "", "Transport for the texts, or empty.");
        XlsxWriter.Sheet t = w.sheet("Texts").widths(32, 10, 40, 90, 8, 10, 8, 70)
                .row("Name", "Language", "Title", "Text", "TextID", "Style", "Format", "Readable (ignored on import)");
        int n = 0;
        for (So10Output.Exported e : o.exported.values()) {
            t.row(e.name, e.language, e.title, ItfConverter.toItfCell(e.lines), e.id, e.style, "ITF", ItfConverter.toPlain(e.lines));
            n++;
        }
        w.write(target);
        if (o.exportCount >= MAX) log.append("Only the first ").append(MAX).append(" texts were exported; narrow the pattern.\n");
        return n;
    }

    private static String create(So10Runner.Ops ops) throws Exception {
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < 6; k++) sb.append(abc.charAt(r.nextInt(abc.length())));
            String name = So10Abap.className(sb.toString());
            try {
                ops.createClass(name, "DDIC Builder: temporary SO10 helper (deleted after the run)");
                return name;
            } catch (Exception e) {
                last = e;
                if (!ops.describe(e).toLowerCase().contains("exist")) break;
            }
        }
        throw new Exception("could not create the helper class in $TMP: " + ops.describe(last), last);
    }
}
