package com.ddicbuilder.adt.adt;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;

/**
 * Plain requests (any method, any content type) over an ABAP project's ADT connection, through the SDK's system
 * sessions: AdtSystemSessionFactory.createSystemSessionFactory().createStatelessSession / createStatefulSession,
 * then session.sendRequest(monitor, request). The SDK carries the logon and the CSRF token.
 *
 * A stateful session keeps one ABAP session open on the server. ADT locks (LOCK, PUT source, UNLOCK, DELETE) only
 * work inside one, because the lock handle belongs to that session. Close it when done.
 *
 * Used only for SO10 texts (helper class), so the proven domain and data element calls in {@link AdtBridge} stay as
 * they are. Class names as used by the Apache-licensed openadt project (github.com/abapify/openadt).
 */
public final class AdtHttp {
    private AdtHttp() {}

    private static final String SESSION_FACTORY = "com.sap.adt.communication.session.AdtSystemSessionFactory";
    private static final String REQUEST_FACTORY = "com.sap.adt.communication.message.AdtRequestFactory";
    private static final String REQUEST_METHOD = "com.sap.adt.communication.message.IRequest$Method";
    private static final String HEADERS_FACTORY = "com.sap.adt.communication.message.HeadersFactory";

    /** An answer of the server. */
    public static final class Response {
        public final int status;
        public final String reason;
        public final Map<String, String> headers;
        public final byte[] body;

        Response(int status, String reason, Map<String, String> headers, byte[] body) {
            this.status = status;
            this.reason = reason == null ? "" : reason;
            this.headers = headers;
            this.body = body == null ? new byte[0] : body;
        }

        public String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    /** The server answered 4xx/5xx. The message is SAP's (from its exc:exception document) when it sent one. */
    public static final class HttpError extends Exception {
        private static final long serialVersionUID = 1L;
        public final int status;
        public final String body;

        HttpError(String method, String path, Response r) {
            super(sapMessage(r) + " [HTTP " + r.status + " on " + method + " " + path + "]");
            status = r.status;
            body = r.text();
        }
    }

    /** One SDK session. Stateful ones must be closed (try-with-resources). */
    public static final class Session implements AutoCloseable {
        private final Object session;
        private final boolean stateful;
        private final IProgressMonitor monitor;

        private Session(Object session, boolean stateful, IProgressMonitor monitor) {
            this.session = session;
            this.stateful = stateful;
            this.monitor = monitor == null ? new NullProgressMonitor() : monitor;
        }

        /** Sends the request; throws {@link HttpError} for an answer of 400 or more. */
        public Response send(String method, String path, String contentType, String accept, byte[] body) throws Exception {
            Response r = sendRaw(method, path, contentType, accept, body);
            if (r.status >= 400) throw new HttpError(method, path, r);
            return r;
        }

        public Response sendRaw(String method, String path, String contentType, String accept, byte[] body) throws Exception {
            Object request = request(method, path, contentType, accept, body);
            Method send = null;
            for (Method m : AdtBridge.publicMethods(session.getClass())) {
                if (m.getName().equals("sendRequest") && m.getParameterCount() == 2
                        && m.getParameterTypes()[0].isInstance(monitor) && m.getParameterTypes()[1].isInstance(request)) {
                    send = m;
                    break;
                }
            }
            if (send == null) {
                throw new NoSuchMethodException("No sendRequest(IProgressMonitor, IRequest) on " + session.getClass().getName()
                        + ". Available: " + AdtBridge.signatures(session.getClass(), "sendRequest"));
            }
            return response(AdtBridge.invoke(send, session, monitor, request));
        }

        @Override
        public void close() {
            if (!stateful) return;
            try {
                Object open = AdtBridge.call(session, "isOpen");
                if (Boolean.FALSE.equals(open)) return;
            } catch (Exception ignored) {
                // no isOpen: just close
            }
            try {
                AdtBridge.call(session, "close");
            } catch (Exception ignored) {
                // the server ends the session on its own after a timeout
            }
        }
    }

    public static Session stateless(AdtSystem s, IProgressMonitor monitor) throws Exception {
        return new Session(session(s, "createStatelessSession"), false, monitor);
    }

    public static Session stateful(AdtSystem s, IProgressMonitor monitor) throws Exception {
        return new Session(session(s, "createStatefulSession"), true, monitor);
    }

    private static Object session(AdtSystem s, String kind) throws Exception {
        Object factory = AdtBridge.cls(SESSION_FACTORY).getMethod("createSystemSessionFactory").invoke(null);
        for (Method m : AdtBridge.publicMethods(factory.getClass())) {
            if (m.getName().equals(kind) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class) {
                return AdtBridge.invoke(m, factory, s.destinationId);
            }
        }
        throw new NoSuchMethodException("No " + kind + "(String) on " + factory.getClass().getName()
                + ". Available: " + AdtBridge.signatures(factory.getClass(), kind));
    }

    // ---------------------------------------------------------------- request and response objects

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Object request(String method, String path, String contentType, String accept, byte[] body) throws Exception {
        Object factory = AdtBridge.cls(REQUEST_FACTORY).getMethod("createRequestFactory").invoke(null);
        Class methodType = AdtBridge.cls(REQUEST_METHOD);
        Object verb = Enum.valueOf(methodType, method);
        Object headers = headers(accept);
        Object messageBody = body == null ? null : AdtBridge.messageBody(contentType, body);
        URI uri = new URI(path);
        for (Method m : AdtBridge.publicMethods(factory.getClass())) {
            if (!m.getName().equals("createInstance") || m.getParameterCount() != 4) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p[0].isInstance(verb) && p[1] == URI.class && (headers == null || p[2].isInstance(headers))) {
                return AdtBridge.invoke(m, factory, verb, uri, headers, messageBody);
            }
        }
        throw new NoSuchMethodException("No createInstance(Method, URI, IHeaders, IMessageBody) on "
                + factory.getClass().getName() + ". Available: " + AdtBridge.signatures(factory.getClass(), "createInstance"));
    }

    private static Object headers(String accept) throws Exception {
        Class<?> f = AdtBridge.cls(HEADERS_FACTORY);
        Object headers = f.getMethod("newHeaders").invoke(null);
        if (accept == null || accept.isEmpty()) return headers;
        Object field = null;
        for (Method m : f.getMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || !m.getName().equals("newField") || m.getParameterCount() != 2) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p[0] != String.class) continue;
            if (p[1] == String[].class) field = m.invoke(null, "Accept", new String[] { accept });
            else if (p[1] == String.class) field = m.invoke(null, "Accept", accept);
            if (field != null) break;
        }
        if (field == null) throw new NoSuchMethodException("No HeadersFactory.newField(String, String[])");
        for (Method m : AdtBridge.publicMethods(headers.getClass())) {
            if (m.getName().equals("addField") && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(field)) {
                AdtBridge.invoke(m, headers, field);
                return headers;
            }
        }
        throw new NoSuchMethodException("No addField on " + headers.getClass().getName());
    }

    @SuppressWarnings("unchecked")
    private static Response response(Object r) throws Exception {
        int status = ((Number) AdtBridge.call(r, "getStatus")).intValue();
        String reason = "";
        try {
            Object rp = AdtBridge.call(r, "getReasonPhrase");
            reason = rp == null ? "" : rp.toString();
        } catch (Exception ignored) {
            // optional
        }
        Map<String, String> headers = new LinkedHashMap<>();
        try {
            Object h = AdtBridge.call(r, "getHeaders");
            Object map = h == null ? null : AdtBridge.call(h, "getFieldMap");
            if (map instanceof Map) {
                for (Map.Entry<Object, Object> e : ((Map<Object, Object>) map).entrySet()) {
                    headers.put(String.valueOf(e.getKey()).toLowerCase(), String.valueOf(e.getValue()));
                }
            }
        } catch (Exception ignored) {
            // optional
        }
        byte[] body = new byte[0];
        Object b = AdtBridge.call(r, "getBody");
        if (b != null) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            boolean done = false;
            for (Method m : AdtBridge.publicMethods(b.getClass())) {
                if (m.getName().equals("writeTo") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == OutputStream.class) {
                    AdtBridge.invoke(m, b, out);
                    done = true;
                    break;
                }
            }
            if (!done) {
                Object in = AdtBridge.call(b, "getContent");
                if (in instanceof InputStream) out.write(AdtBridge.readAll((InputStream) in));
            }
            body = out.toByteArray();
        }
        return new Response(status, reason, headers, body);
    }

    // ---------------------------------------------------------------- SAP's error texts

    private static final Pattern LOCALIZED = Pattern.compile("<(?:\\w+:)?localizedMessage[^>]*>(.*?)</(?:\\w+:)?localizedMessage>", Pattern.DOTALL);
    private static final Pattern MESSAGE = Pattern.compile("<(?:\\w+:)?message[^>]*>(.*?)</(?:\\w+:)?message>", Pattern.DOTALL);

    /** The message in SAP's exc:exception answer, or the start of the body, or the reason phrase. */
    static String sapMessage(Response r) {
        String t = r.text();
        for (Pattern p : new Pattern[] { LOCALIZED, MESSAGE }) {
            Matcher m = p.matcher(t);
            if (m.find() && !m.group(1).isBlank()) return xmlText(m.group(1).trim());
        }
        String plain = t.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        if (!plain.isEmpty()) return plain.length() > 300 ? plain.substring(0, 300) + "…" : plain;
        return r.reason.isEmpty() ? "no message" : r.reason;
    }

    private static String xmlText(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }
}
