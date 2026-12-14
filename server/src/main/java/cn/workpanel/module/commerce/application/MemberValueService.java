package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.domain.MemberValueImport;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository.Entry;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.shared.application.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class MemberValueService implements cn.workpanel.module.commerce.api.MemberValueProjection {
    private final MemberValueRepository ledger;
    private final MemberOrderSheetService sheets;
    private final CustomerSharingRepository sharing;
    private final CurrentActors actors;
    private final CommandKeys keys;
    private final DesignatedAdministrator admin;
    private final Db db;
    public MemberValueService(MemberValueRepository ledger,MemberOrderSheetService sheets,CustomerSharingRepository sharing,
                              CurrentActors actors,CommandKeys keys,DesignatedAdministrator admin,Db db){
        this.ledger=ledger;this.sheets=sheets;this.sharing=sharing;this.actors=actors;this.keys=keys;this.admin=admin;this.db=db;
    }
    private static ApiError conflict(String message){return new ApiError(409,"MEMBER_LEDGER_CONFLICT",message);}
    private void requireAdmin(Actor a){if(!admin.allows(a.company(),a.id()))throw ApiError.forbidden();}
    @Transactional
    public Map<String,Object> confirm(Actor request,String customer,String filename,byte[] file,MemberValueImport.Confirmation confirmation,String key){
        var a=actors.fresh(request);requireAdmin(a);
        var rows=MemberValueImport.sourceGroup(sheets.source(a,filename,file),confirmation);
        var prepared=MemberValueImport.reconcile(rows,confirmation);
        ledger.lockImport(a);ledger.lockCustomer(a,customer);a=actors.locked(a);requireAdmin(a);
        final Actor actor=a;String sha=Db.hash(file);
        return keys.execute(a,"MEMBER_VALUE_IMPORT",key,Map.of("customer",customer,"sha",sha,"decisions",confirmation),()->{
            boolean first=ledger.createAccount(actor,customer,prepared.expiresOn());
            if(first&&!confirmation.completeHistory())throw conflict("首次入账需确认该客户的历史完整");
            var previous=ledger.previousSource(actor,customer,sha,confirmation);
            if(!previous.isEmpty()){
                var old=previous.getFirst();if(!Boolean.TRUE.equals(old.get("same")))throw conflict("该文件已确认，不能改写原确认结果");
                return receipt(actor,customer,(String)old.get("id"),0,false,prepared);
            }
            String source=ledger.source(actor,customer,sha,confirmation.cutoffNote(),rows,confirmation,prepared.reportedUsed());
            BigDecimal balance=ledger.balance(actor,customer);int applied=0;
            for(var excluded:confirmation.orders()){
                if(!excluded.memberProduct()&&!ledger.findOrder(actor,excluded.orderNo()).isEmpty())
                    throw conflict("已入账订单变为排除项，须核对退款、归属或分类变化");
            }
            for(var credit:prepared.credits()){
                String hash=Db.hash(db.write(credit.evidence()));var old=ledger.findOrder(actor,credit.orderNo());
                if(!old.isEmpty()){
                    if(!customer.equals(old.getFirst().get("customer_id"))||!hash.equals(old.getFirst().get("order_hash")))throw conflict("同编号的归属或订单内容已变化，须人工核对");
                    continue;
                }
                var next=balance.add(credit.amount());
                ledger.append(actor,customer,new Entry("CREDIT",credit.amount(),balance,next,credit.orderedAt(),
                    Map.of("orderNo",credit.orderNo()),key,source,credit.orderNo(),hash,null));
                balance=next;applied++;
            }
            if(first){
                var used=prepared.reportedUsed();if(used.compareTo(balance)>0)throw conflict("期初累计已省超过已确认的有效会员实付，请补齐历史订单");
                var entry=ledger.append(actor,customer,new Entry("OPENING_USED",used,balance,balance.subtract(used),OffsetDateTime.now(),
                    Map.of("type","商城导入期初累计已用"),key,source,null,null,null));
                ledger.allocate(actor,customer,entry,used);
            }
            return receipt(actor,customer,source,applied,first,prepared);
        });
    }
    private Map<String,Object> receipt(Actor a,String customer,String source,int applied,boolean first,MemberValueImport prepared){
        var result=new LinkedHashMap<>(ledger.summary(a,customer));result.put("sourceId",source);result.put("applied",applied);
        result.put("openingCreated",first);result.put("sourceUsed",prepared.reportedUsed().toPlainString());
        return result;
    }
    private boolean canRead(Actor a,String customer,boolean details){
        if(admin.allows(a.company(),a.id())||"FOUNDER".equals(a.role()))return true;
        var grants=sharing.grants(a,customer);
        return details?grants.contains("collection:memberHistory"):
            grants.contains("collection:memberSummary")||grants.contains("collection:memberDebit");
    }
    @Override public Map<String,Object> visibleFields(Actor a,String customer,Set<String> grants){
        boolean privileged="FOUNDER".equals(a.role())||(a.admin()&&admin.allows(a.company(),a.id()));
        boolean history=privileged||grants.contains("collection:memberHistory");
        boolean amounts=privileged||grants.contains("collection:memberSummary")||grants.contains("collection:memberDebit");
        if(!history&&!amounts)return Map.of();
        return ledger.findSummary(a,customer).map(summary->{
            Map<String,Object> fields=new LinkedHashMap<>();
            if(history)fields.put("canReadMemberHistory",true);
            if(amounts){
                var projection=new LinkedHashMap<>(summary);
                projection.put("canDebit",grants.contains("collection:memberDebit")&&sharing.editable(a,customer).contains("collection:memberDebit"));
                fields.put("memberValue",projection);
            }
            return fields;
        }).orElseGet(Map::of);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> summary(Actor request,String customer){
        var a=actors.fresh(request);if(!canRead(a,customer,false))throw ApiError.forbidden();return ledger.summary(a,customer);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Map<String,Object>> history(Actor request,String customer,int cursor,int limit){
        var a=actors.fresh(request);if(!canRead(a,customer,true))throw ApiError.forbidden();
        if(cursor<0||limit<1||limit>100)throw ApiError.bad("INVALID_PAGE","分页参数无效");
        var rows=ledger.entries(a,customer,cursor,limit);
        if(!canRead(a,customer,false))for(var row:rows){
            row.remove("balanceBefore");row.remove("balanceAfter");
        }
        return rows;
    }
    public record Debit(String amount,OffsetDateTime businessAt,String type,String content,int quantity,String reason){}
    public record Feedback(String title,String amount,OffsetDateTime businessAt,String note){}
    @Transactional
    public Map<String,Object> appendFeedbackActivity(Actor request,String customer,Feedback input,String key){
        var initial=actors.fresh(request);requireAdmin(initial);
        if(input==null||!valid(input.title(),200)||input.businessAt()==null||input.note()!=null&&input.note().length()>500
            ||input.amount()==null||!input.amount().matches("\\d{1,8}(?:\\.\\d{1,2})?")||new BigDecimal(input.amount()).signum()<=0)
            throw ApiError.bad("INVALID_FEEDBACK","请核对活动名称、正数金额（最多两位小数）、时间及备注");
        ledger.lockCustomer(initial,customer);
        var a=actors.locked(initial);requireAdmin(a);
        var amount=new BigDecimal(input.amount()).setScale(2);
        return keys.execute(a,"MEMBER_FEEDBACK_APPEND",key,Map.of("customer",customer,"activity",input),()->{
            var summary=ledger.findSummary(a,customer).orElseThrow(()->new ApiError(409,"MEMBER_LEDGER_REQUIRED",
                "该客户尚未导入有效会员订单，请先通过文件导入录入订单"));
            var before=new BigDecimal(Db.str(summary,"balance"));
            var detail=Map.of("title",input.title().strip(),"content",input.title().strip(),
                "reason",Objects.toString(input.note(),"").strip(),"channel","WEB_FEEDBACK");
            var id=ledger.append(a,customer,new Entry("DEBIT",amount,before,before.subtract(amount),
                input.businessAt(),detail,key,null,null,null,null));
            ledger.allocate(a,customer,id,amount.min(before.max(BigDecimal.ZERO)));
            db.audit(a,"MEMBER_FEEDBACK_ADDED",id,null,Map.of("customerId",customer,"amount",amount),"追加反馈活动");
            return Map.of("ledger",ledger.account(a,customer),"activity",ledger.activities(a,customer,id,0,1).getFirst());
        });
    }
    private static boolean valid(String s,int max){return s!=null&&!s.isBlank()&&s.length()<=max;}
    @Transactional
    public Map<String,Object> debit(Actor request,String customer,Debit command,String key){
        return debit(request,customer,null,command,key);
    }
    @Transactional
    public Map<String,Object> debit(Actor request,String customer,String delivery,Debit command,String key){
        var initial=actors.fresh(request);requireDebit(initial,customer);
        ledger.lockCustomer(initial,customer);var a=actors.locked(initial);requireDebit(a,customer);
        if(delivery!=null)ledger.requireDelivery(a,customer,delivery);
        if(command==null||command.businessAt()==null||command.type()==null||!Set.of("ACTIVITY","SERVICE","GOODS","OTHER").contains(command.type())||
            !valid(command.content(),500)||!valid(command.reason(),500)||command.quantity()<1||command.quantity()>1000000)
            throw ApiError.bad("INVALID_DEBIT","须确认发生时间、类型、内容、数量及原因");
        var amount=MemberValueImport.money(command.amount());if(amount.signum()==0)throw ApiError.bad("INVALID_DEBIT","消费金额必须大于零");
        var payload=delivery==null?Map.of("customer",customer,"debit",command)
            :Map.of("customer",customer,"debit",command,"deliveryId",delivery);
        return keys.execute(a,"MEMBER_VALUE_DEBIT",key,payload,()->{
            var before=ledger.balance(a,customer);var after=before.subtract(amount);
            if(after.signum()<0)throw conflict("余额不足，未登记消费");
            requireDebit(a,customer);
            String id=ledger.append(a,customer,new Entry("DEBIT",amount,before,after,command.businessAt(),command,key,null,null,null,null));
            if(delivery!=null)ledger.linkDelivery(a,customer,delivery,id);
            ledger.allocate(a,customer,id,amount);
            return Map.of("id",id,"balance",after.toPlainString());
        });
    }
    private void requireDebit(Actor a,String customer){
        if(!sharing.editable(a,customer).contains("collection:memberDebit"))throw ApiError.forbidden();
    }
    @Transactional
    public Map<String,Object> reverse(Actor request,String customer,String debit,String reason,String key){
        var initial=actors.fresh(request);requireAdmin(initial);
        ledger.lockCustomer(initial,customer);var a=actors.locked(initial);requireAdmin(a);
        if(!valid(reason,500))throw ApiError.bad("INVALID_REVERSAL","冲正须填写原因，最多500字");
        return keys.execute(a,"MEMBER_VALUE_REVERSE",key,Map.of("customer",customer,"id",debit,"reason",reason),()->{
            var original=ledger.debit(a,customer,debit);if(Boolean.TRUE.equals(original.get("reversed")))throw conflict("此消费已冲正");
            var amount=(BigDecimal)original.get("amount");var before=ledger.balance(a,customer);var after=before.add(amount);
            String id=ledger.append(a,customer,new Entry("REVERSAL",amount,before,after,OffsetDateTime.now(),Map.of("reason",reason),key,null,null,null,debit));
            ledger.reverseAllocation(a,customer,id,debit);
            ledger.reverseDelivery(a,customer,debit,id);
            return Map.of("id",id,"balance",after.toPlainString());
        });
    }
}
