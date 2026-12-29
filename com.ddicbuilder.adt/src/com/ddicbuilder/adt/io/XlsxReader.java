package com.ddicbuilder.adt.io;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Minimal .xlsx reader: values of every sheet as text, no formatting, no formulas evaluated
 * (the cached value Excel saved is used). Needs nothing beyond the JDK.
 *
 * An .xlsx file is a zip of XML parts: xl/workbook.xml names the sheets, xl/_rels/workbook.xml.rels
 * maps them to xl/worksheets/sheetN.xml, and xl/sharedStrings.xml holds the text cells point to.
 */
public final class XlsxReader {
    private XlsxReader() {}

    /** Sheet name -> rows (each row a list of cell texts, "" for empty cells; trailing empties trimmed). */
    public static Map<String, List<List<String>>> read(File file) throws IOException {
        if (file.getName().toLowerCase().endsWith(".xls")) {
            throw new IOException("Old .xls format is not supported. In Excel use File > Save As > Excel Workbook (*.xlsx).");
        }
        Map<String, byte[]> parts = unzip(Files.readAllBytes(file.toPath()));
        try {
            return read(parts);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Cannot read " + file.getName() + " as an Excel workbook: " + e.getMessage(), e);
        }
    }

    private static Map<String, List<List<String>>> read(Map<String, byte[]> parts) throws Exception {
        byte[] wb = parts.get("xl/workbook.xml");
        if (wb == null) throw new IOException("Not an .xlsx workbook (xl/workbook.xml missing). Is the file open in Excel or protected?");

        Map<String, String> rels = new HashMap<>();
        byte[] relBytes = parts.get("xl/_rels/workbook.xml.rels");
        if (relBytes != null) {
            for (Element r : elements(parse(relBytes).getDocumentElement(), "Relationship")) {
                String target = r.getAttribute("Target");
                if (target.startsWith("/")) target = target.substring(1);
                else if (!target.startsWith("xl/")) target = "xl/" + target;
                rels.put(r.getAttribute("Id"), target);
            }
        }

        List<String> shared = new ArrayList<>();
        byte[] ss = parts.get("xl/sharedStrings.xml");
        if (ss != null) {
            for (Element si : elements(parse(ss).getDocumentElement(), "si")) shared.add(textOf(si));
        }

        Map<String, List<List<String>>> out = new LinkedHashMap<>();
        int index = 1;
        for (Element sheet : elements(parse(wb).getDocumentElement(), "sheet")) {
            String name = sheet.getAttribute("name");
            String rid = attrByLocalName(sheet, "id");
            String path = rels.getOrDefault(rid, "xl/worksheets/sheet" + index + ".xml");
            index++;
            byte[] xml = parts.get(path);
            if (xml == null) continue;
            out.put(name, rows(parse(xml), shared));
        }
        return out;
    }

    private static List<List<String>> rows(Document sheet, List<String> shared) {
        List<List<String>> rows = new ArrayList<>();
        for (Element row : elements(sheet.getDocumentElement(), "row")) {
            int r = parseIntOr(row.getAttribute("r"), rows.size() + 1);
            while (rows.size() < r - 1) rows.add(new ArrayList<>());
            List<String> cells = new ArrayList<>();
            int next = 0;
            for (Element c : children(row, "c")) {
                String ref = c.getAttribute("r");
                int col = ref.isEmpty() ? next : column(ref);
                while (cells.size() < col) cells.add("");
                cells.add(value(c, shared));
                next = col + 1;
            }
            while (!cells.isEmpty() && cells.get(cells.size() - 1).isEmpty()) cells.remove(cells.size() - 1);
            rows.add(cells);
        }
        return rows;
    }

    private static String value(Element c, List<String> shared) {
        String t = c.getAttribute("t");
        if ("inlineStr".equals(t)) {
            List<Element> is = children(c, "is");
            return is.isEmpty() ? "" : textOf(is.get(0));
        }
        List<Element> v = children(c, "v");
        String raw = v.isEmpty() ? "" : v.get(0).getTextContent();
        switch (t) {
            case "s":
                int i = parseIntOr(raw.trim(), -1);
                return i >= 0 && i < shared.size() ? shared.get(i) : "";
            case "b":
                return "1".equals(raw.trim()) ? "TRUE" : "FALSE";
            case "str":
                return decodeEscapes(raw);
            case "e":
                return raw;
            default:
                return number(raw);
        }
    }

    /** 10 stays "10", 10.0 becomes "10", 1.5 stays "1.5"; Excel's float noise (0.30000000000000004) is not touched. */
    static String number(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return "";
        try {
            BigDecimal d = new BigDecimal(s);
            if (d.signum() == 0) return "0";
            d = d.stripTrailingZeros();
            return d.scale() <= 0 ? d.toBigIntegerExact().toString() : d.toPlainString();
        } catch (Exception e) {
            return s;
        }
    }

    /** "C12" -> 2 (zero-based column). */
    static int column(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch < 'A' || ch > 'Z') break;
            col = col * 26 + (ch - 'A' + 1);
        }
        return col - 1;
    }

    /** Text of a shared/inline string: all <t> descendants, skipping phonetic runs (<rPh>). */
    private static String textOf(Element e) {
        StringBuilder sb = new StringBuilder();
        collectText(e, sb);
        return decodeEscapes(sb.toString());
    }

    /**
     * Excel writes characters XML can't hold, and sometimes line breaks, as _xHHHH_ (e.g. _x000D_ for a carriage
     * return). A literal "_x" text is itself written as _x005F_x. Decoded left to right, as Excel does.
     */
    static String decodeEscapes(String s) {
        if (s.indexOf("_x") < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            if (i + 7 <= s.length() && s.charAt(i) == '_' && s.charAt(i + 1) == 'x' && s.charAt(i + 6) == '_'
                    && isHex(s, i + 2, i + 6)) {
                out.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                i += 7;
            } else {
                out.append(s.charAt(i++));
            }
        }
        return out.toString();
    }

    private static boolean isHex(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) return false;
        }
        return true;
    }

    private static void collectText(Node n, StringBuilder sb) {
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (!(c instanceof Element)) continue;
            String ln = local(c);
            if ("rPh".equals(ln)) continue;
            if ("t".equals(ln)) sb.append(c.getTextContent());
            else collectText(c, sb);
        }
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName().replace('\\', '/');
                if (n.startsWith("/")) n = n.substring(1);
                if (!n.endsWith(".xml") && !n.endsWith(".rels")) continue;
                out.put(n, readAll(zin));
            }
        } catch (IOException e) {
            throw new IOException("Not a valid .xlsx file (" + e.getMessage() + ")", e);
        }
        if (out.isEmpty()) throw new IOException("Not a valid .xlsx file (no XML parts found).");
        return out;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static Document parse(byte[] xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setExpandEntityReferences(false);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static List<Element> elements(Element root, String localName) {
        List<Element> out = new ArrayList<>();
        NodeList all = root.getElementsByTagNameNS("*", localName);
        for (int i = 0; i < all.getLength(); i++) out.add((Element) all.item(i));
        return out;
    }

    private static List<Element> children(Element parent, String localName) {
        List<Element> out = new ArrayList<>();
        for (Node c = parent.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element && localName.equals(local(c))) out.add((Element) c);
        }
        return out;
    }

    private static String attrByLocalName(Element e, String localName) {
        for (int i = 0; i < e.getAttributes().getLength(); i++) {
            Node a = e.getAttributes().item(i);
            String ln = a.getLocalName() != null ? a.getLocalName() : a.getNodeName().replaceFirst("^.*:", "");
            if (localName.equals(ln) && a.getNodeName().contains(":")) return a.getNodeValue();
        }
        return "";
    }

    private static String local(Node n) {
        String ln = n.getLocalName();
        return ln != null ? ln : n.getNodeName().replaceFirst("^.*:", "");
    }

    private static int parseIntOr(String s, int dflt) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return dflt;
        }
    }
}
