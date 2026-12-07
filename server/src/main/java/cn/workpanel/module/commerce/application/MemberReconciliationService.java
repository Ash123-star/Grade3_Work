package cn.workpanel.module.commerce.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.module.commerce.domain.MemberValueImport;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository;
import cn.workpanel.shared.application.CommandKeys;
import cn.workpanel.shared.application.CurrentActors;
import cn.workpanel.shared.application.DesignatedAdministrator;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberReconciliationService {
    public record ExternalUse(String expectedUsed, String amount, String evidenceRef, String reason, OffsetDateTime businessAt) {}
    private final MemberValueRepository ledger;
    private final CurrentActors actors;
    private final DesignatedAdministrator administrator;
    private final CommandKeys keys;

    public MemberReconciliationService(MemberValueRepository ledger, CurrentActors actors,
                                       DesignatedAdministrator administrator, CommandKeys keys) {
        this.ledger = ledger;
        this.actors = actors;
        this.administrator = administrator;
        this.keys = keys;
    }

    @Transactional
    public Map<String,Object> record(Actor request, String customer, String source, ExternalUse use, String key) {
        var initial = actors.fresh(request);
        requireAdmin(initial);
        ledger.lockCustomer(initial, customer);
        var actor = actors.locked(initial);
        requireAdmin(actor);
        if (use == null || use.evidenceRef() == null || !use.evidenceRef().matches("[\\p{L}\\p{N}._:/-]{1,120}")
            || use.reason() == null || use.reason().isBlank() || use.reason().length() > 500 || use.businessAt() == null)
            throw ApiError.bad("INVALID_RECONCILIATION", "请填写外部逐笔凭据编号、实际发生时间和未在本地登记的核对依据");
        var expected = MemberValueImport.money(use.expectedUsed());
        var amount = MemberValueImport.money(use.amount());
        if (amount.signum() == 0) throw ApiError.bad("INVALID_RECONCILIATION", "补记金额必须大于零");
        return keys.execute(actor, "MEMBER_EXTERNAL_USE", key, Map.of("customer",customer,"source",source,"use",use), () -> {
            var reported = ledger.reconciliationSnapshot(actor,customer,source)
                .orElseThrow(() -> conflict("请选择该客户最新、非期初且已核实累计已省的批次"));
            var summary = ledger.summary(actor,customer);
            var used = new BigDecimal((String)summary.get("used"));
            var before = new BigDecimal((String)summary.get("balance"));
            if (expected.compareTo(used) != 0 || amount.compareTo(reported.subtract(used)) > 0 || amount.compareTo(before) > 0)
                throw conflict("本地已用已变化，或补记金额超过可核对差额或余额；请重新核对");
            var after = before.subtract(amount);
            // Private evidence is stored separately; employee history gets only the accounting event.
            String id = ledger.append(actor,customer,new MemberValueRepository.Entry("DEBIT",amount,before,after,use.businessAt(),
                Map.of("type","EXTERNAL","content","外部已兑现补记"),key,null,null,null,null));
            if (!ledger.recordEvidence(actor,customer,id,source,use.evidenceRef(),use.reason().strip()))
                throw conflict("此外部凭据已登记，请核对原交易");
            ledger.allocate(actor,customer,id,amount);
            return Map.of("id",id,"balance",after.toPlainString(),"used",used.add(amount).toPlainString());
        });
    }

    private void requireAdmin(Actor actor) {
        if (!administrator.allows(actor.company(),actor.id())) throw ApiError.forbidden();
    }
    private static ApiError conflict(String message) { return new ApiError(409,"MEMBER_RECONCILIATION_CONFLICT",message); }
}
