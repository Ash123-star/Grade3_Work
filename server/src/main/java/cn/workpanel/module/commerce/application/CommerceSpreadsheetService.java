package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.domain.*;
import cn.workpanel.module.commerce.domain.CommerceImport.*;
import cn.workpanel.module.commerce.dto.CommerceViews.Counts;
import cn.workpanel.module.commerce.dto.CommerceViews.ImportReceipt;
import cn.workpanel.module.commerce.infrastructure.CommerceRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class CommerceSpreadsheetService {
    private static final List<String> HEADERS=List.of("外部订单编号","外部会员编号（选填，留空为访客）","订单状态（PENDING_PAYMENT/PAID/COMPLETED/CANCELLED/REFUNDED/PARTIALLY_REFUNDED 或中文）","币种（如 CNY/USD）","原始订单金额","下单时间（YYYY-MM-DD HH:mm:ss 或 ISO-8601）","源更新时间（选填，留空默认当前导入时间）");
    private static final List<String> KEYS=List.of("externalOrderId","externalMemberId","status","currency","amount","orderedAt","sourceUpdatedAt");
    private static final Map<String,String> STATES=Map.of("待支付","PENDING_PAYMENT","已支付","PAID","已完成","COMPLETED","已取消","CANCELLED","已退款","REFUNDED","部分退款","PARTIALLY_REFUNDED");
    private final Db db;private final CommerceRepository repo;private final CommerceService commerce;private final CommandKeys commands;private final CurrentActors actors;
    public CommerceSpreadsheetService(Db db,CommerceRepository repo,CommerceService commerce,CommandKeys commands,CurrentActors actors){
        this.db=db;this.repo=repo;this.commerce=commerce;this.commands=commands;this.actors=actors;
    }
    private Actor admin(Actor request){Actor a=actors.fresh(request);CommerceService.requireAccess(a);return a;}
    public SpreadsheetFiles.File template(Actor request,String format){
        admin(request);return SpreadsheetFiles.write("商城订单导入模板",format,HEADERS,List.of(List.of("ORDER-0001","","已支付","CNY","100.00","2026-01-01 10:00:00","")));
    }
    @Transactional public Map<String,Object> preview(Actor request,String name,byte[] bytes){
        Actor a=admin(request);
        if(bytes.length>CommerceImport.MAX_BYTES)throw new ApiError(413,"COMMERCE_FILE_TOO_LARGE","文件上限为1 MiB");
        if(name==null||name.isBlank()||name.length()>255)throw ApiError.bad("INVALID_IMPORT_FILE","文件名无效");
        var sheet=SpreadsheetFiles.read(name,bytes);
        if(sheet.isEmpty()||!validHeader(sheet.getFirst()))throw ApiError.bad("INVALID_IMPORT_FILE","表头与标准订单模板不符");
        String hash=Db.hash(bytes);
        var prior=repo.replay(a.company(),hash);
        String now=Instant.now().truncatedTo(ChronoUnit.MICROS).toString();
        var inputs=new ArrayList<Map<String,Object>>();
        for(int i=1;i<sheet.size();i++){
            var row=sheet.get(i);if(row.stream().allMatch(String::isBlank))continue;
            var values=new LinkedHashMap<String,String>();
            for(int k=0;k<KEYS.size();k++)values.put(KEYS.get(k),k<row.size()?row.get(k).strip():"");
            values.compute("status",(k,v)->STATES.getOrDefault(v,v));
            for(String k:List.of("orderedAt","sourceUpdatedAt")){
                String v=values.get(k);
                if(v.isBlank()&&k.equals("sourceUpdatedAt"))values.put(k,now);
                else if(v.matches("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}"))try{
                    values.put(k,LocalDateTime.parse(v.replace(' ','T')).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toString());
                }catch(DateTimeException ignored){/* Domain parser reports the field and source row. */}
            }
            inputs.add(Map.of("row",i+1,"values",values,"extra",row.stream().skip(KEYS.size()).anyMatch(v->!v.isBlank())));
        }
        if(inputs.isEmpty())throw ApiError.bad("INVALID_IMPORT_FILE","没有订单数据");
        String id=Db.id();db.update("UPDATE commerce_import_previews SET rows='[]' WHERE company_id=? AND expires_at<now() AND result IS NULL AND rows<>'[]'::jsonb",a.company());
        db.update("INSERT INTO commerce_import_previews(id,company_id,actor_id,filename,file_sha256,rows) VALUES (?,?,?,?,?,?::jsonb)",id,a.company(),a.id(),name,hash,db.write(inputs));
        var summary=prior.isEmpty()?process(a,inputs,null,true):replayPreview(a,hash,prior.get(),inputs);
        summary.put("id",id);summary.put("filename",name);return summary;
    }
    private static boolean validHeader(List<String> cells){
        int end=cells.size();
        while(end>0&&cells.get(end-1).isBlank())end--;
        var normalized=cells.subList(0,end).stream().map(String::strip).toList();
        return HEADERS.equals(normalized)||KEYS.equals(normalized);
    }
    private Map<String,Object> replayPreview(Actor actor,String hash,ImportReceipt receipt,List<Map<String,Object>> inputs){
        var summary=new LinkedHashMap<String,Object>();
        var counts=receipt.orders();
        int skipped=inputs.size()-counts.applied()-counts.unchanged()-counts.stale();
        summary.put("ready",0);summary.put("unchanged",counts.applied()+counts.unchanged());summary.put("stale",counts.stale());
        summary.put("replayed",true);summary.put("importId",receipt.id());summary.put("skipped",skipped);
        // Older receipts kept only totals. Do not guess which historic rows conflicted from today's orders.
        var history=db.rows("""
            SELECT rows FROM commerce_import_previews WHERE company_id=? AND file_sha256=?
            AND result->>'importId'=? AND jsonb_array_length(rows)>0 ORDER BY created_at LIMIT 1
            """,actor.company(),hash,receipt.id());
        var reports=new ArrayList<Map<String,Object>>();
        int invalid=0,conflict=0;
        if(!history.isEmpty()){
            for(Object item:(List<?>)history.getFirst().get("rows")){
                var report=db.read(item);
                switch(Db.str(report,"status")){
                    case "READY" -> report.put("status","UNCHANGED");
                    case "CONFLICT" -> conflict++;
                    case "INVALID" -> invalid++;
                }
                reports.add(report);
            }
        }
        summary.put("rowDetailsAvailable",!history.isEmpty());summary.put("rows",reports);
        summary.put("invalid",invalid);summary.put("conflict",conflict);
        return summary;
    }
    private Map<String,Object> process(Actor a,List<Map<String,Object>> inputs,String batch,boolean skip){
        var seen=new HashSet<String>();var reports=new ArrayList<Map<String,Object>>();var counts=new LinkedHashMap<String,Object>();
        for(String k:List.of("ready","unchanged","stale","conflict","invalid"))counts.put(k,0);
        for(var input:inputs){
            int n=((Number)input.get("row")).intValue();var values=db.json.valueToTree(input.get("values"));
            var report=new LinkedHashMap<String,Object>();report.put("row",n);report.put("externalOrderId",values.path("externalOrderId").asText());
            String status;
            try{
                if(Boolean.TRUE.equals(input.get("extra")))throw CommerceImportRejected.invalid("orders",n,"","列数超过模板");
                var order=CommerceImportParser.spreadsheetOrder(values,n);var row=new Row<>(n,order);
                String member=order.externalMemberId();
                if(member!=null&&member.codePointCount(0,member.length())>128)throw CommerceImportRejected.invalid("orders",n,"externalMemberId","外部会员号最多128字");
                if(!seen.add(order.externalOrderId()))throw CommerceImportRejected.invalid("orders",n,"externalOrderId","文件内订单编号重复");
                var outcome=commerce.classify(a.company(),row);
                status=outcome==CommerceService.Outcome.APPLIED?"READY":outcome.name();
                if(batch!=null&&status.equals("READY")){
                    repo.ensureMemberReference(a.company(),batch,row);
                    repo.saveOrder(a.company(),batch,row);
                }
            }catch(CommerceImportRejected ex){
                if(!skip)throw ApiError.bad("IMPORT_PROBLEMS","第"+n+"行："+ex.getMessage());
                status=ex.status==409?"CONFLICT":"INVALID";report.put("field",ex.field);report.put("reason",ex.getMessage());
            }
            String key=status.toLowerCase(Locale.ROOT);counts.put(key,(int)counts.get(key)+1);report.put("status",status);reports.add(report);
        }
        counts.put("rows",reports);return counts;
    }
    @Transactional public Map<String,Object> confirm(Actor request,String id,String key,Map<String,Object> body){
        Actor a=admin(request);Db.fields(body,"skipInvalid");
        if(!(body.get("skipInvalid") instanceof Boolean skip))throw ApiError.bad("INVALID_IMPORT","须指定是否跳过问题行");
        return commands.execute(a,"COMMERCE_SHEET_CONFIRM",key,Map.of("id",id,"skipInvalid",skip),()->{
            repo.lockCompany(a.company());
            var preview=db.one("SELECT *,expires_at<=clock_timestamp() AS expired FROM commerce_import_previews WHERE company_id=? AND actor_id=? AND id=? FOR UPDATE",a.company(),a.id(),id);
            if(preview.get("result")!=null)return db.read(preview.get("result"));
            if(Boolean.TRUE.equals(preview.get("expired")))throw new ApiError(409,"IMPORT_EXPIRED","预检已过期，请重新上传");
            String hash=Db.str(preview,"file_sha256"),batch=Db.id();var prior=repo.replay(a.company(),hash);
            var inputs=((List<?>)preview.get("rows")).stream().map(db::read).toList();
            Map<String,Object> result;
            Object confirmedRows=List.of();
            if(prior.isPresent()){
                var receipt=prior.get();var c=receipt.orders();int skipped=inputs.size()-c.applied()-c.unchanged()-c.stale();
                if(skipped>0&&!skip)throw ApiError.bad("IMPORT_PROBLEMS","该批次含已跳过的问题行");
                result=Map.of("importId",receipt.id(),"applied",c.applied(),"unchanged",c.unchanged(),"stale",c.stale(),"skipped",skipped,"replayed",true);
            }else{
                repo.startImport(a.company(),batch,a.id(),hash);
                var tally=process(a,inputs,batch,skip);
                var c=new Counts((int)tally.get("ready"),(int)tally.get("unchanged"),(int)tally.get("stale"));
                if(c.applied()+c.unchanged()+c.stale()==0)throw ApiError.bad("NO_IMPORTABLE_ORDERS","没有可导入的订单，请修正后重试");
                confirmedRows=tally.get("rows");
                repo.completeImport(a.company(),batch,new Counts(0,0,0),c);
                result=Map.of("importId",batch,"applied",c.applied(),"unchanged",c.unchanged(),"stale",c.stale(),"skipped",(int)tally.get("invalid")+(int)tally.get("conflict"));
                db.audit(a,"COMMERCE_IMPORTED",batch,null,result,"订单表格导入");
            }
            db.update("UPDATE commerce_import_previews SET rows=?::jsonb,result=?::jsonb WHERE company_id=? AND actor_id=? AND id=?",db.write(confirmedRows),db.write(result),a.company(),a.id(),id);return result;
        });
    }
}
