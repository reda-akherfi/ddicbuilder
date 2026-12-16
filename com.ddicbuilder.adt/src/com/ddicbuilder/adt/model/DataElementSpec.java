package com.ddicbuilder.adt.model;

/** One row of the DataElements sheet. Typed either by a domain or by a predefined type with length. */
public class DataElementSpec {
    public int row;
    public String name = "";
    public String description = "";
    public String domain = "";
    public String dataType = "";
    public int length;
    public int decimals;
    public String shortLabel = "";
    public String mediumLabel = "";
    public String longLabel = "";
    public String headingLabel = "";
    public String searchHelp = "";
    public String parameterId = "";
    public boolean changeDocument;
    public String packageName = "";
    public String transport = "";
}
