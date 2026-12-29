package com.ddicbuilder.adt.model;

import java.util.ArrayList;
import java.util.List;

/** Everything read from one Excel file. */
public class Workbook {
    /** Settings sheet: default package, transport, language, and the system the file is meant for. */
    public String packageName = "";
    public String transport = "";
    public String language = "EN";
    public String system = "";
    /** SKIP (default): objects that already exist are left alone. */
    public String ifExists = "SKIP";

    // SO10 texts: defaults for the Texts sheet (Settings keys Text...)
    public String textId = "ST";
    public String textIfExists = "SKIP";
    public String textFormat = "PLAIN";
    public String textLineBreak = "PARAGRAPH";
    public String textSymbols = "AUTO";
    public String textParagraph = "*";
    public String textStyle = "";
    public int textLineWidth = 72;
    /** Transport for texts; empty = Transport. */
    public String textTransport = "";

    public final List<DomainSpec> domains = new ArrayList<>();
    public final List<DataElementSpec> dataElements = new ArrayList<>();
    public final List<TextSpec> texts = new ArrayList<>();
    /** Problems found while reading (unknown sheet, bad number...): "Sheet row N: text". */
    public final List<String> readProblems = new ArrayList<>();
}
