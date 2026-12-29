package com.ddicbuilder.adt.adt;

/** One open ABAP project in the workspace. */
public final class AdtSystem {
    public final String projectName;
    public final String destinationId;
    public final String sid;
    public final String client;
    /** Logon user as ADT knows it (upper case); may be empty. */
    public final String user;
    final Object abapProject;

    AdtSystem(String projectName, String destinationId, String sid, String client, String user, Object abapProject) {
        this.user = user == null ? "" : user;
        this.projectName = projectName;
        this.destinationId = destinationId;
        this.sid = sid == null ? "" : sid;
        this.client = client == null ? "" : client;
        this.abapProject = abapProject;
    }

    /** ACA/900, or the project name if SID/client are unknown. */
    public String label() {
        if (sid.isEmpty()) return projectName;
        return client.isEmpty() ? sid : sid + "/" + client;
    }

    /** ACA/900 matches "ACA/900" and "ACA"; anything else must equal the label or the project name. */
    public boolean matches(String token) {
        String t = token.trim().toUpperCase();
        if (t.isEmpty()) return true;
        return t.equals(label().toUpperCase()) || t.equals(sid.toUpperCase()) || t.equalsIgnoreCase(projectName);
    }

    @Override
    public String toString() { return label() + "  (" + projectName + ")"; }
}
