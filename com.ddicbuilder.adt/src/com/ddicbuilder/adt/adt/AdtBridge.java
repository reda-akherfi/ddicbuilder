package com.ddicbuilder.adt.adt;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.jface.operation.IRunnableContext;

/**
 * The only class that talks to ADT. It is written against ADT's public SDK classes by name (reflection),
 * so the plug-in builds without SAP's jars and resolves them at runtime from your installed ADT
 * (MANIFEST: DynamicImport-Package: com.sap.adt.*).
 *
 * Everything goes over the project's existing ADT connection and logon (ADT handles the CSRF token):
 *   POST /sap/bc/adt/datapreview/freestyle?rowNumber=N   SQL, as the ADT SQL console does (read-only checks)
 *   POST /sap/bc/adt/ddic/domains | dataelements          create a domain / data element
 *   POST /sap/bc/adt/activation                           activate
 * Nothing is configured in SAP.
 *
 * Adapted from Query Vault's bridge (same author), generalised to any content type.
 */
public final class AdtBridge {

    private static final String ABAP_PROJECT = "com.sap.adt.tools.core.project.IAbapProject";
    private static final String REST_FACTORY = "com.sap.adt.communication.resources.AdtRestResourceFactory";
    private static final String CONTENT_HANDLER = "com.sap.adt.communication.content.IContentHandler";
    private static final String BYTE_BODY = "com.sap.adt.communication.message.ByteArrayMessageBody";
    private static final String MESSAGE_BODY = "com.sap.adt.communication.message.IMessageBody";
    private static final String LOGON_FACTORY = "com.sap.adt.destinations.ui.logon.AdtLogonServiceUIFactory";

    public static final String RESULT_CONTENT_TYPE = "application/vnd.sap.adt.datapreview.table.v1+xml";
    private static final Pattern PROJECT_NAME = Pattern.compile("^([A-Z0-9]{3})_(\\d{3})(?:_|$)");

    private static String lastDiscoveryError = "";

    private AdtBridge() {}

    /** A request body with its content type, so ADT picks our request content handler. */
    public static final class Body {
        final byte[] bytes;
        final String contentType;
        Body(String contentType, byte[] bytes) {
            this.contentType = contentType;
            this.bytes = bytes;
        }
    }

    /** Response content types we accept as raw bytes. ADT picks a handler by the response's content type. */
    private static final String[] RESPONSE_TYPES = {
        "application/xml", "text/xml", "text/plain", "text/html", "application/vnd.sap.as+xml",
        "application/vnd.sap.adt.domains.v1+xml", "application/vnd.sap.adt.domains.v2+xml",
        "application/vnd.sap.adt.dataelements.v1+xml", "application/vnd.sap.adt.dataelements.v2+xml",
        "application/vnd.sap.adt.inactivectsobjects.v1+xml", "application/vnd.sap.adt.datapreview.table.v1+xml"
    };

    /** Raw response bytes, produced by our response content handler. */
    public static final class RawXml {
        final byte[] bytes;
        RawXml(byte[] bytes) { this.bytes = bytes; }
    }

    /** A reflective call whose arguments did not fit (as opposed to an exception thrown by ADT itself). */
    static final class ArgumentMismatch extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        ArgumentMismatch(String msg, Throwable cause) { super(msg, cause); }
    }

    public static String lastDiscoveryError() { return lastDiscoveryError; }

    // ------------------------------------------------------------------ systems

    public static List<AdtSystem> discoverSystems() {
        lastDiscoveryError = "";
        List<AdtSystem> out = new ArrayList<>();
        Class<?> abapProjectType;
        try {
            abapProjectType = cls(ABAP_PROJECT);
        } catch (Throwable t) {
            lastDiscoveryError = "ABAP Development Tools not found (" + t + ")";
            return out;
        }
        for (IProject p : ResourcesPlugin.getWorkspace().getRoot().getProjects()) {
            if (!p.isOpen()) continue;
            try {
                Object ap = p.getAdapter(abapProjectType);
                if (ap == null) continue;
                String dest = String.valueOf(call(ap, "getDestinationId"));
                String sid = "";
                String client = "";
                String user = "";
                try {
                    Object dd = call(ap, "getDestinationData");
                    client = str(call(dd, "getClient"));
                    try {
                        user = str(call(dd, "getUser")).toUpperCase();
                    } catch (Throwable ignored) {
                        // not needed: SAP takes the logon user
                    }
                    sid = str(call(call(dd, "getSystemConfiguration"), "getSystemId"));
                } catch (Throwable ignored) {
                    // fall back to the project name below
                }
                Matcher m = PROJECT_NAME.matcher(p.getName());
                if (sid.isEmpty() && m.find()) {
                    sid = m.group(1);
                    if (client.isEmpty()) client = m.group(2);
                }
                out.add(new AdtSystem(p.getName(), dest, sid, client, user, ap));
            } catch (Throwable t) {
                lastDiscoveryError = p.getName() + ": " + describe(t);
            }
        }
        out.sort((a, b) -> a.label().compareToIgnoreCase(b.label()));
        return out;
    }

    /** Shows ADT's own logon dialog if the project is not logged on yet. Must run on the UI thread. */
    public static boolean ensureLoggedOn(AdtSystem s, IRunnableContext ctx) throws Exception {
        Object dd = call(s.abapProject, "getDestinationData");
        Object svc = cls(LOGON_FACTORY).getMethod("createLogonServiceUI").invoke(null);
        Method m = compatible(svc, "ensureLoggedOn", dd, ctx);
        Object res = invoke(m, svc, dd, ctx);
        if (res instanceof IStatus) {
            IStatus st = (IStatus) res;
            if (st.getSeverity() == IStatus.CANCEL) return false;
            if (st.getSeverity() == IStatus.ERROR) throw new IllegalStateException(st.getMessage());
        }
        return true;
    }

    // ------------------------------------------------------------------ query

    /** Runs one SELECT through the SQL console endpoint. Safe to call from a background job. */
    public static SqlTable runSql(AdtSystem s, String sql, int maxRows, IProgressMonitor monitor) throws Exception {
        byte[] xml = post(s, "/sap/bc/adt/datapreview/freestyle?rowNumber=" + Math.max(1, maxRows), "text/plain",
                RESULT_CONTENT_TYPE + ", application/xml", sql.getBytes(StandardCharsets.UTF_8), monitor);
        SqlTable t = new SqlTable();
        ResultParser.parseInto(xml, t);
        return t;
    }

    /**
     * POSTs a body with the given content type and returns the answer's bytes ("" if SAP sent none).
     * SAP's error answers (4xx/5xx) arrive as exceptions from ADT, whose message holds SAP's text.
     */
    public static byte[] post(AdtSystem s, String path, String contentType, String accept, byte[] body,
            IProgressMonitor monitor) throws Exception {
        URI uri = new URI(path);
        Object factory = cls(REST_FACTORY).getMethod("createRestResourceFactory").invoke(null);
        Object resource = invoke(compatible(factory, "createResourceWithStatelessSession", uri, s.destinationId),
                factory, uri, s.destinationId);

        Class<?> handlerType = cls(CONTENT_HANDLER);
        Object reqHandler = handler(handlerType, contentType, Body.class);
        Method add = compatible(resource, "addContentHandler", reqHandler);
        invoke(add, resource, reqHandler);
        Set<String> types = new LinkedHashSet<>();
        for (String a : accept.split(",")) {
            String t = a.replaceAll(";.*$", "").trim();
            if (!t.isEmpty()) types.add(t);
        }
        types.addAll(Arrays.asList(RESPONSE_TYPES));
        for (String t : types) invoke(add, resource, handler(handlerType, t, RawXml.class));

        Object result = post(resource, monitor, new Body(contentType, body), accept);
        if (result == null) return new byte[0];
        if (!(result instanceof RawXml)) {
            throw new IllegalStateException("Unexpected ADT response: " + result);
        }
        return ((RawXml) result).bytes;
    }

    /** HTTP status of an ADT exception, if it carries one; -1 otherwise. */
    public static int statusOf(Throwable t) {
        Set<Throwable> seen = new LinkedHashSet<>();
        for (Throwable cur = t; cur != null && seen.add(cur); cur = cur.getCause()) {
            for (String name : new String[] { "getStatusCode", "getStatus", "getHttpStatus" }) {
                try {
                    Method m = cur.getClass().getMethod(name);
                    Object v = m.invoke(cur);
                    if (v instanceof Number) return ((Number) v).intValue();
                    if (v != null) {
                        Object code = null;
                        try {
                            code = v.getClass().getMethod("getStatusCode").invoke(v);
                        } catch (Exception ignored) {
                            // not a status object
                        }
                        if (code instanceof Number) return ((Number) code).intValue();
                    }
                } catch (Exception ignored) {
                    // no such method
                }
            }
        }
        return -1;
    }

    /** 406 / 415: the system does not know this media type version and did nothing. */
    public static boolean mediaTypeRefused(Throwable t) {
        int st = statusOf(t);
        if (st == 406 || st == 415) return true;
        String d = describe(t).toLowerCase();
        return d.contains("406") || d.contains("415") || d.contains("not acceptable") || d.contains("unsupported media type");
    }

    /**
     * ADT has several post(...) variants. Try every one whose parameters can take our arguments:
     * the body as our own object (encoded by our content handler) first, then as a ready-made message body.
     */
    private static Object post(Object resource, IProgressMonitor monitor, Body body, String accept) throws Exception {
        Object rawBody = messageBody(body.contentType, body.bytes);
        Object headers = null;
        String headerProblem = null;
        for (Method m : publicMethods(resource.getClass())) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals("post") && p.length >= 4 && p[2] == Class.class && !p[1].isPrimitive()) {
                try {
                    headers = acceptHeaders(p[1], accept);
                } catch (Exception e) {
                    headerProblem = describe(e);
                }
                break;
            }
        }
        if (headers == null) {
            throw new IllegalStateException("Could not create the Accept header: " + headerProblem);
        }
        List<Method> candidates = new ArrayList<>();
        for (Method m : publicMethods(resource.getClass())) {
            Class<?>[] p = m.getParameterTypes();
            if (!m.getName().equals("post") || p.length < 3 || p.length > 5) continue;
            if (!p[0].isInstance(monitor) || !Arrays.asList(p).contains(Class.class)) continue;
            if (!candidates.contains(m)) candidates.add(m);
        }
        // variants that take headers first: the server needs the Accept header
        candidates.sort((a, b) -> Integer.compare(b.getParameterCount(), a.getParameterCount()));
        List<String> tried = new ArrayList<>();
        for (Object payload : new Object[] { body, rawBody }) {
            for (Method m : candidates) {
                Object[] args = postArgs(m, monitor, payload, headers);
                if (args == null) continue;
                try {
                    return invoke(m, resource, args);
                } catch (ArgumentMismatch e) {
                    tried.add(signature(m) + " -> " + e.getMessage());
                }
            }
        }
        throw new NoSuchMethodException("No usable post(...) on " + resource.getClass().getName()
                + ". Available: " + signatures(resource.getClass(), "post")
                + (tried.isEmpty() ? "" : ". Tried: " + String.join("; ", tried)));
    }

    /**
     * Fills each parameter by type; returns null if some parameter cannot be filled.
     * Known ADT shapes: post(IProgressMonitor, [IHeaders,] Class, Object, IQueryParameter[]).
     * Headers get null, the trailing query-parameter array gets an empty array (rowNumber is in the URI).
     */
    private static Object[] postArgs(Method m, IProgressMonitor monitor, Object payload, Object headers) {
        Class<?>[] p = m.getParameterTypes();
        Object[] args = new Object[p.length];
        boolean classDone = false;
        boolean bodyDone = false;
        for (int i = 0; i < p.length; i++) {
            if (i == 0) {
                args[i] = monitor;
            } else if (p[i] == Class.class && !classDone) {
                args[i] = RawXml.class;
                classDone = true;
            } else if (classDone && !bodyDone && !p[i].isArray() && p[i].isInstance(payload)) {
                args[i] = payload;
                bodyDone = true;
            } else if (classDone && !bodyDone && p[i].isArray() && i == p.length - 1
                    && p[i].getComponentType() == Object.class) {
                Object[] arr = new Object[] { payload }; // post(..., Class, Object...)
                args[i] = arr;
                bodyDone = true;
            } else if (p[i].isArray() && i == p.length - 1) {
                args[i] = java.lang.reflect.Array.newInstance(p[i].getComponentType(), 0);
            } else if (!classDone && p[i].isInstance(headers)) {
                args[i] = headers; // Accept header
            } else {
                return null;
            }
        }
        return classDone && bodyDone ? args : null;
    }

    /**
     * Builds an IHeaders object containing "Accept: ...". ADT ships a HeadersFactory next to IHeaders
     * (newHeaders(), newField(name, values...)); everything is located by shape so small API differences don't matter.
     */
    private static Object acceptHeaders(Class<?> headersType, String accept) throws Exception {
        List<String> factories = new ArrayList<>();
        factories.add(headersType.getPackage().getName() + ".HeadersFactory");
        factories.add("com.sap.adt.communication.message.HeadersFactory");
        factories.add("com.sap.adt.communication.resources.HeadersFactory");
        StringBuilder seen = new StringBuilder();
        for (String fname : factories) {
            Class<?> f;
            try {
                f = cls(fname);
            } catch (ClassNotFoundException e) {
                continue;
            }
            seen.append(fname).append(": ").append(staticSignatures(f)).append(". ");
            Object headers = null;
            for (Method m : f.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0
                        && headersType.isAssignableFrom(m.getReturnType())) {
                    headers = m.invoke(null);
                    break;
                }
            }
            if (headers == null) continue;
            if (addAccept(f, headers, accept)) return headers;
        }
        throw new NoSuchMethodException("No way found to build headers. IHeaders = " + headersType.getName()
                + " with methods " + allSignatures(headersType) + ". Factories: " + seen);
    }

    /** Adds the Accept field, either directly (add/set(String, String)) or via a factory-made field object. */
    private static boolean addAccept(Class<?> factory, Object headers, String accept) throws Exception {
        for (Method m : publicMethods(headers.getClass())) {
            Class<?>[] p = m.getParameterTypes();
            String n = m.getName().toLowerCase();
            if ((n.startsWith("add") || n.startsWith("set") || n.startsWith("put")) && p.length == 2
                    && p[0] == String.class && (p[1] == String.class || p[1] == String[].class)) {
                invoke(m, headers, "Accept", p[1] == String.class ? accept : new String[] { accept });
                return true;
            }
        }
        for (Method nf : factory.getMethods()) {
            Class<?>[] p = nf.getParameterTypes();
            if (!Modifier.isStatic(nf.getModifiers()) || p.length != 2 || p[0] != String.class) continue;
            Object field;
            if (p[1] == String.class) field = nf.invoke(null, "Accept", accept);
            else if (p[1] == String[].class) field = nf.invoke(null, "Accept", new String[] { accept });
            else continue;
            if (field == null) continue;
            for (Method m : publicMethods(headers.getClass())) {
                String n = m.getName().toLowerCase();
                if ((n.startsWith("add") || n.startsWith("set") || n.startsWith("put")) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isInstance(field)) {
                    invoke(m, headers, field);
                    return true;
                }
            }
        }
        return false;
    }

    private static String staticSignatures(Class<?> c) {
        return Arrays.stream(c.getMethods()).filter(m -> Modifier.isStatic(m.getModifiers()))
                .map(m -> m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName)
                        .collect(Collectors.joining(", ", "(", ")")))
                .distinct().collect(Collectors.joining("; "));
    }

    private static String allSignatures(Class<?> c) {
        return Arrays.stream(c.getMethods()).filter(m -> m.getDeclaringClass() != Object.class)
                .map(m -> m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName)
                        .collect(Collectors.joining(", ", "(", ")")))
                .distinct().collect(Collectors.joining("; "));
    }

    /** IContentHandler implemented with a dynamic proxy, so we don't need ADT's jars at compile time. */
    private static Object handler(Class<?> handlerType, String contentType, Class<?> dataType) {
        return Proxy.newProxyInstance(AdtBridge.class.getClassLoader(), new Class<?>[] { handlerType },
                (proxy, m, args) -> {
                    switch (m.getName()) {
                        case "getSupportedContentType":
                            return contentType;
                        case "getSupportedDataType":
                            return dataType;
                        case "serialize": {
                            return messageBody(contentType, ((Body) args[0]).bytes);
                        }
                        case "deserialize": {
                            Object content = call(args[0], "getContent");
                            return new RawXml(readAll((InputStream) content));
                        }
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        case "toString":
                            return "DdicBuilderHandler[" + contentType + "]";
                        default:
                            return defaultValue(m.getReturnType());
                    }
                });
    }

    static Object messageBody(String contentType, byte[] bytes) throws Exception {
        try {
            return cls(BYTE_BODY).getConstructor(String.class, byte[].class).newInstance(contentType, bytes);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            Class<?> bodyType = cls(MESSAGE_BODY);
            return Proxy.newProxyInstance(AdtBridge.class.getClassLoader(), new Class<?>[] { bodyType },
                    (proxy, m, args) -> {
                        switch (m.getName()) {
                            case "getContent":
                                return new ByteArrayInputStream(bytes);
                            case "getContentType":
                                return contentType;
                            case "getContentLength":
                                return m.getReturnType() == int.class ? (Object) bytes.length : (Object) (long) bytes.length;
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "equals":
                                return proxy == args[0];
                            case "toString":
                                return "DdicBuilderBody[" + contentType + "]";
                            default:
                                return defaultValue(m.getReturnType());
                        }
                    });
        }
    }

    // ------------------------------------------------------------------ reflection helpers

    static Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, true, AdtBridge.class.getClassLoader());
    }

    static Object call(Object target, String name) throws Exception {
        if (target == null) throw new IllegalStateException("null target for " + name + "()");
        return invoke(method(target, name, 0, -1, null), target);
    }

    /** Finds a public method; optionally checks that parameter #argIndex accepts argType. */
    private static Method method(Object target, String name, int params, int argIndex, Class<?> argType)
            throws NoSuchMethodException {
        for (Method m : publicMethods(target.getClass())) {
            if (!m.getName().equals(name) || m.getParameterCount() != params) continue;
            if (argIndex >= 0 && argType != null && !m.getParameterTypes()[argIndex].isAssignableFrom(argType)) continue;
            return m;
        }
        throw new NoSuchMethodException(name + " with " + params + " parameter(s) on " + target.getClass().getName()
                + ". Available: " + signatures(target.getClass(), name));
    }

    /** Finds a public method whose parameter types accept exactly these arguments (null fits any object type). */
    static Method compatible(Object target, String name, Object... args) throws NoSuchMethodException {
        for (Method m : publicMethods(target.getClass())) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            Class<?>[] p = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < p.length && ok; i++) {
                ok = args[i] == null ? !p[i].isPrimitive() : box(p[i]).isInstance(args[i]);
            }
            if (ok) return m;
        }
        StringBuilder types = new StringBuilder();
        for (Object a : args) types.append(types.length() > 0 ? ", " : "").append(a == null ? "null" : a.getClass().getName());
        throw new NoSuchMethodException(name + "(" + types + ") on " + target.getClass().getName()
                + ". Available: " + signatures(target.getClass(), name));
    }

    private static Class<?> box(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == boolean.class) return Boolean.class;
        if (c == double.class) return Double.class;
        if (c == float.class) return Float.class;
        if (c == short.class) return Short.class;
        if (c == byte.class) return Byte.class;
        return Character.class;
    }

    static String signature(Method m) {
        return m.getDeclaringClass().getSimpleName() + "." + m.getName() + Arrays.stream(m.getParameterTypes())
                .map(Class::getName).collect(Collectors.joining(", ", "(", ")"));
    }

    /** Public methods, preferring ones declared on public types (internal impl classes are often not public). */
    static List<Method> publicMethods(Class<?> c) {
        List<Method> preferred = new ArrayList<>();
        List<Method> others = new ArrayList<>();
        Set<Class<?>> types = new LinkedHashSet<>();
        collectTypes(c, types);
        for (Class<?> t : types) {
            for (Method m : t.getMethods()) {
                if (Modifier.isPublic(m.getDeclaringClass().getModifiers())) preferred.add(m);
                else others.add(m);
            }
        }
        preferred.addAll(others);
        return preferred;
    }

    private static void collectTypes(Class<?> c, Set<Class<?>> out) {
        if (c == null || !out.add(c)) return;
        for (Class<?> i : c.getInterfaces()) collectTypes(i, out);
        collectTypes(c.getSuperclass(), out);
    }

    static Object invoke(Method m, Object target, Object... args) throws Exception {
        try {
            if (!Modifier.isPublic(m.getDeclaringClass().getModifiers())) m.setAccessible(true);
            return m.invoke(target, args);
        } catch (IllegalArgumentException e) {
            StringBuilder types = new StringBuilder();
            for (Object a : args) types.append(types.length() > 0 ? ", " : "").append(a == null ? "null" : a.getClass().getName());
            throw new ArgumentMismatch(e.getMessage() + " calling " + signature(m) + " with (" + types + ")", e);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception) throw (Exception) c;
            if (c instanceof Error) throw (Error) c;
            throw e;
        }
    }

    static String signatures(Class<?> c, String name) {
        return publicMethods(c).stream().filter(m -> m.getName().equals(name))
                .map(m -> m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName)
                        .collect(Collectors.joining(", ", "(", ")")))
                .distinct().collect(Collectors.joining("; "));
    }

    private static Object defaultValue(Class<?> t) {
        if (!t.isPrimitive() || t == void.class) return null;
        if (t == boolean.class) return false;
        if (t == char.class) return '\0';
        if (t == long.class) return 0L;
        if (t == float.class) return 0f;
        if (t == double.class) return 0d;
        if (t == int.class) return 0;
        if (t == short.class) return (short) 0;
        return (byte) 0;
    }

    private static String str(Object o) { return o == null ? "" : o.toString().trim(); }

    static byte[] readAll(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** Readable message; includes the root cause, which usually holds SAP's error text. */
    public static String describe(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        Set<Throwable> seen = new LinkedHashSet<>();
        while (cur != null && seen.add(cur)) {
            String msg = cur.getLocalizedMessage();
            if (sb.length() > 0) sb.append("\n  caused by: ");
            sb.append(cur.getClass().getSimpleName());
            if (msg != null && !msg.isBlank()) sb.append(": ").append(msg.trim());
            cur = cur.getCause();
        }
        return sb.toString();
    }
}
