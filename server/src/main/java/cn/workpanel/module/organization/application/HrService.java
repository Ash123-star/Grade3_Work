package cn.workpanel.module.organization.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.organization.domain.ContractDates;
import cn.workpanel.module.organization.infrastructure.HrRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class HrService {
    private final HrRepository repo;
    private final HrAccess access;

    public HrService(HrRepository repo, HrAccess access) {
        this.repo = repo;
        this.access = access;
    }

    public List<Map<String, Object>> reminders(Actor request) {
        return repo.reminders(access.require(request));
    }

    public Map<String, Object> me(Actor request) {
        access.require(request);
        return Map.of("admin", true, "manage", true);
    }

    public List<Map<String, Object>> people(Actor request, int cursor, int limit) {
        Business.page(cursor, limit);
        return repo.people(access.require(request), cursor, limit);
    }

    @Transactional
    public void duties(Actor request, String id, Map<String, Object> body) {
        Actor actor = access.require(request);
        Db.fields(body, "duties", "version");
        String text = Db.required(body, "duties");
        if (text.length() > 4000) throw ApiError.bad("INVALID_DUTIES", "职责最多4000字");
        int version = Db.version(body);
        for (String person : new TreeSet<>(List.of(actor.id(), id))) repo.lockEmployee(actor.company(), person, false);
        access.require(actor);
        Db.conflict(repo.saveDuties(actor.company(), id, text, version));
        repo.audit(actor, "EMPLOYEE_DUTIES_UPDATED", id, Map.of("version", version + 1), "工作职责");
    }

    public Map<String, Object> list(Actor request, int cursor, int limit) {
        return list(request,"",cursor,limit);
    }
    public Map<String, Object> list(Actor request, String employee, int cursor, int limit) {
        Actor actor = access.require(request);
        Business.page(cursor, limit);
        if(employee.length()>128) throw ApiError.bad("INVALID_FILTER","员工标识过长");
        return Map.of("items", repo.contracts(actor, employee, cursor, limit), "total", repo.contractCount(actor.company(),employee));
    }

    public List<Map<String, Object>> history(Actor request, String id) {
        Actor actor = access.require(request);
        repo.contract(actor, id, false);
        return repo.versions(id);
    }

    public Map<String, Object> get(Actor request, String id) {
        return detail(access.require(request), id);
    }

    private Map<String, Object> detail(Actor actor, String id) {
        var contract = repo.contract(actor, id, false);
        contract.put("recipients", repo.recipients(id));
        return contract;
    }

    @Transactional
    public Map<String, Object> save(Actor request, String id, Map<String, Object> body) {
        return save(request,id,body,null);
    }

    Map<String,Object> archiveIntake(Actor actor,String item,Map<String,Object> body) {
        return save(actor,null,body,Objects.requireNonNull(item));
    }

    private Map<String,Object> save(Actor request,String id,Map<String,Object> body,String item) {
        Actor actor = access.require(request);
        Db.fields(body, "employeeId", "title", "startsOn", "endsOn", "attachmentId", "recipients", "version");
        int version = Db.version(body);
        String employee = Db.required(body, "employeeId");
        String title = Db.required(body, "title");
        String attachment = Db.required(body, "attachmentId");
        if (title.length() > 200) throw ApiError.bad("INVALID_TITLE", "标题最多200字");
        var start = ContractDates.date(body, "startsOn");
        var end = ContractDates.date(body, "endsOn");
        if (end.isBefore(start)) throw ApiError.bad("INVALID_CONTRACT_DATE", "到期日不能早于开始日");

        var recipients = Set.of(actor.id());
        if (body.containsKey("recipients") && !List.of(actor.id()).equals(body.get("recipients")))
            throw ApiError.bad("INVALID_RECIPIENTS", "合同提醒仅发送至本公司管理账号");

        // Serialize with account disablement and then recheck before archiving.
        var people = new TreeSet<>(List.of(actor.id(), employee));
        for (String person : people) repo.lockEmployee(actor.company(), person, false);
        access.require(actor);

        if (id == null) {
            if (version != 0) throw ApiError.conflict();
            id = Db.id();
            repo.lockEligibleAttachment(actor, attachment);
            if(item!=null) repo.requireIntake(actor,item,attachment);
            else if (repo.attachmentInUse(attachment))
                throw ApiError.bad("ATTACHMENT_IN_USE", "附件已被使用，请重新上传合同专用附件");
            repo.createContract(actor, id, employee, title, start, end, attachment);
        } else {
            var old = repo.contract(actor, id, true);
            if ("TERMINATED".equals(old.get("status")))
                throw new ApiError(409, "CONTRACT_TERMINATED", "已终止合同不能修订，请归档新合同");
            if (((Number) old.get("version")).intValue() != version) throw ApiError.conflict();
            if (!attachment.equals(old.get("attachment_id")))
                throw ApiError.bad("CONTRACT_ATTACHMENT_IMMUTABLE", "合同附件归档后不可替换，请归档新合同");
            Db.conflict(repo.updateContract(actor, id, employee, title, start, end, version));
        }
        repo.replaceRecipients(id, recipients);
        var saved = detail(actor, id);
        repo.saveVersion(actor, id, version + 1, saved);
        repo.audit(actor, "CONTRACT_ARCHIVED", id, Map.of("version", version + 1), "合同归档/修订");
        return saved;
    }

}
