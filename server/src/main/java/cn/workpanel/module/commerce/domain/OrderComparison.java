package cn.workpanel.module.commerce.domain;

import java.math.BigDecimal;
import java.util.*;
import cn.workpanel.module.commerce.domain.MemberOrderSheet.Source;

/** Compare source facts, not balance movements. No customer lookup or inferred renewal. */
public record OrderComparison(String orderId,Status status,List<Integer> previousRows,
                              List<Integer> currentRows,List<String> changedFields) {
    public enum Status { ONLY_PREVIOUS, ONLY_CURRENT, UNCHANGED, CHANGED, UNCOMPARABLE }
    private static final List<String> FIELDS=List.of("用户名称","会员到期日","会员权益已省金额","活动参与次数",
        "会员备注","是否中奖","交易单号","商品信息","订单金额","实付金额","订单状态","下单时间","支付状态");
    private static final Set<String> MONEY=Set.of("会员权益已省金额","订单金额","实付金额");

    public static List<OrderComparison> compare(List<Source> previous,List<Source> current){
        var result=new ArrayList<OrderComparison>();
        var before=group(previous,true,result);
        var after=group(current,false,result);
        var ids=new TreeSet<>(before.keySet());ids.addAll(after.keySet());
        for(String id:ids){
            List<Source> left=before.getOrDefault(id,List.of()),right=after.getOrDefault(id,List.of());
            var changes=new ArrayList<String>();
            Status status;
            if(left.isEmpty())status=Status.ONLY_CURRENT;
            else if(right.isEmpty())status=Status.ONLY_PREVIOUS;
            else {
                if(left.size()!=right.size())changes.add("来源行数");
                for(String field:FIELDS)if(!values(left,field).equals(values(right,field)))changes.add(field);
                // Comparing individual columns alone misses two products exchanging prices.
                if(changes.isEmpty()&&!tuples(left).equals(tuples(right)))changes.add("行内字段组合");
                status=changes.isEmpty()?Status.UNCHANGED:Status.CHANGED;
            }
            result.add(new OrderComparison(id,status,numbers(left),numbers(right),List.copyOf(changes)));
        }
        return List.copyOf(result);
    }
    private static Map<String,List<Source>> group(List<Source> rows,boolean old,List<OrderComparison> issues){
        Map<String,List<Source>> groups=new HashMap<>();
        for(var row:rows){
            String id=row.text("订单编号");
            if(id.isBlank()||id.matches("(?i)[0-9]+(?:[.][0-9]+)?E[+-]?[0-9]+")){
                issues.add(new OrderComparison("",Status.UNCOMPARABLE,old?List.of(row.row()):List.of(),
                    old?List.of():List.of(row.row()),List.of("订单编号")));
            }else groups.computeIfAbsent(id,k->new ArrayList<>()).add(row);
        }
        return groups;
    }
    private static List<Integer> numbers(List<Source> rows){return rows.stream().map(Source::row).toList();}
    private static String value(Source row,String field){
        String text=row.text(field);
        return MONEY.contains(field)&&text.matches("[0-9]{1,14}([.][0-9]{1,2})?")
            ?new BigDecimal(text).setScale(2).toPlainString():text;
    }
    private static Set<String> values(List<Source> rows,String field){
        var values=new HashSet<String>();
        for(var row:rows)values.add(value(row,field));
        return values;
    }
    private static Map<List<String>,Integer> tuples(List<Source> rows){
        Map<List<String>,Integer> counts=new HashMap<>();
        for(var row:rows)counts.merge(FIELDS.stream().map(f->value(row,f)).toList(),1,Integer::sum);
        return counts;
    }
}
