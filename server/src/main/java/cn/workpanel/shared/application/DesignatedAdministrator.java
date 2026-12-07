package cn.workpanel.shared.application;

/** Configured, active management account; holding the ADMIN role alone is insufficient. */
public interface DesignatedAdministrator {
    boolean allows(String company, String user);
}
