package cn.workpanel.shared.application;

/** Current company ADMIN with active status and initial password changed. */
public interface DesignatedAdministrator {
    boolean allows(String company, String user);
}
