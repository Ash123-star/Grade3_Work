package cn.workpanel.module.customer.api;

import cn.workpanel.core.Actor;

/** 附件模块访问客户跟进文件的服务端权限契约；不返回私有文件地址。 */
public interface CustomerProgressFileAccess {
    boolean bound(String company,String attachmentId);
    /** 实时刷新身份并校验跟进可见性；不存在/撤权/跨公司404，账号不可用403。 */
    void requireRead(Actor actor,String attachmentId);
}
