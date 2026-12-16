package com.ddicbuilder.adt.model;

import java.util.ArrayList;
import java.util.List;

/** One object in the run: what will happen to it, and what did. */
public class PlanItem {
    public enum Kind { DOMAIN, DATA_ELEMENT }

    public enum Status {
        /** Ready to create. */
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
        FAILED
    }

    public final Kind kind;
    public final DomainSpec domain;
    public final DataElementSpec dataElement;
    public Status status = Status.READY;
    public String packageName = "";
    public String transport = "";
    public final List<String> errors = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    public String message = "";
    /** The XML that is (or would be) sent. */
    public String xml = "";
    public String objectUri = "";

    public PlanItem(DomainSpec d) {
        kind = Kind.DOMAIN;
        domain = d;
        dataElement = null;
    }

    public PlanItem(DataElementSpec e) {
        kind = Kind.DATA_ELEMENT;
        domain = null;
        dataElement = e;
    }

    public String name() { return kind == Kind.DOMAIN ? domain.name : dataElement.name; }

    public String description() { return kind == Kind.DOMAIN ? domain.description : dataElement.description; }

    public int row() { return kind == Kind.DOMAIN ? domain.row : dataElement.row; }

    public String typeLabel() { return kind == Kind.DOMAIN ? "Domain" : "Data element"; }

    /** ADT object type: DOMA/DD or DTEL/DE. */
    public String adtType() { return kind == Kind.DOMAIN ? "DOMA/DD" : "DTEL/DE"; }

    public String tadirObject() { return kind == Kind.DOMAIN ? "DOMA" : "DTEL"; }

    /** The technical type in one short text: CHAR 10, DEC 13,2, domain ZDOM. */
    public String typeSummary() {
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
