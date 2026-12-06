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
    public record Confirmation(boolean completeHistory, String cutoffNote, List<Decision> orders) {}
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
    public static MemberValueImport reconcile(List<MemberOrderSheet.Source> rows,Confirmation confirm){
        if(confirm==null||confirm.cutoffNote()==null||confirm.cutoffNote().isBlank()||confirm.cutoffNote().length()>500||
           confirm.orders()==null||confirm.orders().isEmpty()||confirm.orders().size()>500)throw invalid("请说明数据截止范围并核对每笔订单");
        Map<String,Decision> byOrder=new HashMap<>();
        for(var d:confirm.orders())if(d==null||d.memberProduct()==null||d.orderNo()==null||byOrder.putIfAbsent(d.orderNo(),d)!=null)throw invalid("须明确分类每笔订单且编号不可重复");
        if(rows.stream().map(r->r.text("用户名称")).distinct().count()!=1)throw invalid("请按已确认的单一客户分别提供原表，不按同名自动合并");
        Map<Integer,MemberOrderSheet.Source> byRow=new HashMap<>();rows.forEach(r->byRow.put(r.row(),r));
        List<Credit> credits=new ArrayList<>();Set<BigDecimal> opening=new HashSet<>();Set<String> expires=new HashSet<>();
        for(var o:MemberOrderSheet.preview(rows).orders()){
            var d=byOrder.remove(o.orderId());
            if(d==null||o.issues().stream().anyMatch(s->!s.equals("多商品订单须确认会员实付分摊")))throw invalid("订单未确认或仍有待修正的来源字段");
            var source=byRow.get(o.rows().getFirst());
            opening.add(money(o.openingUsed()));expires.add(source.text("会员到期日").replace('/','-'));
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
        if(!byOrder.isEmpty()||credits.isEmpty()||opening.size()!=1||expires.size()!=1)throw invalid("须确认全部来源订单、至少一笔会员订单及一致的客户期初和期限");
        String end=expires.iterator().next();
        try{return new MemberValueImport(List.copyOf(credits),opening.iterator().next(),end.isBlank()?null:LocalDate.parse(end,DATE));}
        catch(DateTimeException e){throw invalid("请核对会员到期日");}
    }
}
