package cn.workpanel.module.organization.application;
import cn.workpanel.core.*;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.organization.domain.ContractDates;
import cn.workpanel.module.organization.domain.EmployeeInput;
import cn.workpanel.module.organization.domain.OrganizationPolicy;
import cn.workpanel.module.organization.infrastructure.HrRepository;
import cn.workpanel.module.organization.infrastructure.OrganizationRepository;
import cn.workpanel.module.review.application.ReviewRoutingService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
public class HrService {
    private final HrRepository repo;
    private final HrAccess access;

    private final BinaryFiles files;
    private final OrganizationRepository organization;
    private final ReviewRoutingService routing;

    public HrService(HrRepository repo, HrAccess access, BinaryFiles files,
                     OrganizationRepository organization, ReviewRoutingService routing) {
        this.files = files;
        this.repo = repo;
        this.access = access;
        this.organization = organization;
        this.routing = routing;
    }

    public List<Map<String, Object>> reminders(Actor request) {
        return repo.reminders(access.require(request), ContractDates.today());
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

    /** 手工维护员工月薪；合同归档同步与手工编辑共用同一版本记录。 */
    @Transactional
    public Map<String,Object> salary(Actor request,String id,Map<String,Object> body) {
        Actor actor = access.require(request);
        Db.fields(body, "monthlySalary", "version");
        int version = Db.version(body);
        String salary = EmployeeInput.salary(body.get("monthlySalary"));
        for (String person : new TreeSet<>(List.of(actor.id(), id))) repo.lockEmployee(actor.company(), person, false);
        access.require(actor);
        var saved = repo.saveSalary(actor.company(), id, salary, version, actor.id());
        if (saved.isEmpty()) throw ApiError.conflict();
        repo.audit(actor, "EMPLOYEE_SALARY_UPDATED", id, saved, "员工个人资料薪资");
        return saved;
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> list(Actor request,String employee,String search,String filter,int cursor,int limit){
        Actor actor=access.require(request);
        Business.page(cursor,limit);
        if(employee.length()>128||search.length()>200||search.indexOf(0)>=0||employee.indexOf(0)>=0)
            throw ApiError.bad("INVALID_FILTER","员工标识或查询内容无效");
        return repo.contracts(actor,employee,search.strip(),filter,cursor,limit,ContractDates.today());
    }

    public List<Map<String, Object>> history(Actor request, String id) {
        Actor actor = access.require(request);
        repo.contract(actor, id, false);
        return repo.versions(id);
    }

    public Map<String,Object> original(Actor request,String id,int version,boolean pdf){
        var file=repo.original(access.require(request),id,version,pdf);
        var bytes=files.bytes(file);
        access.require(request);
        file.put("data",bytes);
        return file;
    }

    public Map<String, Object> get(Actor request, String id) {
        return detail(access.require(request), id);
    }

    private Map<String, Object> detail(Actor actor, String id) {
        var contract = repo.contract(actor, id, false);
        contract.put("recipients", repo.recipients(id));
        if (contract.get("monthly_salary") != null) contract.put("monthlySalary", contract.get("monthly_salary").toString());
        return contract;
    }

    @Transactional
    public Map<String,Object> terminate(Actor request,String id,Map<String,Object> body){
        var actor=access.require(request);
        Db.fields(body,"version","effectiveOn","reason");
        int version=Db.version(body);
        String reason = terminationReason(body);
        var day = ContractDates.date(body, "effectiveOn");
        String employee = Db.str(repo.contract(actor, id, false), "employee_id");
        lockTermination(actor, employee);
        repo.lockRelatedDraft(actor, id);
        var current = repo.contract(actor, id, true);
        if (!Integer.valueOf(version).equals(current.get("version"))) throw ApiError.conflict();
        return terminateLocked(actor, current, day, reason);
    }

    static String terminationReason(Map<String, Object> body) {
        String reason = Db.required(body, "reason").strip();
        if (reason.isEmpty() || reason.length() > 500 || reason.indexOf(0) >= 0)
            throw ApiError.bad("INVALID_REASON", "终止原因须为1至500字");
        return reason;
    }

    void lockTermination(Actor actor, String employee) {
        organization.lockCompany(actor.company());
        for (String person : new TreeSet<>(List.of(actor.id(), employee)))
            repo.lockEmployee(actor.company(), person, person.equals(employee));
        access.require(actor);
    }

    /** 两个终止入口均在持有公司、员工及合同相关行锁时调用。 */
    Map<String, Object> terminateLocked(Actor actor, Map<String, Object> current, LocalDate day, String reason) {
        if (!"SIGNED".equals(current.get("status"))) throw ApiError.conflict();
        var start = LocalDate.parse(Db.str(current, "starts_on"));
        var end = LocalDate.parse(Db.str(current, "ends_on"));
        if (day.isAfter(ContractDates.today()) || day.isBefore(start) || day.isAfter(end))
            throw ApiError.bad("INVALID_CONTRACT_DATE", "终止日期须在合同期内且不晚于今天");

        String id = Db.str(current, "id");
        String employee = Db.str(current, "employee_id");
        var account = repo.employeeAccount(actor.company(), employee);
        if ("PENDING".equals(account.get("status")))
            throw new ApiError(409, "EMPLOYEE_INACTIVE", "待确认员工须先完成入职");
        boolean disable = "ACTIVE".equals(account.get("status"));
        if (disable && "ADMIN".equals(account.get("role")))
            OrganizationPolicy.lastAdministrator(Map.of("role", account.get("role"), "status", "DISABLED"),
                organization.otherAdministrators(actor.company(), employee));

        Db.conflict(repo.terminateContract(actor, id, reason, day));
        repo.endRelatedDraft(actor, id, day, reason);
        if (disable) {
            repo.disableEmployee(actor.company(), employee);
            routing.organizationChanged(actor, null);
            repo.audit(actor, "CONTRACT_EMPLOYEE_DISABLED", employee, Map.of("contractId", id, "status", "DISABLED"), reason);
        }
        var saved = detail(actor, id);
        int version = ((Number) saved.get("version")).intValue();
        repo.saveVersion(actor, id, version, saved);
        repo.audit(actor, "CONTRACT_TERMINATED", id,
            Map.of("employeeId", employee, "version", version, "effectiveOn", day.toString()), reason);
        return saved;
    }

    @Transactional
    public Map<String, Object> save(Actor request, String id, Map<String, Object> body) {
        return save(request, id, body, null, false);
    }

    @Transactional
    public Map<String, Object> renew(Actor request, String id, Map<String, Object> body) {
        return save(request, id, body, null, true);
    }

    Map<String,Object> archiveIntake(Actor actor,String item,Map<String,Object> body) {
        return save(actor, null, body, Objects.requireNonNull(item), false);
    }

    String verifySignedFiles(Actor actor,String employee,String attachment,String item){
        var original=repo.requireOriginal(actor,employee,attachment,item!=null);
        files.bytes(original);
        if("application/pdf".equals(original.get("content_type")))return null;
        var converted=item==null?repo.signedPreview(actor,employee,attachment):repo.intakePdf(actor,item,attachment);
        files.bytes(converted);
        return Db.str(converted,"id");
    }

    void assertAvailableOriginal(Actor actor,String attachment){
        repo.assertAvailableOriginal(actor,attachment);
    }

    private Map<String,Object> save(Actor request, String id, Map<String,Object> body, String item, boolean renewal) {
        Actor actor = access.require(request);
        Db.fields(body, "employeeId", "title", "startsOn", "endsOn", "attachmentId", "recipients", "version", "signedOn", "signedConfirmed", "monthlySalary");
        int version = Db.version(body);
        String employee = Db.required(body, "employeeId");
        String title = Db.required(body, "title");
        String attachment = Db.required(body, "attachmentId");
        if (title.isBlank()||title.indexOf(0)>=0||title.length() > 200) throw ApiError.bad("INVALID_TITLE", "标题最多200字");
        var start = ContractDates.date(body, "startsOn");
        var end = ContractDates.date(body, "endsOn");
        if (end.isBefore(start)) throw ApiError.bad("INVALID_CONTRACT_DATE", "到期日不能早于开始日");

        var signedOn = ContractDates.signed(body,end);
        String monthlySalary = null;
        if (body.get("monthlySalary") != null && !body.get("monthlySalary").toString().isBlank())
            monthlySalary = EmployeeInput.salary(body.get("monthlySalary"));
        var recipients = Set.of(actor.id());
        if (body.containsKey("recipients") && !List.of(actor.id()).equals(body.get("recipients")))
            throw ApiError.bad("INVALID_RECIPIENTS", "合同提醒仅发送至本公司管理账号");

        // Serialize with account disablement and then recheck before archiving.
        var people = new TreeSet<>(List.of(actor.id(), employee));
        for (String person : people) repo.lockEmployee(actor.company(), person, false);
        access.require(actor);

        String pdfId=null;
        if (id == null) {
            if (version != 0) throw ApiError.conflict();
            id = Db.id();
            if(item!=null) repo.requireIntake(actor,item,attachment);
            pdfId=verifySignedFiles(actor,employee,attachment,item);
            repo.createSignedContract(actor,id,employee,title,start,end,attachment,signedOn,monthlySalary);
        } else {
            var old = repo.contract(actor, id, true);
            if ("TERMINATED".equals(old.get("status")))
                throw new ApiError(409, "CONTRACT_TERMINATED", "已终止合同不能修订，请归档新合同");
            if (((Number) old.get("version")).intValue() != version) throw ApiError.conflict();
            if (!employee.equals(old.get("employee_id")))
                throw ApiError.bad("INVALID_EMPLOYEE","合同不能改归其他员工");
            if(old.get("signed_on")!=null && signedOn.isBefore(java.time.LocalDate.parse(old.get("signed_on").toString())))
                throw ApiError.bad("INVALID_CONTRACT_DATE","新签署日不能早于上一版");
            if (renewal && !end.isAfter(LocalDate.parse(Db.str(old, "ends_on"))))
                throw ApiError.bad("INVALID_CONTRACT_DATE", "续签截止日须晚于原合同截止日");
            String contractSalary = !renewal && monthlySalary == null && old.get("monthly_salary") != null
                ? old.get("monthly_salary").toString() : monthlySalary;
            pdfId=verifySignedFiles(actor,employee,attachment,null);
            Db.conflict(repo.updateContract(actor,id,employee,title,start,end,version,attachment,signedOn,contractSalary));
        }
        String reason = renewal ? "合同续签" : item != null ? "合同入职归档" : "合同归档/修订";
        if (monthlySalary != null) repo.syncSalary(actor, employee, monthlySalary, reason);
        repo.replaceRecipients(id, recipients);
        var saved = detail(actor, id);
        if(pdfId!=null)saved.put("pdfId",pdfId);
        repo.saveVersion(actor, id, version + 1, saved);
        repo.audit(actor, renewal ? "CONTRACT_RENEWED" : "CONTRACT_ARCHIVED", id,
            Map.of("employeeId", employee, "version", version + 1, "endsOn", end.toString()), reason);
        return saved;
    }

}
