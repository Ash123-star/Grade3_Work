package cn.workpanel.module.commerce.domain;

import cn.workpanel.core.ApiError;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Source evidence only. Neither a display name nor a paid status establishes an entitlement. */
public final class MemberOrderSheet {
    private MemberOrderSheet() {}
    private static final DateTimeFormatter SOURCE_DATE=DateTimeFormatter.ofPattern("uuuu-M-d")
        .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter SOURCE_TIME=new DateTimeFormatterBuilder().append(SOURCE_DATE)
        .appendPattern("'T'H:mm[:ss]").toFormatter().withResolverStyle(ResolverStyle.STRICT);
    public static final List<String> HEADERS=List.of("序号","用户名称","会员到期日","会员备注","会员权益已省金额",
        "活动参与次数","未中奖次数","订单编号","收货人","手机号","收货地址","交易单号","快递公司","快递单号",
        "商品信息","订单金额","实付金额","订单状态","支付状态","下单时间");
    public record Source(int row,Map<String,String> fields) {
        String text(String name){return fields.get(name).strip();}
    }
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberSourceOrder")
    public record Order(String orderId,List<Integer> rows,List<String> products,String userName,
                        String paidAmount,String openingUsed,String orderState,String paymentState,List<String> issues) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberSourcePreview")
    public record Preview(int sourceRows,List<Order> orders) {}

    public static List<Source> rows(List<List<String>> sheet){
        if(sheet.isEmpty())throw ApiError.bad("MEMBER_SHEET_HEADERS","缺少会员订单原表表头");
        var header=sheet.getFirst().stream().map(String::strip).toList();
        if(header.size()!=HEADERS.size() || !new HashSet<>(header).equals(Set.copyOf(HEADERS)))
            throw ApiError.bad("MEMBER_SHEET_HEADERS","须包含完整且不重复的会员订单原表二十列");
        List<Source> result=new ArrayList<>();
        for(int i=1;i<sheet.size();i++){
            var cells=sheet.get(i);
            if(cells.stream().allMatch(String::isBlank))continue;
            var fields=new LinkedHashMap<String,String>();
            for(int j=0;j<header.size();j++)fields.put(header.get(j),j<cells.size()?cells.get(j):"");
            result.add(new Source(i+1,Map.copyOf(fields)));
        }
        if(result.isEmpty())throw ApiError.bad("MEMBER_SHEET_EMPTY","没有会员订单数据");
        return result;
    }

    public static Preview preview(List<Source> rows){
        // Numeric row keys for missing IDs never collide with text order IDs.
        var groups=new LinkedHashMap<Object,List<Source>>();
        for(Source row:rows){
            String id=row.text("订单编号");
            groups.computeIfAbsent(id.isEmpty()?Integer.valueOf(row.row()):id,k->new ArrayList<>()).add(row);
        }
        return new Preview(rows.size(),groups.values().stream().map(MemberOrderSheet::order).toList());
    }

    private static Order order(List<Source> rows){
        Source first=rows.getFirst();
        Set<String> issues=new LinkedHashSet<>();
        String id=first.text("订单编号");
        if(id.isEmpty())issues.add("缺少订单编号");
        if(id.matches("(?i)[0-9]+(?:\\.[0-9]+)?E[+-]?[0-9]+"))issues.add("订单编号疑似科学计数法，请核对来源文本");
        for(String field:List.of("用户名称","订单状态","支付状态","下单时间","会员到期日","交易单号","活动参与次数","未中奖次数")){
            if(rows.stream().map(r->r.text(field)).distinct().count()>1)issues.add("同单"+field+"不一致");
        }
        for(Source row:rows){
            for(String field:List.of("用户名称","订单状态","支付状态","商品信息","下单时间"))
                if(row.text(field).isEmpty())issues.add("缺少"+field);
            for(String field:List.of("活动参与次数","未中奖次数")){
                String v=row.text(field);
                if(!v.isEmpty()&&!v.matches("[0-9]{1,9}"))issues.add(field+"须为非负整数");
            }
            for(String field:List.of("会员到期日","下单时间")){
                String v=row.text(field);
                if(!v.isEmpty()&&!validDate(v,field.equals("下单时间")))issues.add(field+"无法识别");
            }
        }
        amount(rows,"订单金额",issues);
        String paid=amount(rows,"实付金额",issues),opening=amount(rows,"会员权益已省金额",issues);
        var products=rows.stream().map(r->r.text("商品信息")).distinct().toList();
        if(products.size()>1)issues.add("多商品订单须确认会员实付分摊");
        return new Order(id,rows.stream().map(Source::row).toList(),products,first.text("用户名称"),paid,opening,
            first.text("订单状态"),first.text("支付状态"),List.copyOf(issues));
    }
    private static String amount(List<Source> rows,String field,Set<String> issues){
        Set<String> values=new LinkedHashSet<>();boolean invalid=false;
        for(Source r:rows){
            String v=r.text(field);
            if(!v.matches("[0-9]{1,14}(\\.[0-9]{1,2})?")){issues.add(field+"须为非负金额，最多两位小数");invalid=true;}
            else values.add(new BigDecimal(v).setScale(2).toPlainString());
        }
        if(values.size()>1)issues.add("同单"+field+"不一致");
        return !invalid&&values.size()==1?values.iterator().next():null;
    }
    private static boolean validDate(String text,boolean time){
        String v=text.replace('/','-').replace(' ','T');
        try{LocalDate.parse(v,SOURCE_DATE);return true;}catch(DateTimeParseException ignored){}
        if(time){
            try{LocalDateTime.parse(v,SOURCE_TIME);return true;}catch(DateTimeParseException ignored){}
            try{LocalDateTime.parse(v);return true;}catch(DateTimeParseException ignored){}
            try{OffsetDateTime.parse(v);return true;}catch(DateTimeParseException ignored){}
        }
        return false;
    }
}
