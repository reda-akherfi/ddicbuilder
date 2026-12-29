package com.ddicbuilder.adt.ddic;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.PlanItem.Kind;
import com.ddicbuilder.adt.model.PlanItem.Status;

/**
 * The run, without any UI: check against SAP, then create, activate and verify.
 * Domains go first (data elements may use them), each group is activated in one call,
 * and the end state is read back with SQL rather than trusted from the answers.
 */
public final class Builder {

    /** Sends one POST over the ADT connection. */
    public interface Poster {
        byte[] post(String uri, String contentType, String accept, byte[] body) throws Exception;

        /** True if the error is a 406/415: the system does not know this media type version. */
        boolean mediaTypeRefused(Exception e);

        String describe(Throwable t);
    }

    public interface Listener {
        void changed(PlanItem item);

        void log(String line);

        /** Structured record for the run log. */
        default void event(String kind, PlanItem item, String detail) {}
    }

    private final SqlChecks.Runner sql;
    private final Listener out;

    public Builder(SqlChecks.Runner sql, Listener out) {
        this.sql = sql;
        this.out = out;
    }

    // ------------------------------------------------------------------ check

    /** Marks objects that exist, and objects whose package, transport or domain is not usable. */
    public void check(Validator.Result res) throws Exception {
        List<String> domNames = new ArrayList<>();
        List<String> dtelNames = new ArrayList<>();
        Set<String> packages = new LinkedHashSet<>();
        Set<String> transports = new LinkedHashSet<>();
        boolean anyDdic = false;
        for (PlanItem it : res.items) {
            if (it.kind == Kind.TEXT) continue;
            anyDdic = true;
            if (it.kind == Kind.DOMAIN) domNames.add(it.name());
            else dtelNames.add(it.name());
            if (it.status != Status.READY) continue;
            packages.add(it.packageName);
            if (!it.transport.isEmpty()) transports.add(it.transport);
        }
        Set<String> allDomains = new LinkedHashSet<>(domNames);
        allDomains.addAll(res.externalDomains);

        if (anyDdic) {
            out.log("Checking " + allDomains.size() + " domain name(s), " + dtelNames.size() + " data element name(s), "
                    + packages.size() + " package(s), " + transports.size() + " transport(s) in SAP...");
        }
        Map<String, String> domV = SqlChecks.domainVersions(sql, allDomains);
        Map<String, String> dtelV = SqlChecks.dataElementVersions(sql, dtelNames);
        Set<String> names = new LinkedHashSet<>(domNames);
        names.addAll(dtelNames);
        Map<String, String> dir = SqlChecks.directory(sql, names);
        List<String> pkgs = SqlChecks.existingPackages(sql, packages);
        Map<String, String[]> trs = SqlChecks.transports(sql, transports);

        for (PlanItem it : res.items) {
            if (it.status == Status.INVALID || it.kind == Kind.TEXT) continue;
            String versions = (it.kind == Kind.DOMAIN ? domV : dtelV).getOrDefault(it.name(), "");
            String pkg = dir.get(it.tadirObject() + " " + it.name());
            if (!versions.isEmpty() || pkg != null) {
                it.status = Status.EXISTS;
                it.message = "Already exists" + (pkg != null && !pkg.isEmpty() ? " in package " + pkg : "")
                        + (versions.equals("N") ? " (inactive only)" : "") + "; left unchanged.";
                continue;
            }
            if (it.status != Status.READY) continue;
            if (!pkgs.contains(it.packageName)) {
                it.status = Status.INVALID;
                it.errors.add("Package " + it.packageName + " does not exist in this system.");
                continue;
            }
            if (!it.transport.isEmpty()) {
                String[] tr = trs.get(it.transport);
                if (tr == null) {
                    it.status = Status.INVALID;
                    it.errors.add("Transport " + it.transport + " does not exist in this system.");
                    continue;
                }
                if (!"D".equals(tr[0]) && !"L".equals(tr[0])) {
                    it.status = Status.INVALID;
                    it.errors.add("Transport " + it.transport + " is not modifiable (status " + tr[0] + ", probably released).");
                    continue;
                }
                if (!tr[2].isEmpty()) {
                    it.warnings.add(it.transport + " is a task of request " + tr[2] + "; SAP normally expects the request number.");
                }
            }
            if (it.kind == Kind.DATA_ELEMENT && res.externalDomains.contains(it.dataElement.domain)) {
                String v = domV.getOrDefault(it.dataElement.domain, "");
                if (v.isEmpty()) {
                    it.status = Status.BLOCKED;
                    it.message = "Domain " + it.dataElement.domain + " does not exist in this system and is not on the Domains sheet.";
                } else if (!v.contains("A")) {
                    it.warnings.add("Domain " + it.dataElement.domain + " exists only inactive; activation will fail until it is active.");
                }
            }
        }
        // a data element on a sheet domain that already exists is fine; one whose sheet domain is now INVALID is blocked
        Map<String, PlanItem> doms = domainsByName(res.items);
        for (PlanItem it : res.items) {
            if (it.kind != Kind.DATA_ELEMENT || it.status != Status.READY) continue;
            PlanItem d = doms.get(it.dataElement.domain);
            if (d != null && (d.status == Status.INVALID || d.status == Status.BLOCKED)) {
                it.status = Status.BLOCKED;
                it.message = "Its domain " + d.name() + " cannot be created (row " + d.row() + ").";
            }
        }
        com.ddicbuilder.adt.text.TextChecks.check(res.items, sql, out);
        for (PlanItem it : res.items) out.changed(it);
    }

    // ------------------------------------------------------------------ run

    /**
     * Domains, then data elements, then SO10 texts (independent of the others: a failed domain doesn't stop a text).
     * texts may be null when there are none.
     */
    public void run(List<PlanItem> items, Poster poster, BooleanSupplier cancelled,
            com.ddicbuilder.adt.text.So10Runner texts) throws Exception {
        List<PlanItem> doms = new ArrayList<>();
        List<PlanItem> dtels = new ArrayList<>();
        for (PlanItem it : items) {
            if (it.status != Status.READY || it.kind == Kind.TEXT) continue;
            (it.kind == Kind.DOMAIN ? doms : dtels).add(it);
        }
        Map<String, PlanItem> domByName = domainsByName(items);

        createAll(doms, poster, cancelled);
        activate(doms, poster, "domain");

        for (PlanItem it : dtels) {
            PlanItem d = domByName.get(it.dataElement.domain);
            if (d != null && d.status == Status.FAILED) {
                it.status = Status.BLOCKED;
                it.message = "Not created: its domain " + d.name() + " could not be created.";
                out.changed(it);
                out.event("blocked", it, it.message);
            }
        }
        createAll(dtels, poster, cancelled);
        activate(dtels, poster, "data element");

        verify(items);

        if (texts != null) texts.run(items, cancelled);
    }

    private void createAll(List<PlanItem> items, Poster poster, BooleanSupplier cancelled) {
        for (PlanItem it : items) {
            if (it.status != Status.READY) continue;
            if (cancelled.getAsBoolean()) {
                it.message = "Cancelled before it was sent.";
                out.changed(it);
                continue;
            }
            List<String> types = it.kind == Kind.DOMAIN ? DdicXml.DOMAIN_TYPES : DdicXml.DATA_ELEMENT_TYPES;
            String base = it.kind == Kind.DOMAIN ? DdicXml.DOMAINS : DdicXml.DATA_ELEMENTS;
            String uri = base + (it.transport.isEmpty() ? "" : "?corrNr=" + it.transport);
            byte[] body = it.xml.getBytes(StandardCharsets.UTF_8);
            Exception last = null;
            for (String type : types) {
                try {
                    poster.post(uri, type, type + ", application/xml", body);
                    last = null;
                    break;
                } catch (Exception e) {
                    last = e;
                    if (!poster.mediaTypeRefused(e)) break;
                    out.log("  " + type + " not supported by this system, trying the older format...");
                }
            }
            if (last == null) {
                it.status = Status.CREATED;
                it.message = "Created (inactive)" + (it.transport.isEmpty() ? "" : " on " + it.transport) + ".";
                out.log("Created " + it.typeLabel().toLowerCase() + " " + it.name());
                out.event("created", it, it.message);
            } else {
                it.status = Status.FAILED;
                it.message = "SAP refused it: " + poster.describe(last);
                out.log("FAILED " + it.typeLabel().toLowerCase() + " " + it.name() + ": " + poster.describe(last));
                out.event("create-failed", it, poster.describe(last));
            }
            out.changed(it);
        }
        recheckFailed(items);
    }

    /**
     * A create that "failed" may still have created the object (e.g. SAP answered in a format ADT could not
     * hand back). If the dictionary has it, treat it as created so it gets activated, instead of reporting a failure.
     */
    private void recheckFailed(List<PlanItem> items) {
        List<String> names = new ArrayList<>();
        for (PlanItem it : items) if (it.status == Status.FAILED) names.add(it.name());
        if (names.isEmpty()) return;
        try {
            boolean domains = items.get(0).kind == Kind.DOMAIN;
            Map<String, String> v = domains ? SqlChecks.domainVersions(sql, names) : SqlChecks.dataElementVersions(sql, names);
            for (PlanItem it : items) {
                if (it.status != Status.FAILED || !v.containsKey(it.name())) continue;
                it.status = Status.CREATED;
                it.message = "Created (SAP's answer could not be read: " + it.message + ")";
                out.log("  " + it.name() + " exists after all; continuing with it.");
                out.event("created-after-error", it, it.message);
                out.changed(it);
            }
        } catch (Exception e) {
            out.log("  Could not re-check the failed objects: " + e.getMessage());
        }
    }

    private void activate(List<PlanItem> items, Poster poster, String what) {
        List<PlanItem> created = new ArrayList<>();
        List<String[]> refs = new ArrayList<>();
        for (PlanItem it : items) {
            if (it.status != Status.CREATED) continue;
            created.add(it);
            refs.add(new String[] { it.objectUri, it.name() });
        }
        if (created.isEmpty()) return;
        out.log("Activating " + created.size() + " " + what + "(s)...");
        try {
            byte[] answer = poster.post(Activation.PATH, "application/xml", "application/xml",
                    DdicXml.activation(refs).getBytes(StandardCharsets.UTF_8));
            Activation a = Activation.parse(answer);
            for (Activation.Message m : a.messages) out.log("  " + m);
            for (PlanItem it : created) {
                List<String> texts = new ArrayList<>();
                for (Activation.Message m : a.about(it.name(), it.objectUri)) {
                    if (m.error() || "W".equals(m.type)) texts.add(m.type + ": " + m.text);
                }
                if (!texts.isEmpty()) it.message = String.join("  ", texts);
                out.event("activation", it, a.success() ? "ok" : String.join("; ", texts));
            }
            if (!a.success()) out.log("  Activation reported problems; the state is checked next.");
        } catch (Exception e) {
            out.log("  Activation call failed: " + poster.describe(e));
            for (PlanItem it : created) {
                it.message = "Activation call failed: " + poster.describe(e);
                out.event("activation-failed", it, it.message);
            }
        }
    }

    /** Reads DD01L/DD04L: an active version means done; only an inactive one means activation did not work. */
    private void verify(List<PlanItem> items) throws Exception {
        List<String> doms = new ArrayList<>();
        List<String> dtels = new ArrayList<>();
        for (PlanItem it : items) {
            if (it.status != Status.CREATED || it.kind == Kind.TEXT) continue;
            (it.kind == Kind.DOMAIN ? doms : dtels).add(it.name());
        }
        if (doms.isEmpty() && dtels.isEmpty()) return;
        out.log("Verifying in the dictionary tables...");
        Map<String, String> dv = SqlChecks.domainVersions(sql, doms);
        Map<String, String> ev = SqlChecks.dataElementVersions(sql, dtels);
        for (PlanItem it : items) {
            if (it.status != Status.CREATED) continue;
            String v = (it.kind == Kind.DOMAIN ? dv : ev).getOrDefault(it.name(), "");
            if (v.contains("A") && !v.contains("N")) {
                it.status = Status.ACTIVE;
                it.message = "Created and active" + (it.transport.isEmpty() ? "" : " (on " + it.transport + ")") + ".";
            } else if (v.contains("A")) {
                it.status = Status.INACTIVE;
                it.message = "Active version exists, but an inactive version is left over. " + it.message;
            } else if (v.contains("N")) {
                it.status = Status.INACTIVE;
                it.message = "Created but NOT active. " + (it.message.startsWith("Created") ? "" : it.message)
                        + " Open it in Eclipse and activate (Ctrl+F3) to see SAP's reason.";
            } else {
                it.status = Status.FAILED;
                it.message = "SAP accepted the request, but the object is not in the dictionary. " + it.message;
            }
            out.event("verified", it, it.status + " " + v);
            out.changed(it);
        }
    }

    private static Map<String, PlanItem> domainsByName(List<PlanItem> items) {
        Map<String, PlanItem> m = new HashMap<>();
        for (PlanItem it : items) if (it.kind == Kind.DOMAIN) m.putIfAbsent(it.name(), it);
        return m;
    }
}
