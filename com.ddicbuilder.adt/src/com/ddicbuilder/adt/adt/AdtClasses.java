package com.ddicbuilder.adt.adt;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.runtime.IProgressMonitor;

import com.ddicbuilder.adt.ddic.Activation;
import com.ddicbuilder.adt.ddic.DdicXml;

/**
 * The few ADT calls needed for the SO10 helper class, the same ones Eclipse makes when you create a class, edit and
 * activate it, press F9 and delete it:
 * <pre>
 *   POST   /sap/bc/adt/oo/classes                                   create (in $TMP)
 *   POST   /sap/bc/adt/oo/classes/zcl_x?_action=LOCK&amp;accessMode=MODIFY  lock          } one stateful
 *   PUT    /sap/bc/adt/oo/classes/zcl_x/source/main?lockHandle=...  write source  } session
 *   POST   /sap/bc/adt/oo/classes/zcl_x?_action=UNLOCK&amp;lockHandle=... unlock        }
 *   POST   /sap/bc/adt/activation                                   activate
 *   POST   /sap/bc/adt/oo/classrun/ZCL_X                            run IF_OO_ADT_CLASSRUN~MAIN, answer = console text
 *   DELETE /sap/bc/adt/oo/classes/zcl_x?lockHandle=...              delete (after a lock, same session)
 * </pre>
 */
public final class AdtClasses {
    private AdtClasses() {}

    public static final String CLASSES = "/sap/bc/adt/oo/classes";
    private static final String LOCK_ACCEPT = "application/vnd.sap.as+xml;charset=UTF-8;dataname=com.sap.adt.lock.result";
    private static final Pattern LOCK_HANDLE = Pattern.compile("<LOCK_HANDLE>([^<]*)</LOCK_HANDLE>");

    public static String uri(String className) {
        return CLASSES + "/" + className.toLowerCase(Locale.ROOT);
    }

    public static void create(AdtSystem s, String className, String description, IProgressMonitor m) throws Exception {
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<class:abapClass xmlns:class=\"http://www.sap.com/adt/oo/classes\" xmlns:adtcore=\"http://www.sap.com/adt/core\""
                + " adtcore:description=\"" + DdicXml.esc(description) + "\""
                + " adtcore:name=\"" + DdicXml.esc(className) + "\""
                + " adtcore:type=\"CLAS/OC\""
                + (s.user.isEmpty() ? "" : " adtcore:responsible=\"" + DdicXml.esc(s.user) + "\"")
                + ">\n"
                + "  <adtcore:packageRef adtcore:name=\"$TMP\"/>\n"
                + "</class:abapClass>";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (AdtHttp.Session ss = AdtHttp.stateless(s, m)) {
            AdtHttp.HttpError last = null;
            for (String type : CLASS_TYPES) {
                try {
                    ss.send("POST", CLASSES, type, "application/*", bytes);
                    return;
                } catch (AdtHttp.HttpError e) {
                    last = e;
                    if (e.status != 415 && e.status != 406) throw e; // a real answer (exists, no authorization...)
                }
            }
            throw last;
        }
    }

    /** What ADT accepts for a new class; older systems refuse the generic one with 415. */
    private static final String[] CLASS_TYPES = { "application/*", "application/vnd.sap.adt.oo.classes.v4+xml",
        "application/vnd.sap.adt.oo.classes.v3+xml", "application/vnd.sap.adt.oo.classes.v2+xml",
        "application/vnd.sap.adt.oo.classes+xml" };

    /** Lock, write the whole source, unlock: in one stateful session, as the lock belongs to it. */
    public static void writeSource(AdtSystem s, String className, String source, IProgressMonitor m) throws Exception {
        String uri = uri(className);
        try (AdtHttp.Session st = AdtHttp.stateful(s, m)) {
            String handle = lock(st, uri);
            Exception failure = null;
            try {
                st.send("PUT", uri + "/source/main?lockHandle=" + enc(handle), "text/plain; charset=utf-8", "text/plain",
                        source.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                failure = e;
            } finally {
                try {
                    st.sendRaw("POST", uri + "?_action=UNLOCK&lockHandle=" + enc(handle), null, "*/*", null);
                } catch (Exception e) {
                    if (failure == null) failure = e;
                }
            }
            if (failure != null) throw failure;
        }
    }

    /** Activates the class; returns SAP's error messages (empty = active). */
    public static List<String> activate(AdtSystem s, String className, IProgressMonitor m) throws Exception {
        List<String[]> refs = new ArrayList<>();
        refs.add(new String[] { uri(className), className.toUpperCase(Locale.ROOT) });
        byte[] answer = AdtBridge.post(s, Activation.PATH, "application/xml", "application/xml",
                DdicXml.activation(refs).getBytes(StandardCharsets.UTF_8), m);
        Activation a = Activation.parse(answer);
        List<String> errors = new ArrayList<>();
        for (Activation.Message msg : a.messages) if (msg.error()) errors.add(msg.text);
        if (!a.executed && errors.isEmpty()) errors.add("SAP did not activate the class (no message given).");
        return errors;
    }

    /** Runs IF_OO_ADT_CLASSRUN~MAIN and returns what it wrote to the console. */
    public static String run(AdtSystem s, String className, IProgressMonitor m) throws Exception {
        String path = "/sap/bc/adt/oo/classrun/" + className.toUpperCase(Locale.ROOT);
        try (AdtHttp.Session ss = AdtHttp.stateless(s, m)) {
            try {
                return ss.send("POST", path, null, "text/plain", null).text();
            } catch (AdtHttp.HttpError e) {
                if (e.status != 415 && e.status != 400 && e.status != 406) throw e;
                return ss.send("POST", path, "text/plain", "text/plain, */*", new byte[0]).text();
            }
        }
    }

    public static void delete(AdtSystem s, String className, IProgressMonitor m) throws Exception {
        String uri = uri(className);
        try (AdtHttp.Session st = AdtHttp.stateful(s, m)) {
            String handle = lock(st, uri);
            try {
                st.send("DELETE", uri + "?lockHandle=" + enc(handle), null, "*/*", null);
            } catch (Exception e) {
                try {
                    st.sendRaw("POST", uri + "?_action=UNLOCK&lockHandle=" + enc(handle), null, "*/*", null);
                } catch (Exception ignored) {
                    // the lock ends with the session anyway
                }
                throw e;
            }
        }
    }

    private static String lock(AdtHttp.Session st, String uri) throws Exception {
        AdtHttp.Response r;
        try {
            r = st.send("POST", uri + "?_action=LOCK&accessMode=MODIFY", null, LOCK_ACCEPT, null);
        } catch (AdtHttp.HttpError e) {
            if (e.status != 406 && e.status != 415) throw e;
            r = st.send("POST", uri + "?_action=LOCK&accessMode=MODIFY", null, "application/vnd.sap.as+xml, */*", null);
        }
        Matcher mt = LOCK_HANDLE.matcher(r.text());
        if (!mt.find() || mt.group(1).isBlank()) {
            throw new IllegalStateException("SAP locked nothing (no lock handle in its answer): " + r.text());
        }
        return mt.group(1).trim();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
