package com.ddicbuilder.adt.text;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the text of an Excel cell into the ITF lines SO10 would store for it, and back.
 *
 * What SO10 itself does, and so what this class does (sources: SAP Help "Structure TLINE", TDFORMAT documentation,
 * SAP KBAs 2014034 and 2863636):
 * <ul>
 * <li>Each paragraph starts with a tag, by default "*". Pressing Enter in SO10 starts a new "*" paragraph; here each
 *     line of the cell (Alt+Enter in Excel) does the same. With LineBreak NEWLINE the following lines get "/" instead.</li>
 * <li>A paragraph longer than the line width (72, the editor maximum) continues on lines with a blank tag. SAPscript
 *     joins those with one blank, so the break is made at a blank, and that blank is not stored.</li>
 * <li>A word longer than a line (a long URL) continues on a line with tag "=", which SAPscript appends with no blank.</li>
 * <li>Characters SAPscript would interpret are masked the way the editor masks them: &amp; as &lt;(&gt;&amp;&lt;)&gt;,
 *     &lt; as &lt;(&gt;&lt;&lt;)&gt;, and two or more commas (a tab in SAPscript) as &lt;(&gt;,,&lt;)&gt;. With Symbols AUTO,
 *     a well-formed symbol such as &amp;VBDKR-VBELN&amp; is kept as a symbol; with LITERAL every &amp; is masked.</li>
 * <li>Masked sequences and symbols are never split over two lines.</li>
 * </ul>
 * Format ITF takes each cell line as "tag|content" and stores it unchanged, for commands (/: INCLUDE ...),
 * character formats (&lt;B&gt;...&lt;/&gt;) or exact copies of existing texts.
 */
public final class ItfConverter {
    private ItfConverter() {}

    public static final int DEFAULT_WIDTH = 72;
    public static final int MAX_LINE = 132;

    /** &NAME&, &NAME-FIELD&, &NAME+3(5)&, &NAME(Z)&: SAPscript symbols. Names start with a letter, no blanks. */
    private static final Pattern SYMBOL = Pattern.compile("&[A-Za-z][A-Za-z0-9_\\-]*(\\+[0-9]+)?(\\([A-Za-z0-9.,*]*\\))?&");
    /** Tags SAPscript defines, plus paragraph formats of a style (one or two characters, starting with a letter). */
    private static final Pattern TAG = Pattern.compile("^(\\*|/|=|/=|\\(|/\\(|/:|/\\*|/E| |[A-Z][A-Z0-9]?)$");
    public static final Pattern PARAGRAPH = Pattern.compile("^(\\*|[A-Z][A-Z0-9]?)$");

    public static final class Options {
        public boolean itf;
        public String paragraph = "*";
        public boolean newLine;
        public boolean literalSymbols;
        public int width = DEFAULT_WIDTH;
    }

    public static final class Result {
        public final List<ItfLine> lines = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();
        public final Set<String> warnings = new LinkedHashSet<>();
        public final Set<String> symbols = new LinkedHashSet<>();
    }

    // ---------------------------------------------------------------- Excel text -> ITF

    public static Result convert(String raw, Options o) {
        Result r = new Result();
        String text = normalize(raw, r);
        List<String> lines = splitLines(text);
        // leading and trailing empty lines are almost always accidents in Excel
        int a = 0, b = lines.size();
        while (a < b && lines.get(a).isEmpty()) a++;
        while (b > a && lines.get(b - 1).isEmpty()) b--;
        if (a > 0 || b < lines.size()) r.warnings.add("Empty lines at the start or end of the text were removed.");
        lines = lines.subList(a, b);
        if (lines.isEmpty()) {
            r.errors.add("The text is empty. (SAVE_TEXT with no lines would delete the text in SAP, so this is refused.)");
            return r;
        }
        if (o.itf) itf(lines, o, r);
        else plain(lines, o, r);
        if (r.lines.isEmpty() && r.errors.isEmpty()) r.errors.add("The text has no lines to save.");
        return r;
    }

    private static void plain(List<String> lines, Options o, Result r) {
        int width = Math.max(20, Math.min(MAX_LINE, o.width));
        boolean first = true;
        for (String line : lines) {
            String tag = first || !o.newLine ? o.paragraph : "/";
            first = false;
            Escaped e = escape(line, o.literalSymbols, r);
            wrap(e, tag, width, r);
        }
    }

    private static void itf(List<String> lines, Options o, Result r) {
        int n = 0;
        for (String line : lines) {
            n++;
            if (line.isEmpty()) {
                r.warnings.add("ITF format: empty lines are ignored; write \"*|\" for an empty paragraph.");
                continue;
            }
            int bar = line.indexOf('|');
            if (bar < 0 || bar > 2) {
                r.errors.add("ITF format, line " + n + ": write each line as tag|content, e.g. \"*|Dear customer\" or "
                        + "\"/:|INCLUDE ZTEXT OBJECT TEXT ID ST\" (got \"" + shorten(line) + "\").");
                continue;
            }
            String tag = line.substring(0, bar);
            String content = line.substring(bar + 1);
            if (tag.isEmpty()) tag = " ";
            if (!TAG.matcher(tag).matches()) {
                r.errors.add("ITF format, line " + n + ": \"" + tag + "\" is not a tag (*, /, =, /=, /:, /*, (, /(, blank, "
                        + "or a paragraph format such as AS).");
                continue;
            }
            if (content.length() > MAX_LINE) {
                r.errors.add("ITF format, line " + n + " is " + content.length() + " characters long; SAP stores at most "
                        + MAX_LINE + " per line. Split it (continue with a line tagged blank or =).");
                continue;
            }
            if (r.lines.isEmpty() && (tag.equals(" ") || tag.equals("="))) {
                r.warnings.add("ITF format: the first line continues a paragraph that does not exist; use * instead.");
            }
            Matcher m = SYMBOL.matcher(content);
            while (m.find()) r.symbols.add(m.group());
            r.lines.add(new ItfLine(tag, content));
        }
    }

    // ---------------------------------------------------------------- cleanup

    /** Line breaks to \n, invisible and unsupported characters out, tabs to blanks. Problems are recorded in r. */
    static String normalize(String raw, Result r) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        boolean nbsp = false, tab = false, invisible = false, control = false, astral = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r') {
                if (i + 1 < raw.length() && raw.charAt(i + 1) == '\n') i++;
                sb.append('\n');
            } else if (c == '\n' || c == '\u2028' || c == '\u2029' || c == '\u000B') {
                sb.append('\n');
            } else if (c == '\t') {
                tab = true;
                sb.append(' ');
            } else if (c == '\u00A0' || c == '\u2007' || c == '\u202F') {
                nbsp = true;
                sb.append(' ');
            } else if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF' || c == '\u00AD' || c == '\u2060') {
                invisible = true;
            } else if (Character.isHighSurrogate(c) || Character.isLowSurrogate(c)) {
                astral = true;
            } else if (c < 0x20 || (c >= 0x7F && c <= 0x9F)) {
                control = true;
            } else {
                sb.append(c);
            }
        }
        if (tab) r.warnings.add("Tab characters were replaced by blanks (in SAPscript a tab needs tab stops in the style).");
        if (nbsp) r.warnings.add("Non-breaking spaces (often from copy-paste) were replaced by normal blanks.");
        if (invisible) r.warnings.add("Invisible characters (zero-width space, soft hyphen, byte order mark) were removed.");
        if (control) r.warnings.add("Control characters were removed.");
        if (astral) r.errors.add("The text contains characters SAPscript cannot store or print (emoji or rare symbols). Remove them.");
        // trailing blanks of each line are lost in SAP anyway (CHAR field)
        StringBuilder out = new StringBuilder(sb.length());
        for (String l : splitLines(sb.toString())) {
            if (out.length() > 0) out.append('\n');
            out.append(ItfLine.rtrim(l));
        }
        return out.toString();
    }

    private static List<String> splitLines(String s) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == '\n') {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- masking

    /** The escaped text of one paragraph, with where it may be broken. */
    static final class Escaped {
        final StringBuilder text = new StringBuilder();
        /** blank[i]: text[i] is a blank between words (a place to break at). */
        final List<Boolean> blank = new ArrayList<>();
        /** cut[i]: a hard break before text[i] does not split a masked sequence or symbol. */
        final List<Boolean> cut = new ArrayList<>();

        void add(String s, boolean atomic, boolean isBlank) {
            for (int i = 0; i < s.length(); i++) {
                text.append(s.charAt(i));
                blank.add(isBlank);
                cut.add(!atomic || i == 0);
            }
        }

        int length() { return text.length(); }
    }

    static Escaped escape(String line, boolean literalSymbols, Result r) {
        Escaped e = new Escaped();
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '&') {
                if (!literalSymbols) {
                    Matcher m = SYMBOL.matcher(line);
                    if (m.find(i) && m.start() == i) {
                        e.add(m.group(), true, false);
                        r.symbols.add(m.group());
                        i = m.end();
                        continue;
                    }
                }
                e.add("<(>&<)>", true, false);
                i++;
            } else if (c == '<') {
                e.add("<(><<)>", true, false);
                i++;
            } else if (c == ',' && i + 1 < line.length() && line.charAt(i + 1) == ',') {
                int j = i;
                while (j < line.length() && line.charAt(j) == ',') j++;
                e.add("<(>" + line.substring(i, j) + "<)>", true, false);
                i = j;
            } else if (c == ' ') {
                e.add(" ", false, true);
                i++;
            } else {
                e.add(String.valueOf(c), false, false);
                i++;
            }
        }
        return e;
    }

    /** Splits one paragraph into lines of at most width characters, the way the SO10 editor does. */
    static void wrap(Escaped e, String firstTag, int width, Result r) {
        String s = e.text.toString();
        int len = s.length();
        String tag = firstTag;
        int start = 0;
        while (len - start > width) {
            int p = -1;
            for (int i = start + width; i > start; i--) {
                if (i < len && e.blank.get(i)) {
                    p = i;
                    break;
                }
            }
            if (p > start) {
                String piece = ItfLine.rtrim(s.substring(start, p));
                if (piece.length() < p - start) r.warnings.add("Several blanks in a row at a line break are kept as one.");
                r.lines.add(new ItfLine(tag, piece));
                tag = " ";
                start = p + 1;
                while (start < len && s.charAt(start) == ' ') {
                    start++;
                    r.warnings.add("Several blanks in a row at a line break are kept as one.");
                }
            } else {
                int q = start + width;
                while (q > start + 1 && !e.cut.get(q)) q--;
                if (q <= start + 1) q = start + width; // cannot happen: no masked sequence is that long
                r.lines.add(new ItfLine(tag, s.substring(start, q)));
                tag = "=";
                start = q;
                r.warnings.add("A word longer than one line was continued with \"=\" (joined with no blank).");
            }
        }
        r.lines.add(new ItfLine(tag, s.substring(start)));
    }

    // ---------------------------------------------------------------- ITF -> readable text

    /** What a reader sees: masks removed, continuation lines joined, one line per paragraph or line feed. */
    public static String toPlain(List<ItfLine> lines) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (ItfLine l : lines) {
            String t = l.normTag();
            String c = unmask(l.content);
            if (t.isEmpty()) {
                sb.append(' ').append(c);
            } else if (t.equals("=")) {
                sb.append(c);
            } else if (t.equals("/*")) {
                continue; // comment
            } else if (t.equals("/:")) {
                if (!first) sb.append('\n');
                sb.append("[command: ").append(l.content.trim()).append(']');
            } else {
                if (!first) sb.append('\n');
                sb.append(c);
            }
            first = false;
        }
        return sb.toString();
    }

    public static String unmask(String s) {
        return s.replace("<(>&<)>", "&").replace("<(><<)>", "<").replaceAll("<\\(>(,{2,})<\\)>", "$1");
    }

    /** Lines as tag|content, one per line: the ITF format column, for exports and backups. */
    public static String toItfCell(List<ItfLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (ItfLine l : lines) {
            if (sb.length() > 0) sb.append('\n');
            String t = l.normTag();
            sb.append(t.isEmpty() ? " " : t).append('|').append(l.normContent());
        }
        return sb.toString();
    }

    private static String shorten(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }
}
