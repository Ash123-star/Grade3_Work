package cn.workpanel.module.organization.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.attachment.application.GeneratedFiles;
import cn.workpanel.module.organization.domain.ContractDates;
import cn.workpanel.module.organization.infrastructure.ContractDraftRepository;
import cn.workpanel.module.organization.infrastructure.HrRepository;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.io.IOException;
import java.util.*;

/** Draft editing plus the locked signing lifecycle: DRAFT -> PENDING_SIGNATURE -> SIGNED -> TERMINATED. */
@Service
public class ContractDraftService {
    private static final Set<String> FIELDS = Set.of("employer", "employee", "term", "work",
        "hours", "pay", "benefits", "protection", "termination", "additional");
    private static final List<String> REQUIRED = List.of("employer", "employee", "term", "work",
        "hours", "pay", "benefits", "protection", "termination");
    private final HrAccess access;
    private final HrRepository hr;
    private final HrService contracts;
    private final ContractDraftRepository drafts;
    private final ContractDocumentGenerator generator;
    private final BinaryFiles files;
    private final GeneratedFiles generated;
    private final TransactionTemplate tx;
    private final ContractDraftFailureRecorder failures;

    public ContractDraftService(HrAccess access, HrRepository hr, ContractDraftRepository drafts,
                                ContractDocumentGenerator generator, BinaryFiles files,
                                GeneratedFiles generated, PlatformTransactionManager manager,
                                ContractDraftFailureRecorder failures, HrService contracts) {
        this.contracts = contracts;
        this.access = access;
        this.hr = hr;
        this.drafts = drafts;
        this.generator = generator;
        this.files = files;
        this.generated = generated;
        this.tx = new TransactionTemplate(manager);
        this.failures = failures;
    }

    public record TemplateFile(byte[] bytes, String version, String filename) {}
    public record PreparedPackage(String id, String version, byte[] bytes) {}

    public TemplateFile templateFile(Actor request) {
        var actor = access.require(request);
        var custom = drafts.activeTemplate(actor.company());
        if (custom.isPresent()) {
            var row = custom.get();
            return new TemplateFile(files.bytes(row), Db.str(row, "template_version"), Db.str(row, "filename"));
        }
        return new TemplateFile(PoiPdfContractDocumentGenerator.template(), PoiPdfContractDocumentGenerator.TEMPLATE_VERSION, "contract.docx");
    }

    public byte[] template(Actor request){
        return templateFile(request).bytes();
    }

    public Map<String, Object> uploadTemplate(Actor request, String filename, byte[] bytes, String sourceNote) {
        var actor = access.require(request);
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".docx") || bytes == null || bytes.length < 4 || bytes[0] != 80 || bytes[1] != 75) {
            throw ApiError.bad("INVALID_CONTRACT_TEMPLATE", "请上传有效的 DOCX 劳动合同模板");
        }
        if (bytes.length > BinaryFiles.MAX_BYTES) {
            throw new ApiError(413, "FILE_TOO_LARGE", "合同模板不能超过 10 MiB");
        }
        String note = sourceNote == null ? "" : sourceNote.strip();
        if (note.length() > 500) throw ApiError.bad("INVALID_SOURCE_NOTE", "模板来源说明不能超过 500 字");
        try (var ignored = new XWPFDocument(new java.io.ByteArrayInputStream(bytes))) {
            // Validates DOCX archive and XML structure before storing in private OSS.
        } catch (Exception e) {
            throw ApiError.bad("INVALID_CONTRACT_TEMPLATE", "DOCX 模板内容无法解析，请核对文件");
        }
        String safe = filename.replaceAll("[\\\\/\\r\\n]", "_");
        if (safe.length() > 200) safe = safe.substring(safe.length() - 200);
        String version = "custom-" + Db.hash(bytes).substring(0, 12);
        var saved = files.saveContract(actor, safe, bytes, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        String attachmentId = Db.str(saved, "id");
        return Objects.requireNonNull(tx.execute(status -> {
            var fresh = access.require(request);
            lock(fresh, fresh.id());
            var result = drafts.saveCompanyTemplate(fresh, attachmentId, version, note);
            hr.audit(fresh, "CONTRACT_TEMPLATE_UPDATED", attachmentId, result, note.isBlank() ? "更新企业正式合同模板" : note);
            return result;
        }));
    }

    public PreparedPackage preparePackage(Actor request, Map<String, Object> body) {
        var actor = access.require(request);
        Db.fields(body, "title", "startsOn", "endsOn", "fields");
        var start = ContractDates.date(body, "startsOn");
        var end = ContractDates.date(body, "endsOn");
        if (start.isAfter(end)) throw ApiError.bad("INVALID_CONTRACT_DATE", "到期日不能早于开始日");
        var title = title(Db.required(body, "title"));
        if (title == null || title.indexOf(0) >= 0 || !(body.get("fields") instanceof Map<?, ?> fields)
                || !FIELDS.containsAll(fields.keySet()) || !fields.keySet().containsAll(REQUIRED)) {
            throw ApiError.bad("CONTRACT_INCOMPLETE", "请填全待签信息");
        }
        for (var entry : fields.entrySet()) {
            if (!(entry.getValue() instanceof String text) || text.length() > 4000 || text.indexOf(0) >= 0
                    || (REQUIRED.contains(entry.getKey()) && text.isBlank())) {
                throw ApiError.bad("INVALID_DRAFT_FIELDS", "请核对待签字段");
            }
        }
        var activeTemplate = drafts.activeTemplate(actor.company());
        byte[] customBytes = activeTemplate.map(files::bytes).orElse(null);
        String templateVersion = activeTemplate.map(r -> Db.str(r, "template_version")).orElse(PoiPdfContractDocumentGenerator.TEMPLATE_VERSION);
        var documents = generator.generate(Map.of("title", title, "employee_name", fields.get("employee"), "starts_on", start, "ends_on", end, "fields", fields), customBytes);
        byte[] zipBytes;
        try (var out = new java.io.ByteArrayOutputStream(); var zip = new java.util.zip.ZipOutputStream(out)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("待签合同.docx")); zip.write(documents.docx()); zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry("待签合同.pdf")); zip.write(documents.pdf()); zip.closeEntry();
            zip.finish();
            zipBytes = out.toByteArray();
        } catch (IOException e) {
            throw new ApiError(502, "CONTRACT_GENERATION_FAILED", "待签文件生成失败");
        }
        tx.executeWithoutResult(status -> {
            var fresh = access.require(request);
            lock(fresh, fresh.id());
            drafts.rememberUnsigned(fresh, templateVersion, Db.hash(documents.docx()), Db.hash(documents.pdf()));
        });
        var stored = generated.create(actor, "TEMPLATE", "unsigned.zip", zipBytes,
            List.of(Map.of("type", "HR_PREPARE", "id", templateVersion)));
        return new PreparedPackage(stored.id(), templateVersion, stored.bytes());
    }

    public byte[] prepare(Actor request, Map<String, Object> body) {
        return preparePackage(request, body).bytes();
    }

    public Map<String,Object> get(Actor request, String employee) {
        return drafts.get(access.require(request).company(), employee, false);
    }

    @Transactional
    public Map<String,Object> update(Actor request, String employee, Map<String,Object> body) {
        var actor = access.require(request);
        Db.fields(body, "version", "fields", "title", "startsOn", "endsOn");
        int version = Db.version(body);
        var patch = new LinkedHashMap<String,String>();
        if (body.containsKey("fields")) {
            if (!(body.get("fields") instanceof Map<?,?> input) || input.isEmpty())
                throw ApiError.bad("INVALID_DRAFT_FIELDS", "请提供要保存的草稿字段");
            input.forEach((key, value) -> {
                if (!(key instanceof String name) || !FIELDS.contains(name)
                    || !(value instanceof String text) || text.length() > 4000 || text.indexOf('\0') >= 0)
                    throw ApiError.bad("INVALID_DRAFT_FIELDS", "合同草稿字段或长度不正确");
                patch.put(name, text.strip());
            });
        }
        String title = body.containsKey("title") ? title(body.get("title")) : null;
        LocalDate startsOn = body.containsKey("startsOn") ? ContractDates.date(body, "startsOn") : null;
        LocalDate endsOn = body.containsKey("endsOn") ? ContractDates.date(body, "endsOn") : null;
        if (patch.isEmpty() && title == null && startsOn == null && endsOn == null)
            throw ApiError.bad("INVALID_DRAFT_FIELDS", "请提供要保存的草稿内容");
        for (var id : new TreeSet<>(List.of(actor.id(), employee)))
            hr.lockEmployee(actor.company(), id, false);
        access.require(actor);
        var draft = drafts.get(actor.company(), employee, true);
        if (!"DRAFT".equals(draft.get("status")))
            throw new ApiError(409, "CONTRACT_LOCKED", "合同已转待签或已签署，不能再修改草稿");
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        LocalDate effectiveStart = startsOn != null ? startsOn : dateOrNull(draft.get("starts_on"));
        LocalDate effectiveEnd = endsOn != null ? endsOn : dateOrNull(draft.get("ends_on"));
        if (effectiveStart != null && effectiveEnd != null && effectiveEnd.isBefore(effectiveStart))
            throw ApiError.bad("INVALID_CONTRACT_DATE", "到期日不能早于开始日");
        var fields = (Map<?,?>)draft.get("fields");
        boolean fieldsSame = patch.entrySet().stream().allMatch(e -> Objects.equals(fields.get(e.getKey()), e.getValue()));
        boolean metaSame = (title == null || title.equals(draft.get("title")))
            && (startsOn == null || startsOn.equals(dateOrNull(draft.get("starts_on"))))
            && (endsOn == null || endsOn.equals(dateOrNull(draft.get("ends_on"))));
        if (fieldsSame && metaSame) return draft;
        drafts.update(actor, employee, version, patch, title, startsOn, endsOn);
        hr.audit(actor, "CONTRACT_DRAFT_UPDATED", employee, Map.of("version", version + 1), "更新未签合同草稿");
        return drafts.get(actor.company(), employee, false);
    }

    @Transactional
    public Map<String,Object> submit(Actor request, String employee, Map<String,Object> body) {
        var actor = access.require(request);
        Db.fields(body, "version");
        int version = Db.version(body);
        lock(actor, employee);
        var draft = drafts.get(actor.company(), employee, true);
        if ("PENDING_SIGNATURE".equals(draft.get("status"))) {
            int current = ((Number) draft.get("version")).intValue();
            int generated = draft.get("generated_version") == null ? -1 : ((Number) draft.get("generated_version")).intValue();
            if (current == version || generated == version) return draft;
            throw ApiError.conflict();
        }
        if (!"DRAFT".equals(draft.get("status")))
            throw new ApiError(409, "CONTRACT_LOCKED", "合同已签署或已终止");
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        if (draft.get("title") == null || draft.get("starts_on") == null || draft.get("ends_on") == null)
            throw ApiError.bad("CONTRACT_INCOMPLETE", "请先填写合同名称和起止日期");
        var fields = (Map<?,?>)draft.get("fields");
        for (String key : REQUIRED)
            if (fields.get(key) == null || String.valueOf(fields.get(key)).isBlank())
                throw ApiError.bad("CONTRACT_INCOMPLETE", "请先填写完整合同条款");
        String docx;
        String pdf;
        try {
            byte[] customBytes = drafts.activeTemplate(actor.company()).map(files::bytes).orElse(null);
            var documents = generator.generate(draft, customBytes);
            String base = safeName(Db.str(draft, "employee_name"), Db.str(draft, "title"));
            docx = Db.str(files.saveContract(actor,base+".docx",documents.docx(),"application/vnd.openxmlformats-officedocument.wordprocessingml.document"), "id");
            pdf = Db.str(files.saveContract(actor,base+".pdf",documents.pdf(),"application/pdf"), "id");
        } catch (ApiError error) {
            recordAfterRollback(actor.company(), employee, version, error.code + ": " + error.getMessage());
            throw error;
        } catch (RuntimeException error) {
            recordAfterRollback(actor.company(), employee, version, "GENERATION_FAILED: " + error.getMessage());
            throw new ApiError(502, "CONTRACT_GENERATION_FAILED", "合同文件生成失败，请重试");
        }
        drafts.submit(actor, employee, version, version, docx, pdf,
            dateOrNull(draft.get("starts_on")), dateOrNull(draft.get("ends_on")));
        hr.audit(actor, "CONTRACT_SUBMITTED", employee,
            Map.of("version", version + 1, "generatedVersion", version, "docxAttachmentId", docx, "pdfAttachmentId", pdf),
            "合同转待签并生成同版 DOCX/PDF");
        return drafts.get(actor.company(), employee, false);
    }

    @Transactional
    public Map<String,Object> sign(Actor request, String employee, Map<String,Object> body) {
        var actor = access.require(request);
        Db.fields(body, "version", "signedOn", "attachmentId", "signedConfirmed");
        int version = Db.version(body);
        String signedAttachment = Db.required(body,"attachmentId");
        lock(actor, employee);
        var draft = drafts.get(actor.company(), employee, true);
        if (!"PENDING_SIGNATURE".equals(draft.get("status")))
            throw new ApiError(409, "CONTRACT_STATE", "只有待签合同可以确认签署");
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        LocalDate signedOn=ContractDates.signed(body,dateOrNull(draft.get("ends_on")));
        String pdfId=contracts.verifySignedFiles(actor,employee,signedAttachment,null);
        String contractId = Db.id();
        hr.createSignedContract(actor, contractId, employee, Db.str(draft, "title"),
            dateOrNull(draft.get("starts_on")), dateOrNull(draft.get("ends_on")), signedAttachment, signedOn, null);
        hr.replaceRecipients(contractId, Set.of(actor.id()));
        var contract = hr.contract(actor, contractId, false);
        contract.put("recipients", hr.recipients(contractId));
        if(pdfId!=null)contract.put("pdfId",pdfId);
        hr.saveVersion(actor, contractId, 1, contract);
        if (drafts.sign(actor, employee, version, contractId, signedAttachment, signedOn) != 1)
            throw ApiError.conflict();
        hr.audit(actor, "CONTRACT_SIGNED", contractId,
            Map.of("employeeId", employee, "version", 1, "signedOn", signedOn.toString()), "确认合同签署并归档");
        return drafts.get(actor.company(), employee, false);
    }

    @Transactional
    public Map<String,Object> terminate(Actor request, String employee, Map<String,Object> body) {
        var actor = access.require(request);
        Db.fields(body, "version", "reason", "effectiveOn");
        int version = Db.version(body);
        String reason = Db.required(body, "reason");
        if (reason.length() > 500) throw ApiError.bad("INVALID_REASON", "终止原因最多500字");
        LocalDate effectiveOn = body.containsKey("effectiveOn") ? ContractDates.date(body, "effectiveOn") : ContractDates.today();
        lock(actor, employee);
        var draft = drafts.get(actor.company(), employee, true);
        if ("TERMINATED".equals(draft.get("status")) && ((Number) draft.get("version")).intValue() == version + 1)
            return draft;
        if (!"SIGNED".equals(draft.get("status")) || draft.get("contract_id") == null)
            throw new ApiError(409, "CONTRACT_STATE", "只有已签署合同可以终止");
        if (((Number)draft.get("version")).intValue() != version) throw ApiError.conflict();
        String contractId = Db.str(draft, "contract_id");
        var current=hr.contract(actor,contractId,true);
        if(effectiveOn.isAfter(ContractDates.today()) || effectiveOn.isBefore(dateOrNull(current.get("starts_on")))
                ||effectiveOn.isAfter(dateOrNull(current.get("ends_on"))))
            throw ApiError.bad("INVALID_CONTRACT_DATE","终止日期须在合同期内且不晚于今天");
        if (hr.terminateContract(actor, contractId, reason, effectiveOn) != 1)
            throw new ApiError(409, "CONTRACT_STATE", "合同已终止或状态已变化");
        var contract = hr.contract(actor, contractId, false);
        contract.put("recipients", hr.recipients(contractId));
        hr.saveVersion(actor, contractId, ((Number) contract.get("version")).intValue(), contract);
        if (drafts.terminate(actor, employee, version, reason, effectiveOn) != 1)
            throw ApiError.conflict();
        hr.audit(actor, "CONTRACT_TERMINATED", contractId,
            Map.of("employeeId", employee, "effectiveOn", effectiveOn.toString(), "reason", reason), "终止合同");
        return drafts.get(actor.company(), employee, false);
    }

    /** Records diagnostics only after the failed transaction releases row locks. */
    private void recordAfterRollback(String company, String employee, int version, String message) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    failures.record(company, employee, version, message);
                }
            });
        } else {
            failures.record(company, employee, version, message);
        }
    }

    private void lock(Actor actor, String employee) {
        for (var id : new TreeSet<>(List.of(actor.id(), employee))) hr.lockEmployee(actor.company(), id, false);
        access.require(actor);
    }

    private static String title(Object value) {
        if (value == null) return null;
        if (!(value instanceof String text)) throw ApiError.bad("INVALID_TITLE", "合同名称必须是文本");
        String title = text.strip();
        if (title.length() > 200) throw ApiError.bad("INVALID_TITLE", "合同名称最多200字");
        return title.isEmpty() ? null : title;
    }

    private static LocalDate dateOrNull(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        String text = String.valueOf(value);
        return text.length() >= 10 ? LocalDate.parse(text.substring(0, 10)) : null;
    }

    private static String safeName(String employee, String title) {
        String value = ("劳动合同-" + (employee == null ? "" : employee) + "-" + (title == null ? "" : title)).strip();
        return value.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").substring(0, Math.min(value.length(), 120));
    }
}
