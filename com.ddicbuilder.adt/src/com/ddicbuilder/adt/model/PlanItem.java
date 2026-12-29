package com.ddicbuilder.adt.model;

import java.util.ArrayList;
import java.util.List;

/** One object in the run: what will happen to it, and what did. */
public class PlanItem {
    public enum Kind { DOMAIN, DATA_ELEMENT, TEXT }

    public enum Status {
        /** Ready to create (for a text marked OVERWRITE: ready to replace the existing one). */
        READY,
        /** Has an error in the file; nothing is sent for it. */
        INVALID,
        /** Already exists in SAP; left alone. */
        EXISTS,
        /** Not done because something it needs failed (e.g. its domain). */
        BLOCKED,
        CREATED,
        ACTIVE,
        /** Created but not active. */
        INACTIVE,
        /** SO10 text saved as a new text and read back identical. */
        SAVED,
        /** SO10 text that existed and was replaced, read back identical (the old version is in the backup file). */
        UPDATED,
        FAILED
    }

    public final Kind kind;
    public final DomainSpec domain;
    public final DataElementSpec dataElement;
    public final TextSpec text;
    public Status status = Status.READY;
    public String packageName = "";
    public String transport = "";
    public final List<String> errors = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    public String message = "";
    /** The XML that is (or would be) sent; for texts the ITF lines. */
    public String xml = "";
    public String objectUri = "";
    /** Texts: the text exists in SAP and will be (or was) replaced. */
    public boolean replaces;

    public PlanItem(DomainSpec d) {
        kind = Kind.DOMAIN;
        domain = d;
        dataElement = null;
        text = null;
    }

    public PlanItem(DataElementSpec e) {
        kind = Kind.DATA_ELEMENT;
        domain = null;
        dataElement = e;
        text = null;
    }

    public PlanItem(TextSpec t) {
        kind = Kind.TEXT;
        domain = null;
        dataElement = null;
        text = t;
    }

    public String name() {
        switch (kind) {
            case DOMAIN: return domain.name;
            case DATA_ELEMENT: return dataElement.name;
            default: return text.name;
        }
    }

    /** Name as shown in the table: texts carry their language, ZFI_FOOTER (FR). */
    public String displayName() { return kind == Kind.TEXT ? text.label() : name(); }

    public String description() {
        switch (kind) {
            case DOMAIN: return domain.description;
            case DATA_ELEMENT: return dataElement.description;
            default: return text.title;
        }
    }

    public int row() {
        switch (kind) {
            case DOMAIN: return domain.row;
            case DATA_ELEMENT: return dataElement.row;
            default: return text.row;
        }
    }

    public String typeLabel() {
        switch (kind) {
            case DOMAIN: return "Domain";
            case DATA_ELEMENT: return "Data element";
            default: return "SO10 text";
        }
    }

    /** ADT object type: DOMA/DD or DTEL/DE. */
    public String adtType() { return kind == Kind.DOMAIN ? "DOMA/DD" : kind == Kind.DATA_ELEMENT ? "DTEL/DE" : "TEXT"; }

    public String tadirObject() { return kind == Kind.DOMAIN ? "DOMA" : kind == Kind.DATA_ELEMENT ? "DTEL" : "TEXT"; }

    /** The technical type in one short text: CHAR 10, DEC 13,2, domain ZDOM, ID ST, 12 lines. */
    public String typeSummary() {
        if (kind == Kind.TEXT) {
            int n = text.itf.size();
            return "ID " + text.textId + (n > 0 ? ", " + n + " line" + (n == 1 ? "" : "s") : "")
                    + (replaces ? ", replaces" : "");
        }
        if (kind == Kind.DOMAIN) return type(domain.dataType, domain.length, domain.decimals);
        if (!dataElement.domain.isEmpty()) return "domain " + dataElement.domain;
        return type(dataElement.dataType, dataElement.length, dataElement.decimals);
    }

    private static String type(String t, int len, int dec) {
        if (t.isEmpty()) return "";
        if (len <= 0) return t;
        return t + " " + len + (dec > 0 ? "," + dec : "");
    }

    public String detail() {
        List<String> all = new ArrayList<>(errors);
        all.addAll(warnings);
        if (!message.isEmpty()) all.add(0, message);
        return String.join("  |  ", all);
    }
}
