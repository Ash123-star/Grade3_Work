package cn.workpanel.module.organization.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.module.organization.infrastructure.HrRepository;
import cn.workpanel.module.organization.infrastructure.HrAdministrator;
import cn.workpanel.shared.application.CurrentActors;
import org.springframework.stereotype.Service;

/** 员工档案与合同读写均限本公司配置的唯一管理账号。 */
@Service
public class HrAccess {
    private final HrRepository repo;
    private final CurrentActors actors;

    private final HrAdministrator administrator;
    public HrAccess(HrRepository repo, CurrentActors actors, HrAdministrator administrator) {
        this.repo = repo;
        this.actors = actors;
        this.administrator = administrator;
    }

    public Actor require(Actor request) {
        Actor actor = actors.fresh(request);
        if (!administrator.allows(actor.company(), actor.id())) throw ApiError.forbidden();
        return actor;
    }

    public boolean isContract(String attachment) {
        return repo.isContractAttachment(attachment);
    }

    public void attachment(Actor actor, String id) {
        require(actor);
        repo.requireCompanyAttachment(actor.company(), id);
    }
}
