package cn.workpanel.module.commerce.domain;

import cn.workpanel.module.commerce.domain.MemberOrderSheet.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Pure projection: preview and commit run the same rules, without guessing payment or identity. */
public final class MemberSettlement {
    private MemberSettlement() {}
    public static final BigDecimal INITIAL=new BigDecimal("10000.00");
    public record Customer(String id,String memberNo,String period,LocalDate start,LocalDate end,BigDecimal balance) {}
    public record Prior(String customer,LocalDate end,BigDecimal amount,boolean won) {}
    public enum Action { OPEN, RENEW, APPLY, DUPLICATE, SKIP, ERROR }
    public record Line(String orderId,List<Integer> rows,Action action,String message,String winner,String customerLabel,
                       String before,String deducted,String after) {}
    public record Posting(Customer customer,LocalDate expiry,BigDecimal amount,boolean won,Line line) {}
    public record Plan(List<Line> lines,List<Posting> postings) {
        public boolean valid(){return !postings.isEmpty()&&lines.stream().noneMatch(l->l.action()==Action.ERROR);}
        public String reason(){
            if(lines.stream().anyMatch(l->l.action()==Action.ERROR))return "请先修正异常订单，再重新预检";
            return postings.isEmpty()?"没有可新增的订单":"";
        }
    }
    private static Line note(Order order,Action action,String message,String winner){
        return new Line(order.orderId(),order.rows(),action,message,winner,null,null,null,null);
    }
    public static Plan plan(List<Source> rows,List<Order> orders,Map<String,List<Customer>> names,
                            Map<String,Prior> prior,LocalDate today){
        var byRow=new HashMap<Integer,Source>();
        rows.forEach(row->byRow.put(row.row(),row));
        var lines=new ArrayList<Line>();var postings=new ArrayList<Posting>();
        var balances=new HashMap<String,BigDecimal>();var dates=new HashMap<String,LocalDate>();
        for(var order:orders){
            var first=byRow.get(order.rows().getFirst());
            String name=first.text("会员备注"),flag=first.text("是否中奖"),id=order.orderId();
            var expiry=MemberOrderSheet.expiry(order.expiresOn());
            var matches=names.getOrDefault(name,List.of());
            if(order.rows().stream().map(byRow::get).anyMatch(r->!name.equals(r.text("会员备注")))){
                lines.add(note(order,Action.ERROR,"同一订单的会员备注不一致",flag));continue;
            }
            if(name.isEmpty()||matches.isEmpty()){
                lines.add(note(order,Action.SKIP,"会员备注未匹配客户，跳过",flag));continue;
            }
            if(matches.size()!=1){lines.add(note(order,Action.ERROR,"同名客户不唯一",flag));continue;}
            if(id.isEmpty()||id.length()>160||id.matches("(?i)[0-9]+(?:[.][0-9]+)?E[+-]?[0-9]+")
                ||expiry==null||!Set.of("是","否").contains(flag)||order.orderAmount()==null||!"0.00".equals(order.paidAmount())
                ||order.rows().stream().map(byRow::get).anyMatch(r->!flag.equals(r.text("是否中奖"))
                    ||!expiry.equals(MemberOrderSheet.expiry(r.text("会员到期日"))))){
                lines.add(note(order,Action.ERROR,"请核对订单编号、到期日、是否中奖、订单金额和实付金额（须为 0）",flag));continue;
            }
            var customer=matches.getFirst();boolean won=flag.equals("是");
            var amount=new BigDecimal(order.orderAmount());
            var previous=prior.get(id);
            if(previous!=null){
                boolean same=previous.equals(new Prior(customer.id(),expiry,amount,won));
                lines.add(note(order,same?Action.DUPLICATE:Action.ERROR,same?"已导入，不重复扣减":"订单编号与历史记录冲突",flag));continue;
            }
            boolean active=customer.end()!=null&&!customer.end().isBefore(today);
            if(active&&(!expiry.equals(customer.end())||customer.start().isAfter(today))){
                lines.add(note(order,Action.ERROR,"有效期内不能重复订阅或更换到期日",flag));continue;
            }
            if(expiry.isBefore(today)){lines.add(note(order,Action.SKIP,"已过期，跳过",flag));continue;}
            if(active&&customer.balance()==null){lines.add(note(order,Action.ERROR,"历史额度未核实，不能覆盖",flag));continue;}
            var planned=dates.putIfAbsent(customer.id(),expiry);
            if(planned!=null&&!planned.equals(expiry)){
                lines.add(note(order,Action.ERROR,"同一客户有多个有效到期日",flag));continue;
            }
            var action=planned!=null||active?Action.APPLY:customer.end()==null?Action.OPEN:Action.RENEW;
            BigDecimal before=balances.getOrDefault(customer.id(),active?customer.balance():INITIAL);
            BigDecimal deduction=won?amount.min(before):new BigDecimal("0.00");
            BigDecimal after=before.subtract(deduction);balances.put(customer.id(),after);
            String label=name.substring(0,name.offsetByCodePoints(0,1))+"***";
            var line=new Line(id,order.rows(),action,won?"中奖兑现":"未中奖，不扣减",flag,label,
                before.toPlainString(),deduction.toPlainString(),after.toPlainString());
            lines.add(line);postings.add(new Posting(customer,expiry,amount,won,line));
        }
        return new Plan(List.copyOf(lines),List.copyOf(postings));
    }
}
