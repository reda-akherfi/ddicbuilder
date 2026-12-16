package com.ddicbuilder.adt.ddic;

import java.util.List;
import java.util.Locale;

import com.ddicbuilder.adt.model.DataElementSpec;
import com.ddicbuilder.adt.model.DomainSpec;

/**
 * The ADT documents for domains and data elements. ADT treats both as "form" objects: one XML document
 * carries the whole definition, and a POST of the complete document to the collection creates the object
 * (inactive) with all of it. The element order matters; it follows what ADT itself sends.
 *
 * Document layout as used by the MIT-licensed vibing-steampunk project (github.com/oisee/vibing-steampunk),
 * re-implemented here in Java.
 */
public final class DdicXml {
    private DdicXml() {}

    public static final String DOMAINS = "/sap/bc/adt/ddic/domains";
    public static final String DATA_ELEMENTS = "/sap/bc/adt/ddic/dataelements";

    /** Newest first. Older systems (7.50) only know v1 and answer v2 with 406/415 before doing anything. */
    public static final List<String> DOMAIN_TYPES = List.of(
            "application/vnd.sap.adt.domains.v2+xml", "application/vnd.sap.adt.domains.v1+xml");
    public static final List<String> DATA_ELEMENT_TYPES = List.of(
            "application/vnd.sap.adt.dataelements.v2+xml", "application/vnd.sap.adt.dataelements.v1+xml");

    public static String domainUri(String name) { return DOMAINS + "/" + uriName(name); }

    public static String dataElementUri(String name) { return DATA_ELEMENTS + "/" + uriName(name); }

    /** Lower case, with / of namespaced names encoded: /ABC/DOM -> %2fabc%2fdom. */
    static String uriName(String name) {
        return name.toLowerCase(Locale.ROOT).replace("/", "%2f");
    }

    public static String domain(DomainSpec d, String pkg, String lang) {
        StringBuilder fv = new StringBuilder();
        int pos = 1;
        for (DomainSpec.FixedValue v : d.fixedValues) {
            fv.append("<doma:fixValue><doma:position>").append(pad(pos++, 4)).append("</doma:position>")
                    .append("<doma:low>").append(esc(v.low)).append("</doma:low>")
                    .append("<doma:high>").append(esc(v.high)).append("</doma:high>")
                    .append("<doma:text>").append(esc(v.text)).append("</doma:text></doma:fixValue>");
        }
        String valueTable = d.valueTable.isEmpty() ? "<doma:valueTableRef/>"
                : "<doma:valueTableRef adtcore:name=\"" + esc(d.valueTable) + "\" adtcore:type=\"TABL/DT\"/>";
        int outLen = d.outputLength > 0 ? d.outputLength : d.length;
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<doma:domain xmlns:doma=\"http://www.sap.com/dictionary/domain\" xmlns:adtcore=\"http://www.sap.com/adt/core\""
                + " adtcore:name=\"" + esc(d.name) + "\" adtcore:type=\"DOMA/DD\" adtcore:description=\"" + esc(d.description)
                + "\" adtcore:language=\"" + esc(lang) + "\" adtcore:masterLanguage=\"" + esc(lang) + "\">\n"
                + "  <adtcore:packageRef adtcore:name=\"" + esc(pkg) + "\"/>\n"
                + "  <doma:content>\n"
                + "    <doma:typeInformation><doma:datatype>" + esc(d.dataType) + "</doma:datatype><doma:length>"
                + pad(d.length, 6) + "</doma:length><doma:decimals>" + pad(d.decimals, 6) + "</doma:decimals></doma:typeInformation>\n"
                + "    <doma:outputInformation><doma:length>" + pad(outLen, 6) + "</doma:length><doma:style>00</doma:style>"
                + "<doma:conversionExit>" + esc(d.conversionExit) + "</doma:conversionExit><doma:signExists>" + d.signed
                + "</doma:signExists><doma:lowercase>" + d.lowercase + "</doma:lowercase><doma:ampmFormat>false</doma:ampmFormat></doma:outputInformation>\n"
                + "    <doma:valueInformation>" + valueTable + "<doma:appendExists>false</doma:appendExists><doma:fixValues>"
                + fv + "</doma:fixValues></doma:valueInformation>\n"
                + "  </doma:content>\n"
                + "</doma:domain>";
    }

    public static String dataElement(DataElementSpec e, String pkg, String lang) {
        boolean byDomain = !e.domain.isEmpty();
        StringBuilder labels = new StringBuilder();
        label(labels, "short", e.shortLabel, 10);
        label(labels, "medium", e.mediumLabel, 20);
        label(labels, "long", e.longLabel, 40);
        label(labels, "heading", e.headingLabel, 55);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<blue:wbobj xmlns:blue=\"http://www.sap.com/wbobj/dictionary/dtel\" xmlns:adtcore=\"http://www.sap.com/adt/core\""
                + " adtcore:name=\"" + esc(e.name) + "\" adtcore:type=\"DTEL/DE\" adtcore:description=\"" + esc(e.description)
                + "\" adtcore:language=\"" + esc(lang) + "\" adtcore:masterLanguage=\"" + esc(lang) + "\">\n"
                + "  <adtcore:packageRef adtcore:name=\"" + esc(pkg) + "\"/>\n"
                + "  <dtel:dataElement xmlns:dtel=\"http://www.sap.com/adt/dictionary/dataelements\">"
                + "<dtel:typeKind>" + (byDomain ? "domain" : "predefinedAbapType") + "</dtel:typeKind>"
                + "<dtel:typeName>" + esc(byDomain ? e.domain : "") + "</dtel:typeName>"
                + "<dtel:dataType>" + esc(byDomain ? "" : e.dataType) + "</dtel:dataType>"
                + "<dtel:dataTypeLength>" + pad(byDomain ? 0 : e.length, 6) + "</dtel:dataTypeLength>"
                + "<dtel:dataTypeDecimals>" + pad(byDomain ? 0 : e.decimals, 6) + "</dtel:dataTypeDecimals>"
                + labels
                + "<dtel:searchHelp>" + esc(e.searchHelp) + "</dtel:searchHelp><dtel:searchHelpParameter/>"
                + "<dtel:setGetParameter>" + esc(e.parameterId) + "</dtel:setGetParameter><dtel:defaultComponentName/>"
                + "<dtel:deactivateInputHistory>false</dtel:deactivateInputHistory>"
                + "<dtel:changeDocument>" + e.changeDocument + "</dtel:changeDocument>"
                + "<dtel:leftToRightDirection>false</dtel:leftToRightDirection>"
                + "<dtel:deactivateBIDIFiltering>false</dtel:deactivateBIDIFiltering></dtel:dataElement>\n"
                + "</blue:wbobj>";
    }

    /** Body of POST /sap/bc/adt/activation: the objects to activate together. */
    public static String activation(List<String[]> uriAndName) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<adtcore:objectReferences xmlns:adtcore=\"http://www.sap.com/adt/core\">\n");
        for (String[] o : uriAndName) {
            sb.append("  <adtcore:objectReference adtcore:uri=\"").append(esc(o[0]))
                    .append("\" adtcore:name=\"").append(esc(o[1])).append("\"/>\n");
        }
        return sb.append("</adtcore:objectReferences>").toString();
    }

    private static void label(StringBuilder sb, String kind, String text, int max) {
        sb.append("<dtel:").append(kind).append("FieldLabel>").append(esc(text)).append("</dtel:").append(kind).append("FieldLabel>")
                .append("<dtel:").append(kind).append("FieldLength>").append(max).append("</dtel:").append(kind).append("FieldLength>")
                .append("<dtel:").append(kind).append("FieldMaxLength>").append(max).append("</dtel:").append(kind).append("FieldMaxLength>");
    }

    static String pad(int n, int width) {
        String s = Integer.toString(Math.max(0, n));
        StringBuilder sb = new StringBuilder();
        for (int i = s.length(); i < width; i++) sb.append('0');
        return sb.append(s).toString();
    }

    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                default:
                    if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') sb.append(c);
            }
        }
        return sb.toString();
    }
}
