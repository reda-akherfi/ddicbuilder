package com.ddicbuilder.adt.adt;

import java.util.ArrayList;
import java.util.List;

/** Result of one SQL console statement. Column names are upper case (DOMNAME). */
public class SqlTable {
    public final List<String> columns = new ArrayList<>();
    public final List<String> columnTexts = new ArrayList<>();
    public final List<String[]> rows = new ArrayList<>();
    public String totalRows = "";

    public int col(String name) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    /** Cell by column name; "" if the column is missing. */
    public String get(String[] row, String column) {
        int i = col(column);
        return i < 0 || i >= row.length ? "" : row[i].trim();
    }
}
