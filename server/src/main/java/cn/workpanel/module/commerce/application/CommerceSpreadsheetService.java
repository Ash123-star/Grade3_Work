package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.domain.*;
import cn.workpanel.module.commerce.domain.CommerceImport.*;
import cn.workpanel.module.commerce.dto.CommerceViews.Counts;
import cn.workpanel.module.commerce.infrastructure.*;
import cn.workpanel.shared.application.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommerceSpreadsheetService {
    public static final List<String> HEADERS=List.of("外部订单编号","外部会员编号（选填，留空为访客）","订单状态（PENDING_PAYMENT/PAID/COMPLETED/CANCELLED/REFUNDED/PARTIALLY_REFUNDED 或中文）","币种（如 CNY/USD）","原始订单金额","下单时间（YYYY-MM-DD HH:mm:ss 或 ISO-8601）","源更新时间（选填，留空默认当前导入时间）");
    private static final List<String> KEYS=List.of("externalOrderId","externalMemberId","status","currency","amount","orderedAt","sourceUpdatedAt");
    private static final List<String> LABELS=List.of("外部订单编号","外部会员编号","订单状态","币种","原始订单金额","下单时间","源更新时间");
    private static final Map<String,String> STATES=Map.of("待支付","PENDING_PAYMENT","已支付","PAID","已完成","COMPLETED","已取消","CANCELLED","已退款","REFUNDED","部分退款","PARTIALLY_REFUNDED");
    private final Db db;
    private final CommerceRepository repo;
    private final CommerceService commerce;
    private final CommandKeys commands;
    private final CurrentActors actors;
    private final MemberValueRepository ledger;
    private final DesignatedAdministrator administrator;
    public CommerceSpreadsheetService(Db db,CommerceRepository repo,CommerceService commerce,CommandKeys commands,
                                      CurrentActors actors,MemberValueRepository ledger,DesignatedAdministrator administrator){
        this.db=db;this.repo=repo;this.commerce=commerce;this.commands=commands;this.actors=actors;
        this.ledger=ledger;this.administrator=administrator;
    }
    private Actor admin(Actor request){
        var a=actors.fresh(request);CommerceService.requireAccess(a);
        if(!administrator.allows(a.company(),a.id()))throw ApiError.forbidden();
        return a;
    }
    public SpreadsheetFiles.File template(Actor request,String format){
        admin(request);
        return SpreadsheetFiles.write("商城订单导入模板",format,HEADERS,List.of(List.of("ORDER-0001","","已支付","CNY","100.00","2026-01-01 10:00:00","")));
    }
    record Input(int row,Map<String,String> raw,boolean extra){}
    @Transactional public Map<String,Object> preview(Actor request,String name,byte[] bytes){
        var a=admin(request);
        if(bytes.length>5*1024*1024)throw new ApiError(413,"COMMERCE_FILE_TOO_LARGE","文件上限为5 MiB");
        if(name==null||name.isBlank()||name.length()>255)throw ApiError.bad("INVALID_IMPORT_FILE","文件名无效");
        var sheet=SpreadsheetFiles.read(name,bytes,Map.of(HEADERS.get(4),SpreadsheetFiles.NumericColumn.DECIMAL),5,"资料");
        if(sheet.isEmpty()||!HEADERS.equals(sheet.getFirst()))throw ApiError.bad("INVALID_IMPORT_FILE","请下载商城订单导入模板，保留首行表头和列顺序");
        var inputs=new ArrayList<Input>();
        for(int i=1;i<sheet.size();i++){
            var row=sheet.get(i);if(row.stream().allMatch(String::isBlank))continue;
            var values=new LinkedHashMap<String,String>();
            for(int k=0;k<KEYS.size();k++)values.put(KEYS.get(k),k<row.size()?row.get(k).strip():"");
            inputs.add(new Input(i+1,values,row.stream().skip(KEYS.size()).anyMatch(v->!v.isBlank())));
        }
        if(inputs.isEmpty())throw ApiError.bad("INVALID_IMPORT_FILE","没有订单数据");
        String hash=Db.hash(bytes),id=Db.id(),now=Instant.now().truncatedTo(ChronoUnit.MICROS).toString();
        var prior=repo.replay(a.company(),hash);
        var report=process(a,inputs,now,null,null,null,prior.isPresent());
        prior.ifPresent(p->report.put("importId",p.id()));
        report.put("id",id);report.put("filename",name);report.put("importTime",now);
        db.update("UPDATE commerce_import_previews SET rows='[]',summary=NULL WHERE company_id=? AND expires_at<now() AND result IS NULL AND rows<>'[]'::jsonb",a.company());
        db.update("INSERT INTO commerce_import_previews(id,company_id,actor_id,filename,file_sha256,rows,summary) VALUES (?,?,?,?,?,?::jsonb,?::jsonb)",
            id,a.company(),a.id(),name,hash,db.write(inputs),db.write(report));
        return report;
    }
    private Order parse(Input input,String now){
        int n=input.row();var values=new LinkedHashMap<>(input.raw());
        if(input.extra())throw CommerceImportRejected.invalid("orders",n,"","列数超过模板");
        for(var k:KEYS.subList(0,6))if(!k.equals("externalMemberId")&&values.get(k).isBlank())
            throw new CommerceImportRejected(400,"MISSING_FIELD","缺少"+LABELS.get(KEYS.indexOf(k)),"orders",n,k);
        if(values.get("externalMemberId").isBlank())
            throw new CommerceImportRejected(400,"GUEST_ORDER","访客订单不计入会员额度","orders",n,"externalMemberId");
        for(String k:KEYS.subList(0,2))if(values.get(k).matches("(?i)[+-]?\\d+(?:\\.\\d+)?e[+-]?\\d+"))
            throw CommerceImportRejected.invalid("orders",n,k,"编号不能使用科学计数法，请按文本填写");
        values.compute("status",(k,v)->STATES.getOrDefault(v,v));
        for(String k:List.of("orderedAt","sourceUpdatedAt")){
            String v=values.get(k);
            if(v.isBlank())values.put(k,now);
            else try{
                var date=LocalDateTime.parse(v.replace(' ','T'));
                values.put(k,date.atZone(ZoneId.of("Asia/Shanghai")).toInstant().toString());
            }catch(DateTimeException ignored){/* Offset timestamps are checked by the snapshot parser. */}
        }
        var order=CommerceImportParser.spreadsheetOrder(db.json.valueToTree(values),n);
        if(!Set.of(OrderStatus.PAID,OrderStatus.COMPLETED).contains(order.status()))
            throw CommerceImportRejected.invalid("orders",n,"status","仅已支付、已完成订单可计入额度");
        if(!"CNY".equals(order.currency()))throw CommerceImportRejected.invalid("orders",n,"currency","仅支持人民币 CNY");
        if(order.amount().signum()<=0||order.amount().stripTrailingZeros().scale()>2)
            throw CommerceImportRejected.invalid("orders",n,"amount","金额须大于零且精确到分");
        return order;
    }
    private static class Accumulation {
        public String customerId,customerName,externalMemberId;
        public int orderCount;
        public List<String> orderIds=new ArrayList<>();
        public String previousQuota,addedAmount="0.00",newQuota;
        Accumulation(Map<String,Object> match,String previous){
            customerId=Db.str(match,"id");customerName=Db.str(match,"name");
            externalMemberId=Db.str(match,"member");previousQuota=previous;
        }
        void add(Order o){
            orderIds.add(o.externalOrderId());orderCount++;
            addedAmount=new BigDecimal(addedAmount).add(o.amount()).setScale(2).toPlainString();
            newQuota=new BigDecimal(previousQuota).add(new BigDecimal(addedAmount)).toPlainString();
        }
    }
    private Map<String,Object> process(Actor a,List<Input> inputs,String now,String batch,String key,Map<Integer,String> approved,boolean replay){
        var seen=new HashMap<String,String>();
        var rows=new ArrayList<Map<String,Object>>();var skipped=new ArrayList<Map<String,Object>>();
        var totals=new LinkedHashMap<String,Accumulation>();
        int ready=0,unchanged=0,conflicts=0;
        for(var input:inputs){
            int n=input.row();String ref=input.raw().get("externalMemberId"),no=input.raw().get("externalOrderId");
            var report=new LinkedHashMap<String,Object>();
            report.put("row",n);report.put("externalOrderId",no);report.put("rawCustomerRef",ref);rows.add(report);
            try{
                var order=parse(input,now);
                var matches=repo.matchCustomer(a.company(),ref);
                if(matches.isEmpty())throw new CommerceImportRejected(400,"CUSTOMER_NOT_FOUND","未找到在用客户","orders",n,"externalMemberId");
                var match=matches.getFirst();
                if(matches.size()>1&&match.get("priority").equals(matches.getLast().get("priority")))
                    throw new CommerceImportRejected(400,"AMBIGUOUS_CUSTOMER","匹配到多位客户，请改用唯一编号","orders",n,"externalMemberId");
                String customer=Db.str(match,"id");report.put("customerId",customer);
                var canonical=new Order(no,(String)match.get("member"),order.status(),"CNY",order.amount(),order.orderedAt(),order.sourceUpdatedAt());
                var row=new Row<>(n,canonical);
                // Source refresh time and choice of equivalent customer reference do not change the credit.
                String hash=Db.hash(db.write(List.of(customer,no,order.status(),order.amount(),order.orderedAt())));
                var existing=ledger.findOrder(a,no);
                String previous=seen.get(no);
                if(!existing.isEmpty()||previous!=null){
                    if(previous!=null?!previous.equals(hash):!customer.equals(existing.getFirst().get("customer_id"))||!hash.equals(existing.getFirst().get("order_hash")))
                        throw CommerceImportRejected.conflict("orders",n,"externalOrderId","同一单号的归属或内容不一致");
                    report.put("status","UNCHANGED");unchanged++;continue;
                }
                if(replay||approved!=null&&!customer.equals(approved.get(n)))
                    throw CommerceImportRejected.conflict("orders",n,"externalMemberId","该行未获预检确认或客户已变化，请重新核对");
                if(commerce.classify(a.company(),row)==CommerceService.Outcome.STALE)
                    throw CommerceImportRejected.conflict("orders",n,"sourceUpdatedAt","已有更新的订单快照");
                totals.computeIfAbsent(customer,c->new Accumulation(match,ledger.findSummary(a,c).map(s->Db.str(s,"total")).orElse("0.00"))).add(order);
                seen.put(no,hash);ready++;report.put("status","READY");
                if(batch!=null){
                    repo.ensureMemberReference(a.company(),batch,row);repo.saveOrder(a.company(),batch,row);
                    ledger.createAccount(a,customer,null);
                    var before=ledger.balance(a,customer);var amount=order.amount().setScale(2);
                    ledger.append(a,customer,new MemberValueRepository.Entry("CREDIT",amount,before,before.add(amount),
                        order.orderedAt().atOffset(ZoneOffset.UTC),Map.of("orderNo",no),key,null,no,hash,null),batch);
                }
            }catch(CommerceImportRejected ex){
                boolean conflict=ex.status==409;if(conflict)conflicts++;
                int field=KEYS.indexOf(ex.field);
                report.put("field",ex.field);report.put("fields",List.of(field<0?"列数":LABELS.get(field)));
                report.put("category",conflict?"CONFLICT":ex.code);report.put("status",conflict?"CONFLICT":"INVALID");
                report.put("rawValues",input.raw());report.put("reason",ex.getMessage());report.put("categoryLabel",ex.getMessage());
                report.put("suggestion",field==1?"请核对会员编号、客户编号、手机号或唯一姓名":"请按模板修正后重新上传");
                skipped.add(report);
            }
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("ready",ready);result.put("unchanged",unchanged);result.put("invalid",skipped.size()-conflicts);
        result.put("conflict",conflicts);result.put("stale",0);result.put("skipped",skipped.size());result.put("replayed",replay);
        result.put("rows",rows);result.put("skippedDetails",skipped);result.put("customerAccumulations",totals.values());
        result.put("summary",Map.of("totalRows",inputs.size(),"validRows",ready,"unchangedRows",unchanged,
            "skippedRows",skipped.size(),"affectedCustomers",totals.size()));
        return result;
    }
    @Transactional public Map<String,Object> confirm(Actor request,String id,String key,Map<String,Object> body){
        var a=admin(request);Db.fields(body,"skipInvalid");
        if(!(body.get("skipInvalid") instanceof Boolean skip))throw ApiError.bad("INVALID_IMPORT","须指定是否跳过问题行");
        return commands.execute(a,"COMMERCE_SHEET_CONFIRM",key,Map.of("id",id,"skipInvalid",skip),()->{
            repo.lockCompany(a.company());ledger.lockImport(a);
            var preview=db.one("SELECT *,expires_at<=clock_timestamp() AS expired FROM commerce_import_previews WHERE company_id=? AND actor_id=? AND id=? FOR UPDATE",a.company(),a.id(),id);
            if(preview.get("result")!=null)return db.read(preview.get("result"));
            if(Boolean.TRUE.equals(preview.get("expired")))throw new ApiError(409,"IMPORT_EXPIRED","预检已过期，请重新上传");
            var summary=db.read(preview.get("summary"));var approved=new HashMap<Integer,String>();
            for(Object item:(List<?>)summary.get("rows")){
                var r=db.read(item);
                if("READY".equals(r.get("status")))approved.put((Integer)r.get("row"),Db.str(r,"customerId"));
            }
            for(String c:new TreeSet<>(approved.values()))db.rows("SELECT id FROM customers WHERE company_id=? AND id=? FOR UPDATE",a.company(),c);
            admin(actors.locked(a));
            var inputs=Arrays.asList(db.json.convertValue(preview.get("rows"),Input[].class));
            String hash=Db.str(preview,"file_sha256");var prior=repo.replay(a.company(),hash);
            String batch=prior.isEmpty()?Db.id():null;
            if(batch!=null)repo.startImport(a.company(),batch,a.id(),hash);
            var result=process(a,inputs,Db.str(summary,"importTime"),batch,key,approved,prior.isPresent());
            int applied=(int)result.get("ready"),unchanged=(int)result.get("unchanged");
            if(applied+unchanged==0)throw ApiError.bad("NO_IMPORTABLE_ORDERS","没有可导入的订单，请修正后重试");
            if(!skip&&(int)result.get("skipped")>0)throw ApiError.bad("IMPORT_PROBLEMS","请确认跳过问题行");
            result.put("applied",applied);result.put("importId",batch==null?prior.orElseThrow().id():batch);
            if(batch!=null){
                repo.completeImport(a.company(),batch,new Counts(0,0,0),new Counts(applied,unchanged,0));
                db.audit(a,"COMMERCE_IMPORTED",batch,null,result.get("summary"),"订单表格导入");
            }
            db.update("UPDATE commerce_import_previews SET result=?::jsonb WHERE company_id=? AND actor_id=? AND id=?",db.write(result),a.company(),a.id(),id);
            return result;
        });
    }
    public SpreadsheetFiles.File export(Actor request,String id,String format){
        var a=admin(request);
        var report=db.read(db.one("SELECT coalesce(result,summary) AS report FROM commerce_import_previews WHERE company_id=? AND actor_id=? AND id=? AND expires_at>now() AND summary IS NOT NULL",a.company(),a.id(),id).get("report"));
        var headers=new ArrayList<>(HEADERS);headers.add("跳过原因与出错列");
        var rows=new ArrayList<List<String>>();
        for(Object item:(List<?>)report.get("skippedDetails")){
            var r=db.read(item);var raw=db.read(r.get("rawValues"));var row=new ArrayList<String>();
            KEYS.forEach(k->row.add(Db.str(raw,k)));row.add("第"+r.get("row")+"行 "+r.get("fields")+"："+r.get("reason"));rows.add(row);
        }
        return SpreadsheetFiles.write("问题行",format,headers,rows);
    }
}
