package cn.workpanel.module.customer.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.module.customer.infrastructure.CustomerTransferRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
public class CustomerTransferService {
    public static final List<String> HEADERS=List.of("客户类型","客户名称","联系电话","联系邮箱","微信号","常住城市/地址","客户来源","客户等级","生命周期","标签","所属行业","信用代码","商城外部编号","备注","企业规模");
    private static final List<String> FIELDS=List.of("kind","name","phone","email","wechat","address","source","tier","lifecycleStage","tags","industry","creditCode","externalId","note","companyScale");
    private static final Map<String,Map<String,String>> IMPORT_LABELS=Map.of(
        "source",Map.of("商城","MALL","线上商城","MALL","赛演","PERFORMANCE","私宴","PRIVATE_BANQUET","参访","COMPANY_VISIT","企业参访","COMPANY_VISIT","沙龙","SALON","伙伴推荐","PARTNER_REFERRAL","其他","OTHER"),
        "tier",Map.of("普通客户","NORMAL","普通","NORMAL","VIP客户","VIP","VIP","VIP"),
        "lifecycleStage",Map.of("线索","LEAD","潜客","PROSPECT","活跃","ACTIVE_CUSTOMER","流失风险","AT_RISK","归档","ARCHIVED"),
        "companyScale",Map.of("微型","MICRO","小型","SMALL","中型","MEDIUM","大型","LARGE"));
    private final CustomerRepository customers;private final CustomerTransferRepository transfers;
    private final CurrentActors actors;private final CustomerSharingService sharing;private final CommandKeys keys;
    public CustomerTransferService(CustomerRepository customers,CustomerTransferRepository transfers,CurrentActors actors,CustomerSharingService sharing,CommandKeys keys) {
        this.customers=customers;this.transfers=transfers;this.actors=actors;this.sharing=sharing;this.keys=keys;
    }
    private Actor founder(Actor a){Actor current=actors.fresh(a);CustomerSharing.requireFounder(current);return current;}
    public SpreadsheetFiles.File template(Actor request){founder(request);return SpreadsheetFiles.write("客户导入模板","xlsx",HEADERS,List.of(
        List.of("企业","示例企业（请替换）","","","","","线上商城","VIP客户","线索","","","","","","中型")));}

    @Transactional public Map<String,Object> preview(Actor request,String filename,byte[] bytes) {
        Actor a=founder(request);var table=SpreadsheetFiles.read(filename,bytes);
        if(table.isEmpty())throw ApiError.bad("EMPTY_IMPORT","文件没有表头，请下载模板");
        var columns=table.getFirst();var mapping=new ArrayList<String>();
        for(String column:columns) {
            String key=column.trim();int index=HEADERS.indexOf(key);
            if(index>=0)key=FIELDS.get(index);
            if(!FIELDS.contains(key)||mapping.contains(key))throw ApiError.bad("INVALID_IMPORT_COLUMNS","存在未知或重复列，请使用客户导入模板");
            mapping.add(key);
        }
        if(!mapping.contains("name"))throw ApiError.bad("INVALID_IMPORT_COLUMNS","缺少客户名称列");
        var rows=new ArrayList<Map<String,Object>>();var identities=new HashSet<String>();
        for(int i=1;i<table.size();i++) {
            var cells=table.get(i);if(cells.stream().allMatch(String::isBlank))continue;
            var body=new LinkedHashMap<String,Object>();body.put("kind","INDIVIDUAL");
            var row=new LinkedHashMap<String,Object>();row.put("row",i+1);
            try {
                if(cells.size()>mapping.size()&&cells.subList(mapping.size(),cells.size()).stream().anyMatch(v->!v.isBlank()))throw ApiError.bad("INVALID_ROW","数据列多于表头");
                for(int c=0;c<mapping.size();c++)body.put(mapping.get(c),c<cells.size()?cells.get(c).trim():"");
                String kind=Db.str(body,"kind");body.put("kind",switch(kind){case "企业","企业客户","ENTERPRISE"->"ENTERPRISE";case "","个人","个人客户","INDIVIDUAL"->"INDIVIDUAL";default->kind;});
                body.computeIfPresent("tier",(k,v)->v.toString().strip().toUpperCase(Locale.ROOT));
                IMPORT_LABELS.forEach((key,labels)->body.computeIfPresent(key,(k,v)->labels.getOrDefault(v.toString(),v.toString())));
                if(body.containsKey("tags"))body.put("tags",Arrays.stream(Db.str(body,"tags").split("[,，]")).map(String::strip).filter(s->!s.isEmpty()).toList());
                var draft=CustomerDraft.parse(body,false);
                var identity=new ArrayList<String>();identity.add("name:"+draft.kind()+":"+draft.name().toLowerCase(Locale.ROOT));
                if(!draft.phone().isEmpty())identity.add("phone:"+draft.phone());
                if(!draft.email().isEmpty())identity.add("email:"+draft.email().toLowerCase(Locale.ROOT));
                if(draft.externalId()!=null)identity.add("external:"+draft.externalId());
                if(draft.profile().get("creditCode")!=null)identity.add("credit:"+draft.profile().get("creditCode"));
                boolean repeated=identity.stream().anyMatch(identities::contains)||transfers.duplicate(a,draft);
                row.put("status",repeated?"DUPLICATE":"READY");row.put("message",repeated?"已有相同名称、联系方式或外部编号，跳过且不覆盖":"可导入");
                identities.addAll(identity);row.put("body",body);
            } catch(ApiError error){row.put("status","INVALID");row.put("message",error.getMessage());row.put("body",body);}
            rows.add(row);
        }
        if(rows.isEmpty())throw ApiError.bad("EMPTY_IMPORT","文件仅有表头，请填写客户资料后再上传");
        String safe=filename.replaceAll("[\\\\/\\r\\n]","_");if(safe.length()>200)safe=safe.substring(safe.length()-200);
        var saved=transfers.savePreview(a,safe,rows);
        return Map.of("id",saved.get("id"),"filename",safe,"rows",rows,"ready",count(rows,"READY"),"duplicate",count(rows,"DUPLICATE"),"invalid",count(rows,"INVALID"));
    }
    private static long count(List<Map<String,Object>> rows,String status){return rows.stream().filter(r->status.equals(r.get("status"))).count();}
    @Transactional public Map<String,Object> confirm(Actor request,String id,boolean skipInvalid,String key) {
        Actor a=founder(request);customers.lockProfileWrites(a);
        if(key==null||!key.matches("[A-Za-z0-9:_.-]{1,128}"))throw ApiError.bad("INVALID_IDEMPOTENCY_KEY","需要有效的请求标识");
        var batch=transfers.batch(a,id,true);
        if(batch.get("result") instanceof Map<?,?> result)return new LinkedHashMap<>(cast(result));
        if(Boolean.TRUE.equals(batch.get("expired")))throw new ApiError(409,"IMPORT_EXPIRED","预览已过期，请重新选择文件");
        @SuppressWarnings("unchecked") var rows=(List<Map<String,Object>>)batch.get("rows");
        if(count(rows,"INVALID")>0&&!skipInvalid)throw ApiError.bad("IMPORT_HAS_ERRORS","请明确确认仅导入可用行，或修正文件后重试");
        return keys.execute(a,"CUSTOMER_IMPORT",key,Map.of("batchId",id,"skipInvalid",skipInvalid),()->{
            int imported=0,duplicate=0,invalid=0;
            for(var row:rows) {
                if("INVALID".equals(row.get("status"))){invalid++;continue;}
                var body=cast((Map<?,?>)row.get("body"));var draft=CustomerDraft.parse(body,false);
                if("DUPLICATE".equals(row.get("status"))||transfers.duplicate(a,draft)){duplicate++;continue;}
                var customer=customers.create(a,draft,List.of());customers.audit(a,"CUSTOMER_CREATED",Db.str(customer,"id"),null,customer,"批量导入");imported++;
            }
            var receipt=Map.<String,Object>of("id",id,"imported",imported,"duplicate",duplicate,"invalid",invalid);
            transfers.complete(a,id,receipt);customers.audit(a,"CUSTOMER_IMPORTED",id,null,receipt,"");return receipt;
        });
    }
    private static Map<String,Object> cast(Map<?,?> map){var result=new LinkedHashMap<String,Object>();map.forEach((k,v)->result.put(k.toString(),v));return result;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public SpreadsheetFiles.File export(Actor request,String search,String kind,String format) {
        return export(request,search,kind,format,Map.of());
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public SpreadsheetFiles.File export(Actor request,String search,String kind,String format,Map<String,String> filters) {
        Actor a=actors.fresh(request);var rows=new ArrayList<List<String>>();
        if(search.length()>100||!Set.of("","INDIVIDUAL","ENTERPRISE").contains(kind))throw ApiError.bad("INVALID_FILTER","查询条件无效");
        for(int cursor=0;;cursor+=100) {
            var page=sharing.list(a,search.trim(),kind,filters,cursor,100);
            if(((Number)page.get("total")).longValue()>2000)throw ApiError.bad("EXPORT_TOO_LARGE","超过2000条，请缩小筛选范围");
            for(Object item:(List<?>)page.get("items")) {
                var customer=cast((Map<?,?>)item);var values=new ArrayList<String>();
                for(String field:FIELDS){
                    String value=Db.str(customer,field);
                    if(field.equals("kind"))value=value.equals("ENTERPRISE")?"企业客户":value.isEmpty()?"":"个人客户";
                    if(field.equals("tier"))value=switch(value){case "VIP"->"VIP客户";case "NORMAL"->"普通客户";default->"";};
                    if(field.equals("tags")&&customer.get(field) instanceof List<?> tags)value=String.join(",",tags.stream().map(Object::toString).toList());
                    values.add(value);
                }
                rows.add(values);
            }
            if(page.get("nextCursor")==null)break;
        }
        return SpreadsheetFiles.write("客户基础资料",format,HEADERS,rows);
    }
}
