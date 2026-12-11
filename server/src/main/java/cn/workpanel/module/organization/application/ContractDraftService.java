package cn.workpanel.module.organization.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.organization.infrastructure.ContractDraftRepository;
import cn.workpanel.module.organization.infrastructure.HrRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ContractDraftService {
    private static final Set<String> FIELDS = Set.of("employer", "employee", "term", "work",
        "hours", "pay", "benefits", "protection", "termination", "additional");
    private final HrAccess access;
    private final HrRepository hr;
    private final ContractDraftRepository drafts;

    public ContractDraftService(HrAccess access, HrRepository hr, ContractDraftRepository drafts) {
        this.access = access;
        this.hr = hr;
        this.drafts = drafts;
    }

    public Map<String,Object> get(Actor request, String employee) {
        return drafts.get(access.require(request).company(), employee, false);
    }

    @Transactional
    public Map<String,Object> update(Actor request, String employee, Map<String,Object> body) {
        var actor = access.require(request);
        Db.fields(body, "version", "fields");
        int version = Db.version(body);
        if (!(body.get("fields") instanceof Map<?,?> input) || input.isEmpty())
            throw ApiError.bad("INVALID_DRAFT_FIELDS", "请提供要保存的草稿字段");
        var patch = new LinkedHashMap<String,String>();
        input.forEach((key, value) -> {
            if (!(key instanceof String name) || !FIELDS.contains(name)
                || !(value instanceof String text) || text.length() > 4000 || text.matches("(?s).*[\\p{Cntrl}&&[^\\r\\n\\t]].*"))
                throw ApiError.bad("INVALID_DRAFT_FIELDS", "合同草稿字段或长度不正确");
            patch.put(name, text.strip());
        });
        for (var id : new TreeSet<>(List.of(actor.id(), employee)))
            hr.lockEmployee(actor.company(), id, false);
        access.require(actor);
        var draft = drafts.get(actor.company(), employee, true);
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        if(!"DRAFT".equals(draft.get("status")))throw new ApiError(409,"CONTRACT_IMMUTABLE","请先退回草稿或为已签合同新建修订草稿");
        var fields = (Map<?,?>)draft.get("fields");
        if (patch.entrySet().stream().allMatch(e -> Objects.equals(fields.get(e.getKey()), e.getValue())))
            return draft;
        drafts.update(actor, employee, version, patch);
        hr.audit(actor, "CONTRACT_DRAFT_UPDATED", employee, Map.of("version", version + 1), "更新未签合同草稿");
        return drafts.get(actor.company(), employee, false);
    }

    @Transactional
    public Map<String,Object> transition(Actor request,String employee,Map<String,Object> body) {
        var actor=access.require(request);
        Db.fields(body,"version","status","termType","startsOn","endsOn","signedOn","attachmentId","confirmSigned","newAgreement","reason");
        int version=Db.version(body);String target=Db.required(body,"status"),reason=Db.required(body,"reason");
        if(reason.length()>500)throw ApiError.bad("INVALID_FIELD","原因最多500字");
        for(String id:new TreeSet<>(List.of(actor.id(),employee)))hr.lockEmployee(actor.company(),id,false);
        access.require(actor);var old=drafts.get(actor.company(),employee,true);
        if(((Number)old.get("version")).intValue()!=version)throw ApiError.conflict();
        cn.workpanel.module.organization.domain.ContractLifecycle.transition(Db.str(old,"status"),target,Boolean.TRUE.equals(body.get("newAgreement")));
        var start=storedDate(old.get("starts_on"));var end=storedDate(old.get("ends_on"));var signed=storedDate(old.get("signed_on"));
        String type=Db.str(old,"term_type"),archive=old.get("archive_id")==null?null:Db.str(old,"archive_id");
        if(target.equals("READY_TO_SIGN")) {
            type=Db.required(body,"termType");
            start=cn.workpanel.module.organization.domain.ContractLifecycle.date(body.get("startsOn"),"开始日期",true);
            end=cn.workpanel.module.organization.domain.ContractLifecycle.date(body.get("endsOn"),"结束日期",false);
            cn.workpanel.module.organization.domain.ContractLifecycle.ready((Map<?,?>)old.get("fields"),type,start,end);
        }else if(target.equals("SIGNED")) {
            if(!Boolean.TRUE.equals(body.get("confirmSigned")))throw ApiError.bad("SIGNATURE_CONFIRMATION_REQUIRED","请人工确认附件是双方签署后的合同");
            signed=cn.workpanel.module.organization.domain.ContractLifecycle.date(body.get("signedOn"),"签署日期",true);
            if(signed.isAfter(cn.workpanel.module.organization.domain.ContractDates.today()))throw ApiError.bad("INVALID_CONTRACT_DATE","签署日期不能在未来");
            String file=Db.required(body,"attachmentId");hr.lockEligibleAttachment(actor,file);
            if(hr.attachmentInUse(file))throw ApiError.bad("ATTACHMENT_IN_USE","请上传独立的签署附件");
            archive=Db.id();hr.createContract(actor,archive,employee,"劳动合同",start,end,file);
            hr.contractState(actor,archive,"SIGNED");hr.saveVersion(actor,archive,1,hr.contract(actor,archive,false));
        }else if(target.equals("ENDED")) {
            hr.contractState(actor,archive,"ENDED");
            var ended=hr.contract(actor,archive,false);hr.saveVersion(actor,archive,((Number)ended.get("version")).intValue(),ended);
        }else if(target.equals("DRAFT")) {
            signed=null;archive=null;type="";start=null;end=null;
        }
        drafts.transition(actor,employee,version,target,type,start,end,signed,archive);
        hr.audit(actor,"CONTRACT_STATUS_CHANGED",employee,Map.of("from",old.get("status"),"to",target,"version",version+1),reason);
        return drafts.get(actor.company(),employee,false);
    }

    private static java.time.LocalDate storedDate(Object value) {
        return value==null?null:java.time.LocalDate.parse(value.toString());
    }
}
