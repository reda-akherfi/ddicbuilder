package com.ddicbuilder.adt.text;

import java.util.List;
import java.util.regex.Pattern;

import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.PlanItem.Status;
import com.ddicbuilder.adt.model.TextSpec;
import com.ddicbuilder.adt.model.Workbook;

/**
 * File checks for SO10 texts, before anything is sent: names, languages, options, and the conversion to ITF.
 * What only SAP can answer (does the language, text ID, style, transport exist; is there already such a text)
 * is checked by SQL in the Check step.
 */
public final class TextValidator {
    private TextValidator() {}

    /** Letters, digits and _ - / . only: safe in SO10, in INCLUDE commands and in the transport key TEXT,name,ID,L. */
    private static final Pattern NAME = Pattern.compile("^[A-Z0-9_/.\\-]+$");
    private static final Pattern TEXT_ID = Pattern.compile("^[A-Z0-9]{1,4}$");
    private static final Pattern STYLE = Pattern.compile("^[A-Z0-9_]{1,8}$");
    private static final Pattern TRANSPORT = Pattern.compile("^[A-Z0-9]{3}K\\d{6}$");

    public static void check(Workbook wb, List<PlanItem> items, List<String> fileProblems) {
        int width = wb.textLineWidth;
        if (width < 20 || width > ItfConverter.MAX_LINE) {
            fileProblems.add("Settings: TextLineWidth must be between 20 and " + ItfConverter.MAX_LINE
                    + " (SO10 uses 72); got " + width + ".");
            width = ItfConverter.DEFAULT_WIDTH;
        }
        String widthNote = width > ItfConverter.DEFAULT_WIDTH ? "TextLineWidth " + width + " is wider than the SO10 editor "
                + "(72). SAP accepts it, but SO10 reformats such lines the next time someone edits the text." : null;
        checkSetting(fileProblems, "TextIfExists", wb.textIfExists, "SKIP", "OVERWRITE");
        checkSetting(fileProblems, "TextFormat", wb.textFormat, "PLAIN", "ITF");
        checkSetting(fileProblems, "TextLineBreak", wb.textLineBreak, "PARAGRAPH", "NEWLINE");
        checkSetting(fileProblems, "TextSymbols", wb.textSymbols, "AUTO", "LITERAL");
        if (!ItfConverter.PARAGRAPH.matcher(wb.textParagraph).matches()) {
            fileProblems.add("Settings: TextParagraph \"" + wb.textParagraph + "\" must be * or a paragraph format of one or two letters/digits.");
        }

        for (TextSpec t : wb.texts) {
            PlanItem it = new PlanItem(t);
            items.add(it);
            it.errors.addAll(t.problems);
            it.warnings.addAll(t.notes);
            if (widthNote != null) it.warnings.add(widthNote);

            // ---- key
            if (t.name.length() > 70) it.errors.add("Name is " + t.name.length() + " characters long; SO10 allows 70.");
            if (!NAME.matcher(t.name).matches()) {
                it.errors.add("Name may contain only A-Z, 0-9 and _ - / . (no blanks or commas: the name is part of the "
                        + "transport key TEXT,name,ID,language).");
            } else if (!t.name.startsWith("Z") && !t.name.startsWith("Y") && !t.name.startsWith("/")) {
                it.warnings.add("Name is not in the customer namespace (Z*, Y* or /namespace/). SAP's own standard texts "
                        + "could be overwritten with OVERWRITE.");
            }
            if (t.language.isEmpty()) {
                it.errors.add("Language is required: the two-letter ISO code (EN, FR, DE, ES, IT...).");
            } else if (t.language.length() == 1) {
                it.errors.add("Language \"" + t.language + "\" looks like SAP's one-letter key. Write the two-letter ISO "
                        + "code instead (EN, FR, DE...); the conversion is done in SAP.");
            } else if (!t.language.matches("[A-Z]{2}")) {
                it.errors.add("Language \"" + t.language + "\" must be a two-letter ISO code (EN, FR, DE...).");
            }
            if (!TEXT_ID.matcher(t.textId).matches()) {
                it.errors.add("TextID \"" + t.textId + "\" is not valid (ST for standard texts).");
            }
            if (t.title.length() > 70) it.errors.add("Title is " + t.title.length() + " characters long; at most 70 fit.");
            if (t.title.isEmpty()) it.warnings.add("No title: SO10's text search by title will not find it.");

            // ---- options
            String format = pick(t.format, wb.textFormat);
            String ifExists = pick(t.ifExists, wb.textIfExists);
            String lineBreak = pick(t.lineBreak, wb.textLineBreak);
            String symbols = pick(t.symbols, wb.textSymbols);
            String paragraph = pick(t.paragraph, wb.textParagraph);
            String style = t.style.isEmpty() ? wb.textStyle : t.style;
            t.style = style;
            if (!format.equals("PLAIN") && !format.equals("ITF")) it.errors.add("Format \"" + format + "\" must be PLAIN or ITF.");
            if (!ifExists.equals("SKIP") && !ifExists.equals("OVERWRITE")) it.errors.add("IfExists \"" + ifExists + "\" must be SKIP or OVERWRITE.");
            if (!lineBreak.equals("PARAGRAPH") && !lineBreak.equals("NEWLINE")) it.errors.add("LineBreak \"" + lineBreak + "\" must be PARAGRAPH or NEWLINE.");
            if (!symbols.equals("AUTO") && !symbols.equals("LITERAL")) it.errors.add("Symbols \"" + symbols + "\" must be AUTO or LITERAL.");
            if (!ItfConverter.PARAGRAPH.matcher(paragraph).matches()) {
                it.errors.add("Paragraph \"" + paragraph + "\" must be * or a paragraph format of the style (one or two characters).");
            } else if (!paragraph.equals("*") && style.isEmpty()) {
                it.warnings.add("Paragraph " + paragraph + " is used without a Style: SAPscript only knows it from a style "
                        + "and prints the text with the default paragraph instead.");
            }
            if (!style.isEmpty() && !STYLE.matcher(style).matches()) it.errors.add("Style \"" + style + "\" is not a valid style name (max 8).");
            t.overwrite = ifExists.equals("OVERWRITE");

            // ---- transport: the row, then TextTransport, then Transport of the Settings sheet
            String tr = !t.transport.isEmpty() ? t.transport : !wb.textTransport.isEmpty() ? wb.textTransport : wb.transport;
            if (!tr.isEmpty() && !TRANSPORT.matcher(tr).matches()) {
                it.errors.add("Transport \"" + tr + "\" does not look like a transport number (e.g. ACAK900123).");
            }
            it.transport = TRANSPORT.matcher(tr).matches() ? tr : "";
            it.packageName = "";
            if (it.transport.isEmpty()) {
                it.warnings.add("No transport: the text stays in this client (SO10 never records texts on a transport).");
            }

            // ---- the text itself
            ItfConverter.Options o = new ItfConverter.Options();
            o.itf = format.equals("ITF");
            o.paragraph = paragraph;
            o.newLine = lineBreak.equals("NEWLINE");
            o.literalSymbols = symbols.equals("LITERAL");
            o.width = width;
            ItfConverter.Result r = ItfConverter.convert(t.text, o);
            it.errors.addAll(r.errors);
            it.warnings.addAll(r.warnings);
            t.itf.clear();
            t.itf.addAll(r.lines);
            t.keptSymbols.clear();
            t.keptSymbols.addAll(r.symbols);
            if (!r.symbols.isEmpty()) {
                it.warnings.add("Kept as SAPscript symbols: " + String.join(" ", r.symbols) + ". They are replaced when the "
                        + "text is printed; in an Adobe form each one must exist in the form context, or printing fails. "
                        + (o.itf ? "" : "Set Symbols to LITERAL to print them exactly as typed."));
            }
            it.objectUri = "TEXT," + t.name + "," + t.textId + "," + t.language;
            it.xml = preview(t);
            it.status = it.errors.isEmpty() ? Status.READY : Status.INVALID;
        }
    }

    /** What the detail window shows: the ITF lines that will be saved, and how they read. */
    public static String preview(TextSpec t) {
        StringBuilder sb = new StringBuilder();
        sb.append("Lines as SO10 stores them (tag|content):\n");
        int n = 0;
        for (ItfLine l : t.itf) sb.append(String.format("%4d  ", ++n)).append(l).append('\n');
        sb.append("\nHow it reads (masks removed, continuation lines joined):\n");
        sb.append(ItfConverter.toPlain(t.itf));
        return sb.toString();
    }

    private static String pick(String row, String setting) {
        return row == null || row.isEmpty() ? setting : row;
    }

    private static void checkSetting(List<String> problems, String key, String value, String... allowed) {
        for (String a : allowed) if (a.equals(value)) return;
        problems.add("Settings: " + key + " \"" + value + "\" must be " + String.join(" or ", allowed) + ".");
    }
}
