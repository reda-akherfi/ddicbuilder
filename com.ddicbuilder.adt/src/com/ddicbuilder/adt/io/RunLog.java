package com.ddicbuilder.adt.io;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.ddicbuilder.adt.model.PlanItem;

/**
 * One JSON object per line, appended as the run goes, so a crash still leaves a readable record:
 * %USERPROFILE%\DDICBuilder\logs\20261216_101500_ACA-900.jsonl (override the folder with -Dddicbuilder.home=...).
 */
public final class RunLog implements AutoCloseable {
    private final File file;
    private final BufferedWriter w;

    public RunLog(String systemLabel) throws IOException {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        file = new File(logsDir(), stamp + "_" + systemLabel.replaceAll("[^A-Za-z0-9]+", "-") + ".jsonl");
        w = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    public static File home() {
        String override = System.getProperty("ddicbuilder.home");
        File dir = override != null && !override.isBlank() ? new File(override)
                : new File(System.getProperty("user.home"), "DDICBuilder");
        dir.mkdirs();
        return dir;
    }

    public static File logsDir() {
        File d = new File(home(), "logs");
        d.mkdirs();
        return d;
    }

    public File file() { return file; }

    public synchronized void write(String event, PlanItem it, String detail) {
        StringBuilder sb = new StringBuilder("{\"time\":").append(q(LocalDateTime.now().toString()))
                .append(",\"event\":").append(q(event));
        if (it != null) {
            sb.append(",\"type\":").append(q(it.tadirObject()))
                    .append(",\"name\":").append(q(it.name()))
                    .append(it.kind == PlanItem.Kind.TEXT ? ",\"language\":" + q(it.text.language) + ",\"textId\":" + q(it.text.textId) : "")
                    .append(",\"row\":").append(it.row())
                    .append(",\"package\":").append(q(it.packageName))
                    .append(",\"transport\":").append(q(it.transport))
                    .append(",\"status\":").append(q(it.status.name()));
        }
        if (detail != null) sb.append(",\"detail\":").append(q(detail));
        sb.append('}');
        try {
            w.write(sb.toString());
            w.newLine();
            w.flush();
        } catch (IOException ignored) {
            // the log is a convenience; the run goes on
        }
    }

    static String q(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    @Override
    public synchronized void close() {
        try {
            w.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
