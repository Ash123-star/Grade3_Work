package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.commerce.domain.MemberOrderSheet;
import cn.workpanel.module.commerce.domain.MemberSettlement;
import cn.workpanel.module.commerce.infrastructure.MemberSettlementRepository;
import cn.workpanel.shared.application.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.workpanel.shared.application.SpreadsheetFiles.NumericColumn.*;

@Service
public class MemberOrderSheetService {
    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final Map<String, SpreadsheetFiles.NumericColumn> TYPES = Map.of(
        "手机号", IDENTIFIER, "订单编号", IDENTIFIER, "交易单号", IDENTIFIER, "快递单号", IDENTIFIER,
        "订单金额", DECIMAL, "实付金额", DECIMAL, "会员权益已省金额", DECIMAL, "下单时间", DATE, "会员到期日", DATE);
    private final DesignatedAdministrator administrator;
    private final MemberSettlementRepository settlement;
    private final CommandKeys keys;
    private final CurrentActors actors;
    private final BinaryFiles files;
    private final TransactionTemplate tx;

    @Autowired
    public MemberOrderSheetService(
        DesignatedAdministrator administrator,
        MemberSettlementRepository settlement,
        CommandKeys keys,
        CurrentActors actors,
        BinaryFiles files,
        PlatformTransactionManager manager
    ) {
        this.administrator = administrator;
        this.settlement = settlement;
        this.keys = keys;
        this.actors = actors;
        this.files = files;
        this.tx = manager == null ? null : new TransactionTemplate(manager);
    }

    public MemberOrderSheetService(
        DesignatedAdministrator administrator,
        MemberSettlementRepository settlement,
        CommandKeys keys,
        CurrentActors actors
    ) {
        this(administrator, settlement, keys, actors, null, null);
    }

    private void require(Actor actor) {
        if (!administrator.allows(actor.company(), actor.id())) throw ApiError.forbidden();
    }

    public SpreadsheetFiles.File template(Actor actor, String format) {
        require(actor);
        if (!"xlsx".equalsIgnoreCase(format)) throw ApiError.bad("INVALID_FORMAT", "请使用商城原表 XLSX");
        return SpreadsheetFiles.write("线上商城订单导出模板", "xlsx", MemberOrderSheet.HEADERS, List.of(), MemberOrderSheet.SHEET);
    }

    public MemberOrderSheet.Preview preview(Actor actor, String name, byte[] bytes) {
        return preview(actor, name, bytes, null, null);
    }

    public MemberOrderSheet.Preview preview(Actor actor, String name, byte[] bytes, String priorName, byte[] priorBytes) {
        var rows = source(actor, name, bytes);
        var comparison = priorBytes == null ? null : cn.workpanel.module.commerce.domain.OrderComparison.compare(source(actor, priorName, priorBytes), rows);
        var prepared = prepare(actor, rows, Db.hash(bytes), false);
        var plan = prepared.plan();
        require(actor);
        var masked = new ArrayList<MemberOrderSheet.Order>();
        for (int i = 0; i < prepared.orders().size(); i++) {
            var order = prepared.orders().get(i);
            var line = plan.lines().get(i);
            var issues = new ArrayList<>(order.issues());
            issues.add(line.message());
            String user = order.userName();
            String label = user.isEmpty() ? "" : user.substring(0, user.offsetByCodePoints(0, 1)) + "***";
            masked.add(new MemberOrderSheet.Order(order.orderId(), order.rows(), order.products(), label, order.orderAmount(),
                order.paidAmount(), order.openingUsed(), order.expiresOn(), order.orderState(), order.paymentState(), List.copyOf(issues)));
        }
        return new MemberOrderSheet.Preview(rows.size(), masked, comparison, plan.lines(), plan.valid(), plan.reason(),
            plan.valid() ? prepared.token() : null);
    }

    private record Prepared(List<MemberOrderSheet.Order> orders, MemberSettlement.Plan plan, String token, LocalDate day) {}

    private Prepared prepare(Actor actor, List<MemberOrderSheet.Source> rows, String hash, boolean lock) {
        var day = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var orders = MemberOrderSheet.preview(rows).orders();
        var clients = settlement.customers(actor.company(), rows.stream().map(r -> r.text("会员备注"))
            .filter(n -> !n.isBlank()).distinct().toList(), lock);
        var prior = settlement.prior(actor.company(), orders.stream().map(MemberOrderSheet.Order::orderId).toList());
        var plan = MemberSettlement.plan(rows, orders, clients, prior, day);
        String token = Db.hash(actor.company() + ":" + actor.id() + ":" + hash + ":" + day + ":" + plan);
        return new Prepared(orders, plan, token, day);
    }

    public Map<String, Object> confirm(Actor request, String name, byte[] bytes, String token, String key) {
        var rows = source(request, name, bytes);
        Actor current = actors.fresh(request);
        require(current);
        String hash = Db.hash(bytes);
        String safeName = name.replaceAll("[\\\\/\\r\\n]", "_");
        if (safeName.length() > 200) safeName = safeName.substring(safeName.length() - 200);
        // Save the confirmed original workbook to private OSS outside the DB settlement transaction.
        String archiveId = files == null ? null : Db.str(files.save(current, safeName, bytes, XLSX_MIME), "id");
        return Objects.requireNonNull(tx).execute(status -> {
            var actor = actors.locked(request);
            require(actor);
            return keys.execute(actor, "MEMBER_IMPORT_V4", key, Map.of("hash", hash, "previewToken", token), () -> {
                settlement.lockCompany(actor);
                var prepared = prepare(actor, rows, hash, true);
                if (!prepared.plan().valid() || !prepared.token().equals(token)) {
                    throw new ApiError(409, "PREVIEW_CHANGED", "文件、客户或会员期已变化，请重新预检");
                }
                require(actor);
                return settlement.apply(actor, prepared.plan(), hash, rows.size(), prepared.day(), archiveId);
            });
        });
    }

    public SpreadsheetFiles.File archiveFile(Actor request, String batchId) {
        Actor actor = actors.fresh(request);
        require(actor);
        var file = settlement.archiveAttachment(actor.company(), batchId);
        byte[] bytes = files.bytes(file);
        require(actors.fresh(request));
        return new SpreadsheetFiles.File(Db.str(file, "filename"), XLSX_MIME, bytes);
    }

    public List<MemberOrderSheet.Source> source(Actor actor, String name, byte[] bytes) {
        require(actor);
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx") || name.length() > 255 || bytes.length < 4 || bytes[0] != 80 || bytes[1] != 75) {
            throw ApiError.bad("INVALID_IMPORT_FILE", "文件名无效");
        }
        if (bytes.length > 1024 * 1024) throw new ApiError(413, "COMMERCE_FILE_TOO_LARGE", "文件上限为1 MiB");
        return MemberOrderSheet.rows(SpreadsheetFiles.read(name, bytes, TYPES, 1, MemberOrderSheet.SHEET));
    }
}
