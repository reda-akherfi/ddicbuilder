package com.ddicbuilder.adt.ddic;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Answer of POST /sap/bc/adt/activation. Empty means everything activated. Otherwise a chkl:messages
 * document: msg elements (type E/W/I, the object, and shortText/txt) and a properties element whose
 * activationExecuted="false" says nothing was activated.
 */
public final class Activation {
    public static final String PATH = "/sap/bc/adt/activation?method=activate&preauditRequested=true";

    public static final class Message {
        public final String type;
        public final String object;
        public final String text;

        Message(String type, String object, String text) {
            this.type = type;
            this.object = object;
            this.text = text;
        }

        public boolean error() { return "E".equals(type) || "A".equals(type) || "X".equals(type); }

        @Override
        public String toString() { return type + (object.isEmpty() ? "" : " " + object) + ": " + text; }
    }

    public final List<Message> messages = new ArrayList<>();
    public boolean executed = true;
    public String raw = "";

    public boolean success() {
        if (!executed) return false;
        for (Message m : messages) if (m.error()) return false;
        return true;
    }

    /** Messages that mention the object (by name or URI), or all messages without an object. */
    public List<Message> about(String name, String uri) {
        List<Message> out = new ArrayList<>();
        for (Message m : messages) {
            String o = m.object.toUpperCase();
            boolean named = java.util.regex.Pattern.compile("(^|[^A-Z0-9_/])" + java.util.regex.Pattern.quote(name.toUpperCase())
                    + "($|[^A-Z0-9_])").matcher(o).find();
            if (o.isEmpty() || named || o.equalsIgnoreCase(uri)) out.add(m);
        }
        return out;
    }

    public static Activation parse(byte[] xml) {
        Activation a = new Activation();
        if (xml == null || xml.length == 0) return a;
        a.raw = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
        if (a.raw.isBlank()) return a;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            Element root = doc.getDocumentElement();
            if ("inactiveObjects".equals(local(root))) {
                a.executed = false;
                a.messages.add(new Message("E", "", "SAP asked which inactive objects to activate together; nothing was activated. "
                        + "Activate them in Eclipse (Ctrl+Shift+F3)."));
                return a;
            }
            NodeList msgs = root.getElementsByTagNameNS("*", "msg");
            for (int i = 0; i < msgs.getLength(); i++) {
                Element m = (Element) msgs.item(i);
                String type = attr(m, "type");
                String obj = attr(m, "objDescr");
                if (obj.isEmpty()) obj = attr(m, "href");
                StringBuilder text = new StringBuilder();
                NodeList txt = m.getElementsByTagNameNS("*", "txt");
                for (int j = 0; j < txt.getLength(); j++) {
                    if (text.length() > 0) text.append(' ');
                    text.append(txt.item(j).getTextContent().trim());
                }
                a.messages.add(new Message(type.isEmpty() ? "I" : type.substring(0, 1).toUpperCase(), obj, text.toString()));
            }
            NodeList props = root.getElementsByTagNameNS("*", "properties");
            for (int i = 0; i < props.getLength(); i++) {
                if ("false".equalsIgnoreCase(attr((Element) props.item(i), "activationExecuted"))) a.executed = false;
            }
        } catch (Exception e) {
            a.messages.add(new Message("W", "", "Could not read SAP's activation answer: " + e.getMessage()));
        }
        return a;
    }

    private static String attr(Element e, String localName) {
        for (int i = 0; i < e.getAttributes().getLength(); i++) {
            Node a = e.getAttributes().item(i);
            String ln = a.getLocalName() != null ? a.getLocalName() : a.getNodeName().replaceFirst("^.*:", "");
            if (localName.equals(ln)) return a.getNodeValue();
        }
        return "";
    }

    private static String local(Node n) {
        String ln = n.getLocalName();
        return ln != null ? ln : n.getNodeName().replaceFirst("^.*:", "");
    }
}
