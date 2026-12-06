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
                || !(value instanceof String text) || text.length() > 4000 || text.indexOf('\0') >= 0)
                throw ApiError.bad("INVALID_DRAFT_FIELDS", "合同草稿字段或长度不正确");
            patch.put(name, text.strip());
        });
        for (var id : new TreeSet<>(List.of(actor.id(), employee)))
            hr.lockEmployee(actor.company(), id, false);
        access.require(actor);
        var draft = drafts.get(actor.company(), employee, true);
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        var fields = (Map<?,?>)draft.get("fields");
        if (patch.entrySet().stream().allMatch(e -> Objects.equals(fields.get(e.getKey()), e.getValue())))
            return draft;
        drafts.update(actor, employee, version, patch);
        hr.audit(actor, "CONTRACT_DRAFT_UPDATED", employee, Map.of("version", version + 1), "更新未签合同草稿");
        return drafts.get(actor.company(), employee, false);
    }
}
