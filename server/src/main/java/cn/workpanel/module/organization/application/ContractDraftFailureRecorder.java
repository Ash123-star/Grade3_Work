package cn.workpanel.module.organization.application;

import cn.workpanel.module.organization.infrastructure.ContractDraftRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Persists retry diagnostics even when the submit transaction rolls back. */
@Component
public class ContractDraftFailureRecorder {
    private final ContractDraftRepository drafts;
    public ContractDraftFailureRecorder(ContractDraftRepository drafts) { this.drafts = drafts; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String company, String employee, int version, String message) {
        drafts.failed(company, employee, version, message);
    }
}
