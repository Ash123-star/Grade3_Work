package cn.workpanel.module.customer.domain;

import cn.workpanel.core.ApiError;
import java.util.*;

public final class CustomerOperations {
    private CustomerOperations() {}

    public enum Filter {
        ALL, NEW, VIP, NORMAL, INDIVIDUAL, ENTERPRISE, LEDGER,
        LEAD, PROSPECT, ACTIVE_CUSTOMER, AT_RISK, ARCHIVED,
        DUE, LATE, SILENT15, SILENT30, BIRTHS, OWNER,
        FOLLOW, QUIET, BIRTHDAY;

        public boolean reminder() { return this==FOLLOW || this==QUIET || this==BIRTHDAY; }
    }
    public record Reminder(String id, Filter category, String occurrence, Integer version, Boolean handled) {
        public void validate() {
            if(invalid(id)||category==null||!category.reminder()||invalid(occurrence)||version==null||version<0||handled==null)
                throw ApiError.bad("INVALID_REMINDER","提醒参数不完整");
        }
    }
    public record Selection(String id, Integer version) {}
    public record Handoff(String source, String recipient, String reason, List<Selection> customers) {
        public void validate() {
            if(invalid(source)||invalid(recipient)||source.equals(recipient))
                throw ApiError.bad("INVALID_RECIPIENT","请选择不同的原员工与接收人");
            if(invalid(reason)||reason.length()>200)
                throw ApiError.bad("INVALID_REASON","请填写不超过 200 字的交接原因");
            if(customers==null||customers.isEmpty()||customers.size()>500)
                throw ApiError.bad("INVALID_BATCH","每次交接 1 至 500 位客户");
            var ids=new HashSet<String>();
            for(var c:customers) {
                if(c==null||invalid(c.id())||!ids.add(c.id())||c.version()==null||c.version()<1)
                    throw ApiError.bad("INVALID_SELECTION","客户重复或缺少有效版本");
            }
        }
    }
    private static boolean invalid(String s) { return s==null||s.isBlank()||s.length()>256||s.indexOf(0)>=0; }
}
