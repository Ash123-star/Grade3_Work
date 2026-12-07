package cn.workpanel.module.commerce.domain;

import cn.workpanel.core.ApiError;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** One identified customer and an explicit decision for every order in that customer's extract. */
public record MemberValueImport(List<Credit> credits, BigDecimal reportedUsed, LocalDate expiresOn) {
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberValueOrderDecision")
    public record Decision(String orderNo, Boolean memberProduct, String memberPaid) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberValueConfirmation")
    public record Confirmation(boolean completeHistory, String cutoffNote, List<Decision> orders,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Snapshot snapshot) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberValueSnapshotDecision")
    public record Snapshot(String openingUsed,String expiresOn,String reason) {}
    public record Credit(String orderNo, BigDecimal amount, OffsetDateTime orderedAt, List<String> evidence) {}
    private static final Set<String> PAID=Set.of("已支付","支付成功","PAID");
    private static final Set<String> VALID=Set.of("已完成","完成","已支付","待发货","已发货","待收货","COMPLETED","PAID");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME=new DateTimeFormatterBuilder().append(DATE).appendPattern("'T'H:mm[:ss]")
        .optionalStart().appendFraction(java.time.temporal.ChronoField.NANO_OF_SECOND,0,9,true).optionalEnd()
        .toFormatter().withResolverStyle(ResolverStyle.STRICT);
    private static ApiError invalid(String message){return ApiError.bad("MEMBER_CONFIRMATION_INVALID",message);}
    public static BigDecimal money(String text){
        if(text==null||!text.matches("[0-9]{1,14}(\\.[0-9]{1,2})?"))throw invalid("金额须为非负十进制文本，最多两位小数");
        return new BigDecimal(text).setScale(2);
    }
    private static OffsetDateTime ordered(String value){
        String v=value.replace('/','-').replace(' ','T');
        try{return OffsetDateTime.parse(v);}catch(DateTimeException ignored){}
        ZoneId zone=ZoneId.of("Asia/Shanghai");
        try{return LocalDateTime.parse(v,TIME).atZone(zone).toOffsetDateTime();}catch(DateTimeException ignored){}
        try{return LocalDate.parse(v,DATE).atStartOfDay(zone).toOffsetDateTime();}catch(DateTimeException e){throw invalid("请核对下单时间");}
    }
    /** Order decisions identify one complete source group, never an implicit CRM customer. */
    public static List<MemberOrderSheet.Source> sourceGroup(List<MemberOrderSheet.Source> all,Confirmation confirm){
        if(confirm==null||confirm.orders()==null||confirm.orders().isEmpty()||confirm.orders().size()>500)
            throw invalid("请核对一个来源用户的完整订单组");
        Set<String> wanted=new HashSet<>();
        for(var d:confirm.orders()){
            if(d==null||d.orderNo()==null||d.orderNo().isBlank()||!wanted.add(d.orderNo()))throw invalid("订单编号缺失或重复");
        }
        String name=null;
        for(var row:all){
            String user=row.text("用户名称");
            if(user.isBlank())throw invalid("来源含无法确定分组的空白用户名，请先核对原表");
            if(!wanted.contains(row.text("订单编号")))continue;
            if(name!=null&&!name.equals(user))throw invalid("同一确认不能包含不同来源用户或跨组重号");
            name=user;
        }
        if(name==null)throw invalid("所选来源组不存在");
        String selected=name;
        return all.stream().filter(r->r.text("用户名称").equals(selected)).toList();
    }
    public static MemberValueImport reconcile(List<MemberOrderSheet.Source> rows,Confirmation confirm){
        if(confirm==null||confirm.cutoffNote()==null||confirm.cutoffNote().isBlank()||confirm.cutoffNote().length()>500||
           confirm.orders()==null||confirm.orders().isEmpty()||confirm.orders().size()>500)throw invalid("请说明数据截止范围并核对每笔订单");
        Snapshot snapshot=confirm.snapshot();
        if(snapshot!=null&&(snapshot.reason()==null||snapshot.reason().isBlank()||snapshot.reason().length()>500||
            snapshot.expiresOn()==null))throw invalid("人工核对须明确填写累计已省、期限（可留空）及依据");
        Map<String,Decision> byOrder=new HashMap<>();
        for(var d:confirm.orders())if(d==null||d.memberProduct()==null||d.orderNo()==null||byOrder.putIfAbsent(d.orderNo(),d)!=null)throw invalid("须明确分类每笔订单且编号不可重复");
        Map<Integer,MemberOrderSheet.Source> byRow=new HashMap<>();rows.forEach(r->byRow.put(r.row(),r));
        List<Credit> credits=new ArrayList<>();Set<BigDecimal> opening=new HashSet<>();Set<String> expires=new HashSet<>();
        for(var o:MemberOrderSheet.preview(rows).orders()){
            var d=byOrder.remove(o.orderId());
            if(d==null||o.issues().stream().anyMatch(s->!s.equals("多商品订单须确认会员实付分摊")
                && !(snapshot!=null&&SNAPSHOT_ISSUES.contains(s))))throw invalid("订单未确认或仍有待修正的来源字段");
            var source=byRow.get(o.rows().getFirst());
            if(snapshot==null){
                opening.add(money(o.openingUsed()));expires.add(source.text("会员到期日").replace('/','-'));
            }
            BigDecimal value=money(d.memberPaid());
            if(!d.memberProduct()){
                if(value.signum()!=0)throw invalid("非会员或非有效支付订单不可计入额度");
                continue;
            }
            if(!PAID.contains(o.paymentState())||!VALID.contains(o.orderState()))throw invalid("不能对未知、未支付、已关闭或退款订单入账");
            BigDecimal paid=money(o.paidAmount());
            if(value.compareTo(paid)>0||(o.products().size()==1&&value.compareTo(paid)!=0))throw invalid("单一会员商品按实付入账，混合订单分摊不可超出实付");
            OffsetDateTime at=ordered(source.text("下单时间"));
            var evidence=new ArrayList<>(List.of(o.userName(),at.toInstant().toString(),source.text("交易单号"),source.text("订单状态"),
                source.text("支付状态"),money(source.text("订单金额")).toPlainString(),paid.toPlainString(),value.toPlainString()));
            evidence.addAll(o.products().stream().sorted().toList());
            credits.add(new Credit(o.orderId(),value,at,List.copyOf(evidence)));
        }
        if(snapshot!=null){opening.add(money(snapshot.openingUsed()));expires.add(snapshot.expiresOn().strip());}
        if(!byOrder.isEmpty()||credits.isEmpty()||opening.size()!=1||expires.size()!=1)throw invalid("须确认该组全部订单、至少一笔会员订单；期初或期限不一致时请提供人工核对依据");
        String end=expires.iterator().next();
        try{return new MemberValueImport(List.copyOf(credits),opening.iterator().next(),end.isBlank()?null:LocalDate.parse(end,DATE));}
        catch(DateTimeException e){throw invalid("请核对会员到期日");}
    }
    private static final Set<String> SNAPSHOT_ISSUES=Set.of("同单会员到期日不一致","会员到期日无法识别",
        "同单会员权益已省金额不一致","会员权益已省金额须为非负金额，最多两位小数");
}
