package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository;
import cn.workpanel.shared.application.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class MemberValueAudit {
    public record Filter(String customerId,String actorId,String kind,LocalDate from,LocalDate to) {
        private void validate() {
            if((kind!=null&&!kind.isBlank()&&!Set.of("CREDIT","OPENING_USED","DEBIT","REVERSAL").contains(kind))
                ||(from!=null&&to!=null&&to.isBefore(from)))throw ApiError.bad("INVALID_FILTER","日期范围或交易类型无效");
        }
    }
    private final CurrentActors actors;
    private final DesignatedAdministrator admin;
    private final MemberValueRepository ledger;
    private static final List<String> COLUMNS=List.of("id","customerId","customerName","kind","amount","balanceBefore",
        "balanceAfter","actorId","actorName","businessAt","createdAt","content","quantity","reason","orderNo","reversalOf","reconciliationSource","evidenceRef");
    public MemberValueAudit(CurrentActors actors,DesignatedAdministrator admin,MemberValueRepository ledger){
        this.actors=actors;this.admin=admin;this.ledger=ledger;
    }
    private List<Map<String,Object>> read(Actor request,Filter filter,int cursor,int count){
        var a=actors.fresh(request);
        if(!admin.allows(a.company(),a.id()))throw ApiError.forbidden();
        filter.validate();
        return ledger.audit(a,filter.customerId(),filter.actorId(),filter.kind(),filter.from(),filter.to(),cursor,count);
    }
    public Map<String,Object> accounts(Actor request,String search,int cursor,int limit){
        var a=actors.fresh(request);
        if(!admin.allows(a.company(),a.id()))throw ApiError.forbidden();
        Business.page(cursor,limit);
        if(search.isBlank()||search.length()>100||limit>20)throw ApiError.bad("INVALID_FILTER","关键词须为1至100字，每页最多20条");
        return ledger.accounts(a,search.trim(),cursor,limit);
    }
    public Map<String,Object> detail(Actor request,String customer,int cursor,int limit){
        var a=actors.fresh(request);
        if(!admin.allows(a.company(),a.id()))throw ApiError.forbidden();
        Business.page(cursor,limit);
        var account=ledger.account(a,customer);
        var person=new LinkedHashMap<String,Object>();
        for(String k:List.of("customerId","customerName","externalMemberId","phone","expiresOn"))person.put(k,account.remove(k));
        var rows=ledger.activities(a,customer,null,cursor,limit);
        long count=account.get("activityCount") instanceof Number n?n.longValue():0;
        var result=new LinkedHashMap<String,Object>();
        result.put("customer",person);result.put("ledger",account);result.put("activities",rows);
        result.put("totalActivities",count);result.put("nextCursor",(long)cursor+rows.size()<count?cursor+rows.size():null);
        return result;
    }
    public List<Map<String,Object>> page(Actor a,Filter filter,int cursor,int limit){
        if(cursor<0||limit<1||limit>100)throw ApiError.bad("INVALID_PAGE","分页参数无效");
        return read(a,filter,cursor,limit);
    }
    public SpreadsheetFiles.File export(Actor a,Filter filter,String format){
        var rows=read(a,filter,0,2001);
        if(rows.size()>2000)throw ApiError.bad("EXPORT_TOO_LARGE","超过2000条，请缩小筛选范围");
        return SpreadsheetFiles.write("会员权益流水",format,
            List.of("交易编号","客户编号","客户","类型","金额","扣前余额","扣后余额","经办人编号","经办人","业务时间","记账时间","内容","数量","原因","来源单号","原交易","差额来源批次","外部逐笔凭据"),
            rows.stream().map(r->COLUMNS.stream().map(k->Objects.toString(r.get(k),"")).toList()).toList());
    }
}
