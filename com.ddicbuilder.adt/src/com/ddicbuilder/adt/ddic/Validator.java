package com.ddicbuilder.adt.ddic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.ddicbuilder.adt.model.DataElementSpec;
import com.ddicbuilder.adt.model.DomainSpec;
import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.PlanItem.Status;
import com.ddicbuilder.adt.model.Workbook;

/**
 * Checks the file before anything is sent to SAP, fills in what SE11 would fill in itself
 * (fixed lengths, output lengths) and builds the XML for every valid object.
 * SAP checks everything again when it creates and activates; this only catches the usual mistakes early.
 */
public final class Validator {
    private Validator() {}

    private static final Pattern NAME = Pattern.compile("^(/[A-Z0-9_]{1,10}/)?[A-Z][A-Z0-9_]*$");
    private static final Pattern TRANSPORT = Pattern.compile("^[A-Z0-9]{3}K\\d{6}$");
    private static final Pattern PACKAGE = Pattern.compile("^(\\$[A-Z0-9_]{0,29}|(/[A-Z0-9_]{1,10}/)?[A-Z][A-Z0-9_]{0,29})$");

    /** Types whose length SAP fixes; the value used when the file leaves it empty. */
    private static final Map<String, Integer> FIXED = new HashMap<>();
    /** Variable-length types and their maximum length. */
    private static final Map<String, Integer> MAX = new HashMap<>();
    static {
        FIXED.put("DATS", 8);
        FIXED.put("TIMS", 6);
        FIXED.put("DATN", 8);
        FIXED.put("TIMN", 6);
        FIXED.put("INT1", 3);
        FIXED.put("INT2", 5);
        FIXED.put("INT4", 10);
        FIXED.put("INT8", 19);
        FIXED.put("FLTP", 16);
        FIXED.put("CLNT", 3);
        FIXED.put("LANG", 1);
        FIXED.put("CUKY", 5);
        FIXED.put("ACCP", 6);
        FIXED.put("PREC", 2);
        FIXED.put("STRING", 0);
        FIXED.put("RAWSTRING", 0);
        FIXED.put("UTCLONG", 27);
        FIXED.put("D16N", 16);
        FIXED.put("D34N", 34);
        FIXED.put("DF16_DEC", 16);
        FIXED.put("DF34_DEC", 31);
        FIXED.put("DF16_RAW", 16);
        FIXED.put("DF34_RAW", 34);
        MAX.put("CHAR", 30000);
        MAX.put("NUMC", 255);
        MAX.put("DEC", 31);
        MAX.put("CURR", 31);
        MAX.put("QUAN", 31);
        MAX.put("UNIT", 3);
        MAX.put("RAW", 32000);
        MAX.put("LCHR", 32000);
        MAX.put("LRAW", 32000);
        MAX.put("SSTRING", 1333);
    }
    private static final Set<String> WITH_DECIMALS = Set.of("DEC", "CURR", "QUAN", "FLTP", "DF16_DEC", "DF34_DEC");
    private static final Set<String> WITH_SIGN = Set.of("DEC", "CURR", "QUAN", "INT1", "INT2", "INT4", "INT8", "FLTP",
            "DF16_DEC", "DF34_DEC", "D16N", "D34N");
    private static final Set<String> TEXT_LIKE = Set.of("CHAR", "SSTRING", "STRING", "LCHR");

    public static final class Result {
        public final List<PlanItem> items = new ArrayList<>();
        /** Domains the data elements use that are not on the Domains sheet: they must exist in SAP. */
        public final Set<String> externalDomains = new LinkedHashSet<>();
        public final List<String> fileProblems = new ArrayList<>();

        public int count(Status s) {
            int n = 0;
            for (PlanItem i : items) if (i.status == s) n++;
            return n;
        }

        public int count(Status s, PlanItem.Kind kind) {
            int n = 0;
            for (PlanItem i : items) if (i.status == s && i.kind == kind) n++;
            return n;
        }
    }

    public static Result check(Workbook wb) {
        Result res = new Result();
        res.fileProblems.addAll(wb.readProblems);
        String lang = wb.language.trim().toUpperCase(Locale.ROOT);
        if (!lang.matches("[A-Z]{2}")) {
            res.fileProblems.add("Settings: Language \"" + wb.language + "\" must be a two-letter ISO code such as EN, DE or FR.");
            lang = "EN";
        }
        if (!wb.ifExists.equals("SKIP")) {
            res.fileProblems.add("Settings: IfExists \"" + wb.ifExists + "\" is not supported yet; existing objects are always skipped.");
        }

        Map<String, PlanItem> domainItems = new HashMap<>();
        for (DomainSpec d : wb.domains) {
            PlanItem it = new PlanItem(d);
            res.items.add(it);
            checkName(it, d.name, domainItems.containsKey(d.name));
            domainItems.putIfAbsent(d.name, it);
            checkDescription(it, d.description);
            checkPackage(it, wb, d.packageName, d.transport);
            checkDomainType(it, d);
            checkFixedValues(it, d);
            if (d.conversionExit.length() > 5) it.errors.add("Conversion exit " + d.conversionExit + " is longer than 5 characters (give the routine name, e.g. ALPHA).");
            if (d.valueTable.length() > 30) it.errors.add("Value table name is longer than 30 characters.");
            finish(it, () -> DdicXml.domain(d, it.packageName, langOf(wb)), DdicXml.domainUri(d.name));
        }

        Set<String> seen = new HashSet<>();
        for (DataElementSpec e : wb.dataElements) {
            PlanItem it = new PlanItem(e);
            res.items.add(it);
            checkName(it, e.name, !seen.add(e.name));
            checkDescription(it, e.description);
            checkPackage(it, wb, e.packageName, e.transport);
            boolean hasDomain = !e.domain.isEmpty();
            boolean hasType = !e.dataType.isEmpty();
            if (hasDomain == hasType) {
                it.errors.add(hasDomain ? "Give either a Domain or a DataType, not both."
                        : "Give a Domain, or a predefined DataType (with Length where the type needs one).");
            } else if (hasDomain) {
                if (e.domain.length() > 30 || !NAME.matcher(e.domain).matches()) {
                    it.errors.add("Domain \"" + e.domain + "\" is not a valid name.");
                } else if (!domainItems.containsKey(e.domain)) {
                    res.externalDomains.add(e.domain);
                }
                if (e.length > 0 || e.decimals > 0) it.warnings.add("Length/Decimals ignored: the type comes from the domain.");
            } else {
                int[] ld = checkType(it, e.dataType, e.length, e.decimals, "DataType");
                e.length = ld[0];
                e.decimals = ld[1];
            }
            checkLabel(it, "ShortLabel", e.shortLabel, 10);
            checkLabel(it, "MediumLabel", e.mediumLabel, 20);
            checkLabel(it, "LongLabel", e.longLabel, 40);
            checkLabel(it, "HeadingLabel", e.headingLabel, 55);
            if (e.shortLabel.isEmpty() && e.mediumLabel.isEmpty() && e.longLabel.isEmpty() && e.headingLabel.isEmpty()) {
                it.warnings.add("No field labels: screens and ALV columns will show no text.");
            }
            if (e.searchHelp.length() > 30) it.errors.add("Search help name is longer than 30 characters.");
            if (e.parameterId.length() > 20) it.errors.add("Parameter ID is longer than 20 characters.");
            finish(it, () -> DdicXml.dataElement(e, it.packageName, langOf(wb)), DdicXml.dataElementUri(e.name));
        }

        // a data element whose domain is on the sheet but invalid cannot be created either
        for (PlanItem it : res.items) {
            if (it.kind != PlanItem.Kind.DATA_ELEMENT || it.status != Status.READY) continue;
            PlanItem dom = domainItems.get(it.dataElement.domain);
            if (dom != null && dom.status == Status.INVALID) {
                it.status = Status.BLOCKED;
                it.message = "Its domain " + dom.name() + " has errors (row " + dom.row() + ").";
            }
        }
        if (!wb.texts.isEmpty()) com.ddicbuilder.adt.text.TextValidator.check(wb, res.items, res.fileProblems);
        if (wb.domains.isEmpty() && wb.dataElements.isEmpty() && wb.texts.isEmpty() && res.fileProblems.isEmpty()) {
            res.fileProblems.add("The file contains no domains, data elements or texts.");
        }
        return res;
    }

    private static String langOf(Workbook wb) {
        String l = wb.language.trim().toUpperCase(Locale.ROOT);
        return l.matches("[A-Z]{2}") ? l : "EN";
    }

    private static void finish(PlanItem it, java.util.function.Supplier<String> xml, String uri) {
        it.objectUri = uri;
        if (!it.errors.isEmpty()) {
            it.status = Status.INVALID;
            return;
        }
        it.xml = xml.get();
    }

    private static void checkName(PlanItem it, String name, boolean duplicate) {
        if (name.length() > 30) it.errors.add("Name is " + name.length() + " characters long; at most 30 are allowed.");
        if (!NAME.matcher(name).matches()) {
            it.errors.add("Name may contain only A-Z, 0-9 and _ and must start with a letter (or a /namespace/).");
        } else if (!name.startsWith("Z") && !name.startsWith("Y") && !name.startsWith("/")) {
            it.errors.add("Name is not in the customer namespace: it must start with Z, Y or your /namespace/.");
        }
        if (duplicate) it.errors.add("Name appears more than once on the sheet.");
    }

    private static void checkDescription(PlanItem it, String text) {
        if (text.isEmpty()) it.errors.add("Description is required.");
        else if (text.length() > 60) it.errors.add("Description is " + text.length() + " characters long; at most 60 fit.");
    }

    private static void checkPackage(PlanItem it, Workbook wb, String rowPkg, String rowTr) {
        String pkg = rowPkg.isEmpty() ? wb.packageName : rowPkg;
        String tr = rowTr.isEmpty() ? wb.transport : rowTr;
        it.packageName = pkg;
        if (pkg.isEmpty()) {
            it.errors.add("No package: fill Package on the Settings sheet or in the row ($TMP for local objects).");
            return;
        }
        if (!PACKAGE.matcher(pkg).matches()) it.errors.add("Package \"" + pkg + "\" is not a valid package name.");
        if (pkg.startsWith("$")) {
            if (!tr.isEmpty()) it.warnings.add("Local package " + pkg + ": the transport " + tr + " is not used.");
            it.transport = "";
        } else if (tr.isEmpty()) {
            it.errors.add("Package " + pkg + " is transportable: give a Transport (Settings sheet or row).");
        } else if (!TRANSPORT.matcher(tr).matches()) {
            it.errors.add("Transport \"" + tr + "\" does not look like a transport number (e.g. ACAK900123).");
        } else {
            it.transport = tr;
        }
    }

    private static void checkDomainType(PlanItem it, DomainSpec d) {
        if (d.dataType.isEmpty()) {
            it.errors.add("DataType is required (CHAR, NUMC, DEC, DATS, INT4...).");
            return;
        }
        int[] ld = checkType(it, d.dataType, d.length, d.decimals, "DataType");
        d.length = ld[0];
        d.decimals = ld[1];
        if (d.lowercase && !TEXT_LIKE.contains(d.dataType)) it.warnings.add("Lowercase has no effect for " + d.dataType + ".");
        if (d.signed && !WITH_SIGN.contains(d.dataType)) {
            it.errors.add("Signed is only possible for numeric types (DEC, CURR, QUAN, INT*, FLTP), not " + d.dataType + ".");
        }
        if (d.outputLength <= 0) {
            d.outputLength = defaultOutputLength(d);
        } else if (d.length > 0 && d.outputLength < minOutputLength(d)) {
            it.warnings.add("OutputLength " + d.outputLength + " is shorter than SE11 would use (" + defaultOutputLength(d)
                    + "); SAP may refuse to activate.");
        }
    }

    /** Validates a predefined type with length/decimals; returns the (possibly filled-in) length and decimals. */
    private static int[] checkType(PlanItem it, String type, int len, int dec, String col) {
        Integer fixed = FIXED.get(type);
        Integer max = MAX.get(type);
        if (fixed == null && max == null) {
            it.errors.add(col + " \"" + type + "\" is not a dictionary type this tool knows (CHAR, NUMC, DEC, CURR, QUAN, "
                    + "DATS, TIMS, INT1/2/4/8, FLTP, CUKY, UNIT, LANG, CLNT, RAW, STRING, SSTRING, RAWSTRING...).");
            return new int[] { len, dec };
        }
        if (fixed != null) {
            if (len > 0 && len != fixed && fixed > 0) {
                it.warnings.add(type + " always has length " + fixed + "; " + len + " replaced.");
            }
            len = fixed;
        } else {
            if (len <= 0) it.errors.add("Length is required for " + type + ".");
            else if (len > max) it.errors.add("Length " + len + " is too long for " + type + " (at most " + max + ").");
            if (type.equals("UNIT") && len > 0 && len < 2) it.errors.add("UNIT needs length 2 or 3.");
        }
        if (dec > 0) {
            if (!WITH_DECIMALS.contains(type)) {
                it.errors.add("Decimals are only possible for DEC, CURR, QUAN and FLTP, not " + type + ".");
            } else if ((type.equals("DEC") || type.equals("CURR") || type.equals("QUAN")) && (dec > 14 || dec > len)) {
                it.errors.add(dec + " decimals do not fit: at most 14, and no more than the length (" + len + ").");
            }
        }
        return new int[] { len, dec };
    }

    /** What SE11 proposes: digits plus thousands separators, decimal point and sign for packed numbers. */
    static int defaultOutputLength(DomainSpec d) {
        switch (d.dataType) {
            case "DEC":
            case "CURR":
            case "QUAN":
                return minOutputLength(d);
            case "DATS":
            case "DATN":
                return 10;
            case "TIMS":
            case "TIMN":
                return 8;
            case "INT1":
                return 3;
            case "INT2":
                return 6;
            case "INT4":
                return 11;
            case "INT8":
                return 20;
            case "FLTP":
                return 22;
            case "STRING":
            case "RAWSTRING":
                return 0;
            case "RAW":
                return d.length * 2;
            default:
                return d.length;
        }
    }

    private static int minOutputLength(DomainSpec d) {
        switch (d.dataType) {
            case "DEC":
            case "CURR":
            case "QUAN": {
                int intDigits = Math.max(1, d.length - d.decimals);
                return d.length + (intDigits - 1) / 3 + (d.decimals > 0 ? 1 : 0) + (d.signed ? 1 : 0);
            }
            default:
                return defaultOutputLength(d);
        }
    }

    private static void checkFixedValues(PlanItem it, DomainSpec d) {
        Set<String> lows = new HashSet<>();
        for (DomainSpec.FixedValue v : d.fixedValues) {
            String where = "Fixed value (FixedValues row " + v.row + ")";
            if (!d.lowercase && TEXT_LIKE.contains(d.dataType)) {
                v.low = v.low.toUpperCase(Locale.ROOT);
                v.high = v.high.toUpperCase(Locale.ROOT);
            }
            if (v.low.isEmpty()) {
                it.errors.add(where + ": Low is empty.");
                continue;
            }
            if (d.length > 0 && (v.low.length() > d.length || v.high.length() > d.length)) {
                it.errors.add(where + " \"" + v.low + "\" is longer than the domain (" + d.length + ").");
            }
            if (d.dataType.equals("NUMC") && !(v.low + v.high).matches("\\d*")) {
                it.errors.add(where + " \"" + v.low + "\": NUMC values may contain digits only.");
            }
            if (v.text.length() > 60) it.errors.add(where + ": text is " + v.text.length() + " characters; at most 60 fit.");
            if (v.text.isEmpty()) it.warnings.add(where + " \"" + v.low + "\" has no text.");
            if (!lows.add(v.low + "|" + v.high)) it.errors.add(where + " \"" + v.low + "\" appears twice.");
        }
        if (!d.fixedValues.isEmpty() && !d.valueTable.isEmpty()) {
            it.warnings.add("Both fixed values and a value table: the fixed values are what the F4 help shows.");
        }
    }

    private static void checkLabel(PlanItem it, String col, String text, int max) {
        if (text.length() > max) it.errors.add(col + " is " + text.length() + " characters long; at most " + max + " fit.");
    }
}
