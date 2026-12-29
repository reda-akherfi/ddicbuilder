package com.ddicbuilder.adt.text;

/**
 * One line of a SAPscript text in ITF format, as stored in STXL and passed to SAVE_TEXT (structure TLINE):
 * a tag of up to two characters (TDFORMAT) and up to 132 characters of content (TDLINE).
 */
public final class ItfLine {
    /** Tag: "*" default paragraph, " " continues the line before (joined with a blank), "=" continues it with no blank,
     *  "/" new line, "/:" command, "/*" comment, or a paragraph format of the style (e.g. "AS"). */
    public final String tag;
    public final String content;

    public ItfLine(String tag, String content) {
        this.tag = tag == null ? "" : tag;
        this.content = content == null ? "" : content;
    }

    /** Tag as SAP compares it: trailing blanks don't count, so "* " equals "*" and " " equals "". */
    public String normTag() {
        return rtrim(tag);
    }

    /** Content as SAP keeps it: a CHAR field, so trailing blanks are lost. */
    public String normContent() {
        return rtrim(content);
    }

    public boolean sameAs(ItfLine o) {
        return o != null && normTag().equals(o.normTag()) && normContent().equals(o.normContent());
    }

    /** Readable form for previews and logs: "* |text". */
    @Override
    public String toString() {
        String t = tag.isEmpty() ? " " : tag;
        return (t.length() == 1 ? t + " " : t) + "|" + content;
    }

    public static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') e--;
        return s.substring(0, e);
    }
}
