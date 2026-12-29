package com.ddicbuilder.adt.model;

import java.util.ArrayList;
import java.util.List;

import com.ddicbuilder.adt.text.ItfLine;

/**
 * One SO10 standard text in one language: object TEXT, a text ID (usually ST), a name and a language.
 * Built from one row of the Texts sheet, or several rows with the same key numbered in the Part column.
 */
public class TextSpec {
    /** Sheet row of the first part. */
    public int row;
    /** All sheet rows this text came from (more than one when the Part column splits it). */
    public final List<Integer> rows = new ArrayList<>();

    public String name = "";
    /** Two-letter ISO code as written in the file (EN, FR, DE...). */
    public String language = "";
    public String textId = "";
    public String title = "";
    /** The text as typed in Excel; parts are joined with a line break. */
    public String text = "";
    /** PLAIN (default): text as you would type it in SO10. ITF: one line per Excel line, written tag|content. */
    public String format = "";
    /** SKIP or OVERWRITE. Empty = Settings. */
    public String ifExists = "";
    public String style = "";
    /** Paragraph format for each line of PLAIN text; empty = Settings, then *. */
    public String paragraph = "";
    /** PARAGRAPH (each Excel line becomes a paragraph, like Enter in SO10) or NEWLINE (/ line feed). */
    public String lineBreak = "";
    /** AUTO (keep &SYMBOL& as SAPscript symbols, escape any other &) or LITERAL (escape every &). */
    public String symbols = "";
    public String transport = "";

    /** Problems found while reading the rows (duplicates, parts). */
    public final List<String> problems = new ArrayList<>();
    public final List<String> notes = new ArrayList<>();

    // ------------------------------------------------ filled by the validator

    /** The ITF lines that will be saved (tag + content), exactly as SAVE_TEXT gets them. */
    public final List<ItfLine> itf = new ArrayList<>();
    /** Effective values after Settings and defaults. */
    public boolean overwrite;
    /** Symbols found and kept as symbols (&VBDKR-VBELN&...). */
    public final List<String> keptSymbols = new ArrayList<>();

    /** NAME (FR) */
    public String label() {
        return name + " (" + language + ")";
    }

    /** Uniqueness key: ID + name + language. */
    public String key() {
        return textId + "|" + name + "|" + language;
    }
}
