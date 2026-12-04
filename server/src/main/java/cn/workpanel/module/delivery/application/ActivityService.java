package cn.workpanel.module.delivery.application;

import cn.workpanel.core.*;
import cn.workpanel.module.delivery.domain.*;
import cn.workpanel.module.delivery.infrastructure.ActivityRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ActivityService {
    private static final List<String> HEADERS=List.of("活动编码","业务类型","活动名称","活动日期","地点","说明");
    private static final List<String> FIELDS=List.of("activityCode","kind","title","businessDate","location","description");
    private static final Map<String,String> TYPES=Map.of("赛演","PERFORMANCE","私宴","PRIVATE_BANQUET","企业参访","COMPANY_VISIT","沙龙","SALON");
    private final CurrentActors actors;
    private final CommandKeys keys;
    private final ActivityRepository repo;
    public ActivityService(CurrentActors actors,CommandKeys keys,ActivityRepository repo){this.actors=actors;this.keys=keys;this.repo=repo;}
    private Actor admin(Actor request,boolean lock){
        Actor a=lock?actors.locked(request):actors.fresh(request);
        if(!a.admin())throw ApiError.forbidden();
        return a;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> list(Actor request,String status,String kind,String search,int cursor,int limit){
        Actor a=actors.fresh(request);DeliveryPolicy.requireCompanyReader(a);Business.page(cursor,limit);
        if(!Set.of("","ACTIVE","ARCHIVED").contains(status)||!kind.isEmpty()&&!ActivityDraft.KINDS.contains(kind)||search.length()>128)
            throw ApiError.bad("INVALID_FILTER","活动筛选条件无效");
        return repo.list(a,status,kind,search.strip(),cursor,limit);
    }
    @Transactional
    public Map<String,Object> save(Actor request,String id,Map<String,Object> body,String key){
        Actor a=admin(request,true);
        Db.fields(body,"activityCode","kind","title","businessDate","location","description","status","reason","version");
        return keys.execute(a,"OFFLINE_ACTIVITY_SAVE",key,List.of(id,body),()->{
            repo.lock(a);
            var before=id.isEmpty()?Map.<String,Object>of():repo.get(a,id);
            var input=new HashMap<>(before);input.putAll(body);
            var d=ActivityDraft.parse(input);
            int version=body.containsKey("version")||!id.isEmpty()?Db.version(body):0;
            if(version!=((Number)before.getOrDefault("version",0)).intValue())throw ApiError.conflict();
            String reason=id.isEmpty()&&!body.containsKey("reason")?"新增活动":DeliveryPolicy.text(body,"reason",500);
            if(repo.duplicate(a,d,id))throw new ApiError(409,"DUPLICATE_ACTIVITY","活动已存在");
            String target=id.isEmpty()?repo.insert(a,d,null):id;
            if(!id.isEmpty())repo.update(a,id,d,version);
            var result=repo.get(a,target);repo.audit(a,"OFFLINE_ACTIVITY_SAVED",target,before,result,reason);return result;
        });
    }
    public SpreadsheetFiles.File template(Actor request,String format){
        admin(request,false);return SpreadsheetFiles.write("线下活动模板",format,HEADERS,List.of(List.of("EXAMPLE-01","沙龙","示例活动","2026-12-01","","")));
    }
    @Transactional
    public Map<String,Object> preview(Actor request,String name,byte[] bytes){
        Actor a=admin(request,false);
        if(bytes.length>1024*1024)throw new ApiError(413,"IMPORT_LIMIT","文件超过1 MiB");
        if(name==null||name.isBlank()||name.length()>255)throw ApiError.bad("INVALID_FILE","文件名无效");
        var table=SpreadsheetFiles.read(name,bytes);
        if(table.isEmpty()||!HEADERS.equals(table.getFirst().stream().map(String::strip).toList()))throw ApiError.bad("INVALID_HEADER","表头与活动模板不符");
        var inputs=new ArrayList<Map<String,Object>>();
        for(int i=1;i<table.size();i++){
            var cells=table.get(i);if(cells.stream().allMatch(String::isBlank))continue;
            var values=new LinkedHashMap<String,Object>();
            for(int c=0;c<FIELDS.size();c++)values.put(FIELDS.get(c),c<cells.size()?cells.get(c).strip():"");
            values.computeIfPresent("kind",(k,v)->TYPES.getOrDefault(v,v.toString()));
            inputs.add(Map.of("row",i+1,"values",values,"extra",cells.stream().skip(FIELDS.size()).anyMatch(v->!v.isBlank())));
        }
        if(inputs.isEmpty())throw ApiError.bad("EMPTY_IMPORT","请填写活动后上传");
        String id=Db.id(),hash=Db.hash(bytes);
        var result=tally(a,inputs,null);
        repo.preview(a,id,name,hash,inputs);
        result.put("id",id);
        result.put("replayed",false);
        // The receipt is scoped to the company, not to this upload's row counts.
        // In particular, archived or edited activities must not turn a replay into a new import.
        repo.prior(a,hash).ifPresent(result::putAll);
        return result;
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> tally(Actor a,List<Map<String,Object>> inputs,String batch){
        int ready=0,duplicates=0,invalid=0;var reports=new ArrayList<Map<String,Object>>();var seen=new HashSet<Object>();
        for(var row:inputs){
            var report=new LinkedHashMap<String,Object>();report.put("row",row.get("row"));
            try{
                if(Boolean.TRUE.equals(row.get("extra")))throw ApiError.bad("INVALID_ROW","列数超过模板");
                var d=ActivityDraft.parse((Map<String,Object>)row.get("values"));
                Object identity=d.activityCode()==null?List.of(d.kind(),d.title(),d.businessDate()):d.activityCode();
                if(!seen.add(identity)||repo.duplicate(a,d,"")){duplicates++;report.put("status","DUPLICATE");}
                else{if(batch!=null)repo.insert(a,d,batch);ready++;report.put("status","READY");}
            }catch(ApiError e){invalid++;report.put("status","INVALID");report.put("reason",e.getMessage());}
            reports.add(report);
        }
        return new LinkedHashMap<>(Map.of("ready",ready,"duplicate",duplicates,"invalid",invalid,"rows",reports));
    }
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String,Object> confirm(Actor request,String id,Map<String,Object> body,String key){
        Actor a=admin(request,true);Db.fields(body,"skipInvalid");
        if(!(body.get("skipInvalid") instanceof Boolean skip))throw ApiError.bad("INVALID_INPUT","请指定是否跳过问题行");
        return keys.execute(a,"OFFLINE_ACTIVITY_CONFIRM",key,List.of(id,skip),()->{
            repo.lock(a);var preview=repo.preview(a,id);
            if(preview.get("result") instanceof Map<?,?> r)return (Map<String,Object>)r;
            if(Boolean.TRUE.equals(preview.get("expired")))throw new ApiError(409,"IMPORT_EXPIRED","预检已过期");
            String hash=Db.str(preview,"file_sha256");var prior=repo.prior(a,hash);
            Map<String,Object> result;
            if(prior.isPresent()){result=prior.get();if(!skip&&((Number)result.get("skipped")).intValue()>0)throw problems();}
            else{
                String batch=Db.id();repo.start(a,batch,hash);
                var tally=tally(a,(List<Map<String,Object>>)preview.get("rows"),batch);
                int applied=(int)tally.get("ready"),skipped=(int)tally.get("invalid")+(int)tally.get("duplicate");
                if(applied==0||skipped>0&&!skip)throw problems();
                repo.finish(a,batch,applied,skipped);result=Map.of("importId",batch,"applied",applied,"skipped",skipped,"replayed",false);
                repo.audit(a,"OFFLINE_ACTIVITIES_IMPORTED",batch,null,result,"活动表格导入");
            }
            repo.receipt(a,id,result);return result;
        });
    }
    private static ApiError problems(){return ApiError.bad("IMPORT_PROBLEMS","请修正问题行，或明确跳过后导入至少一条有效活动");}
}
