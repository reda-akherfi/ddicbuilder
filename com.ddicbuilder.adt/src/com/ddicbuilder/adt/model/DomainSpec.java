package com.ddicbuilder.adt.model;

import java.util.ArrayList;
import java.util.List;

/** One row of the Domains sheet (plus its rows on the FixedValues sheet). */
public class DomainSpec {
    public int row;
    public String name = "";
    public String description = "";
    public String dataType = "";
    public int length;
    public int decimals;
    public int outputLength;
    public boolean lowercase;
    public boolean signed;
    public String conversionExit = "";
    public String valueTable = "";
    public String packageName = "";
    public String transport = "";
    public final List<FixedValue> fixedValues = new ArrayList<>();

    public static class FixedValue {
        public int row;
        public String low = "";
        public String high = "";
        public String text = "";
    }
}
