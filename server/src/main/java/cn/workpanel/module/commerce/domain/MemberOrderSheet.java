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
        "活动参与次数","是否中奖","订单编号","收货人","手机号","收货地址","交易单号","快递公司","快递单号",
        "商品信息","订单金额","实付金额","订单状态","下单时间","支付状态");
    public record Source(int row,Map<String,String> fields) {
        public String text(String name){return fields.get(name).strip();}
    }
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberSourceOrder")
    public record Order(String orderId,List<Integer> rows,List<String> products,String userName,
                        String orderAmount,String paidAmount,String openingUsed,String expiresOn,String orderState,String paymentState,List<String> issues) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="MemberSourcePreview")
    public record Preview(int sourceRows,List<Order> orders,
                          @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                          List<OrderComparison> comparison,List<MemberSettlement.Line> decisions,
                          boolean confirmable,String blockedReason,String previewToken) {
        public Preview(int count,List<Order> orders){this(count,orders,null,List.of(),false,"尚未核对",null);}
    }
    public static LocalDate expiry(String raw){
        try{return LocalDate.parse(raw.replace('/','-'),SOURCE_DATE);}
        catch(DateTimeException e){return null;}
    }
    public static final String SHEET="宇宙大爆炸和星球大战订单";

    public static List<Source> rows(List<List<String>> sheet){
        if(sheet.isEmpty())throw ApiError.bad("MEMBER_SHEET_HEADERS","缺少会员订单原表表头");
        var header=sheet.getFirst().stream().map(String::strip).toList();
        for(int i=0;i<HEADERS.size();i++)if(i>=header.size()||!HEADERS.get(i).equals(header.get(i)))
            throw ApiError.bad("MEMBER_SHEET_HEADERS","第"+(i+1)+"列表头应为"+HEADERS.get(i)+"，请使用二十列商城原表");
        if(header.size()!=HEADERS.size())throw ApiError.bad("MEMBER_SHEET_HEADERS","请仅保留原表二十列");
        List<Source> result=new ArrayList<>();
        for(int i=1;i<sheet.size();i++){
            var cells=sheet.get(i);
            if(cells.stream().allMatch(String::isBlank))continue;
            var fields=new LinkedHashMap<String,String>();
            for(int j=0;j<header.size();j++)fields.put(header.get(j),j<cells.size()?cells.get(j):"");
            result.add(new Source(i+1,Map.copyOf(fields)));
        }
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
        for(String field:List.of("会员备注","会员到期日","是否中奖")){
            if(rows.stream().map(r->r.text(field)).distinct().count()>1)issues.add("同单"+field+"不一致");
        }
        for(Source row:rows){
            for(String field:List.of("会员备注","是否中奖"))
                if(row.text(field).isEmpty())issues.add("缺少"+field);
            for(String field:List.of("活动参与次数")){
                String v=row.text(field);
                if(!v.isEmpty()&&!v.matches("[0-9]{1,9}"))issues.add(field+"须为非负整数");
            }
            for(String field:List.of("会员到期日","下单时间")){
                String v=row.text(field);
                if(!v.isEmpty()&&!validDate(v,field.equals("下单时间")))issues.add(field+"无法识别");
            }
        }
        String total=amount(rows,"订单金额",issues);
        String paid=amount(rows,"实付金额",issues),opening=amount(rows,"会员权益已省金额",new LinkedHashSet<>());
        if(total!=null && paid!=null && new BigDecimal(paid).compareTo(new BigDecimal(total))>0)
            issues.add("实付金额高于订单金额，请核对");
        if(rows.size()>1)issues.add("同一订单包含多行，不重复累加");
        for(Source row:rows){
            String prefix="第"+row.row()+"行：";
            if(row.text("会员到期日").isEmpty())issues.add(prefix+"缺少会员到期日");
            if(!row.text("收货人").isEmpty()&&!row.text("收货人").equals(row.text("用户名称")))issues.add(prefix+"收货人与用户名称不同，不能据此认定身份");
            if(!row.text("手机号").isEmpty()&&!row.text("手机号").matches("1[0-9]{10}"))issues.add(prefix+"手机号格式需核对");
            if(row.text("交易单号").matches("(?i)[0-9]+(?:[.][0-9]+)?E[+-]?[0-9]+"))issues.add(prefix+"交易单号疑似科学计数法");
            if(!Set.of("是","否").contains(row.text("是否中奖")))issues.add(prefix+"是否中奖须填是或否");
        }
        var products=rows.stream().map(r->r.text("商品信息")).distinct().toList();
        if(products.size()>1)issues.add("多商品按同一订单处理");
        return new Order(id,rows.stream().map(Source::row).toList(),products,first.text("用户名称"),total,paid,opening,first.text("会员到期日"),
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
