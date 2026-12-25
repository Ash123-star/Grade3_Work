package cn.workpanel.module.organization.application;

import cn.workpanel.core.*;
import cn.workpanel.module.aiwork.infrastructure.ParserProcess;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.organization.domain.EmployeeConflict;
import cn.workpanel.module.organization.domain.EmployeeInput;
import cn.workpanel.module.organization.domain.ContractDates;
import cn.workpanel.module.organization.infrastructure.ContractIntakeRepository;
import cn.workpanel.module.organization.infrastructure.ContractIntakeRepository.Original;
import cn.workpanel.shared.application.*;
import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.time.LocalDate;

@Service
public class ContractIntakeService {
    private final HrAccess access;
    private final HrService hr;
    private final AdminConsoleService admin;
    private final ContractIntakeRepository repo;
    private final ContractIntakeWorker worker;
    private final BinaryFiles files;
    private final ParserProcess parser;
    private final CommandKeys commands;
    private final Db db;
    private final org.springframework.transaction.support.TransactionTemplate tx;
    private final cn.workpanel.module.organization.infrastructure.ContractPdfRenderer renderer;
    public ContractIntakeService(HrAccess access,HrService hr,AdminConsoleService admin,ContractIntakeRepository repo,
        ContractIntakeWorker worker,BinaryFiles files,ParserProcess parser,CommandKeys commands,Db db,
        org.springframework.transaction.PlatformTransactionManager manager,
        cn.workpanel.module.organization.infrastructure.ContractPdfRenderer renderer){
        this.tx=new org.springframework.transaction.support.TransactionTemplate(manager);this.renderer=renderer;
        this.access=access;this.hr=hr;this.admin=admin;this.repo=repo;this.worker=worker;
        this.files=files;this.parser=parser;this.commands=commands;this.db=db;
    }
    private record Upload(String name,String type,String mime,MultipartFile file){}
    private Upload check(MultipartFile file)throws IOException{
        String name=Objects.toString(file.getOriginalFilename(),"").replaceAll("[\\\\/\\p{Cntrl}]","_");
        if(name.isBlank()||name.length()>200)throw ApiError.bad("INVALID_FILENAME","文件名无效或过长");
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if(!Set.of("jpg","jpeg","png","webp","docx","pdf").contains(ext)||!name.contains("."))
            throw new ApiError(415,"UNSUPPORTED_FILE","仅支持 PNG、JPEG、WebP、PDF、DOCX 文件");
        byte[] bytes=file.getBytes();
        if(ext.equals("webp"))AiFilePolicy.webp(bytes);
        else AiFilePolicy.validate(name,bytes);
        if(ext.equals("pdf")||ext.equals("docx")){
            parser.checkContract(bytes);
            return new Upload(name,ext.toUpperCase(Locale.ROOT),ext.equals("pdf")?"application/pdf":
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",file);
        }
        return new Upload(name,"IMAGE","image/"+(ext.equals("jpg")?"jpeg":ext),file);
    }
    public Map<String,Object> signedOriginal(Actor request,String employee,MultipartFile file,boolean prefill)throws IOException{
        var actor=access.require(request);
        repo.requireEmployee(actor,employee);
        if(file.getSize()>BinaryFiles.MAX_BYTES)throw new ApiError(413,"FILE_TOO_LARGE","签署件不能超过 10 MiB");
        var checked=check(file);
        byte[] bytes=file.getBytes();
        Map<String,Object> original;
        if("PDF".equals(checked.type()))original=files.saveSignedPdf(access.require(actor),employee,checked.name(),bytes);
        else{
            byte[] rendered=renderer.render(checked.mime(),bytes);
            original=files.saveContract(access.require(actor),checked.name(),bytes,checked.mime());
            var pdf=files.saveContract(access.require(actor),"签署件.pdf",rendered,"application/pdf");
            repo.bindPreview(access.require(actor),employee,Db.str(original,"id"),Db.str(pdf,"id"));
        }
        if(!prefill)return original;
        var result=new LinkedHashMap<>(original);
        try{result.put("suggestedFields",worker.signingFields(actor,bytes,checked.type()));}
        catch(ApiError e){
            if(e.status==401||e.status==403)throw e;
            result.put("suggestedFields",Map.of());
            result.put("recognitionMessage","未能自动读取签署日期和月薪，请对照原件填写");
        }
        return result;
    }
    public Map<String,Object> upload(Actor request,List<MultipartFile> uploads)throws IOException{
        var a=access.require(request);
        if(uploads.isEmpty()||uploads.size()>20)throw ApiError.bad("INVALID_BATCH","请选择 1 至 20 个文件");
        if(uploads.stream().mapToLong(MultipartFile::getSize).sum()>50L*1024*1024||
           uploads.stream().anyMatch(file->file.getSize()>BinaryFiles.MAX_BYTES))
            throw new ApiError(413,"FILE_TOO_LARGE","单文件限 10 MiB，整批限 50 MiB");
        var checked=new ArrayList<Upload>();
        for(var file:uploads)checked.add(check(file));
        var originals=new ArrayList<Original>();
        for(var f:checked){
            var saved=files.saveContract(access.require(a),f.name(),f.file().getBytes(),f.mime());
            originals.add(new Original(Db.str(saved,"id"),f.name(),f.type(),Db.str(saved,"hash")));
        }
        String batch=repo.create(access.require(a),originals);
        var report=repo.report(a,batch,false);
        worker.start();
        return report;
    }
    public Map<String,Object> original(Actor request,String batch,String item){
        var file=repo.original(access.require(request),batch,item);
        var bytes=files.bytes(file);
        repo.batch(access.require(request),batch,false);
        file.put("data",bytes);
        return file;
    }
    public List<Map<String,Object>> unfinished(Actor a){return repo.unfinished(access.require(a));}
    public Map<String,Object> report(Actor a,String batch,boolean full){return repo.report(access.require(a),batch,full);}
    public Map<String,Object> archive(Actor a,String employee){return repo.archive(access.require(a),employee);}

    public static final class ItemError extends ApiError {
        public final String itemId;
        public final Map<String,String> fieldErrors;
        ItemError(String id,ApiError error){
            super(error.status,error.code,error.getMessage());
            itemId=id;fieldErrors=error instanceof EmployeeConflict conflict?conflict.fieldErrors:Map.of();
        }
    }
    public Map<String,Object> commit(Actor request,String batch,Map<String,Object> body,String key){
        var a=access.require(request);Db.fields(body,"items");
        if(!(body.get("items") instanceof List<?> items)||items.isEmpty()||items.size()>20)
            throw ApiError.bad("INVALID_SELECTION","请勾选要录入的合同");
        if(key==null||key.isBlank()||key.length()>128)throw ApiError.bad("IDEMPOTENCY_REQUIRED","需要有效的请求标识");
        // Render outside the business transaction. An independent OSS intent must not wait on our own user locks.
        for(Object raw:items){
            if(!(raw instanceof Map<?,?>))throw ApiError.bad("INVALID_ITEM","合同格式错误");
            var input=db.read(raw);String id=Db.required(input,"itemId");
            try{
                repo.needsPdf(a,batch,id,Db.version(input)).ifPresent(file->{
                    byte[] rendered=renderer.render(Db.str(file,"content_type"),files.bytes(file));
                    var saved=files.saveContract(access.require(a),"签署件.pdf",rendered,"application/pdf");
                    repo.stagePdf(a,batch,id,Db.str(file,"id"),Db.str(saved,"id"));
                });
            }catch(ApiError e){throw new ItemError(id,e);}
        }
        return tx.execute(status->commands.execute(access.require(a),"CONTRACT_INTAKE_COMMIT",key,Map.of("batch",batch,"items",items),()->{
            if(!Set.of("REVIEW_READY","EMPTY").contains(repo.batch(a,batch,true).get("status")))throw ApiError.conflict();
            var receipts=new ArrayList<Map<String,Object>>();
            for(var raw:items){
                if(!(raw instanceof Map<?,?>))throw ApiError.bad("INVALID_ITEM","合同格式错误");
                var input=db.read(raw);String id=Db.required(input,"itemId");
                try{receipts.add(save(a,batch,id,input));}
                catch(ApiError e){throw new ItemError(id,e);}
            }
            repo.complete(a,batch,items.size());
            return Map.of("batchId",batch,"status","COMMITTED","items",receipts);
        }));
    }
    private Map<String,Object> save(Actor a,String batch,String id,Map<String,Object> input){
        Db.fields(input,"itemId","version","matchAction","employee","employeeId","employeeVersion",
            "duties","dutiesVersion","contractTitle","startsOn","endsOn","signedOn","signedConfirmed","proofType","manualReason","identityConfirmed","monthlySalary");
        String proof=Db.str(input,"proofType");
        boolean founder="FOUNDER_APPOINTMENT".equals(proof);
        if(!founder && input.containsKey("proofType") && !"EMPLOYMENT_CONTRACT".equals(proof))
            throw ApiError.bad("INVALID_PROOF","请选择劳动合同或创始人任职证明");
        boolean manual=input.containsKey("manualReason");
        if(founder&&!Boolean.TRUE.equals(input.get("identityConfirmed")))
            throw ApiError.bad("IDENTITY_REQUIRED","请核实创始人身份及任职证明");
        if(manual){
            String reason=Db.required(input,"manualReason");
            if(reason.isBlank()||reason.length()>300||reason.indexOf(0)>=0)throw ApiError.bad("INVALID_REASON","人工核对原因须为1至300字");
            if(!Boolean.TRUE.equals(input.get("identityConfirmed")))throw ApiError.bad("IDENTITY_REQUIRED","请对照原件核实人员身份");
            repo.reviewManually(a,batch,id,Db.version(input),reason);
        }
        var item=repo.valid(a,batch,id,Db.version(input));
        // 先核验原件未被归档或成为待签稿，避免创建员工后才发现重复再整体回滚。
        hr.assertAvailableOriginal(a,Db.str(item,"attachment_id"));
        Map<String,Object> extracted=item.get("extracted_fields") instanceof Map<?,?> fields?db.read(fields):Map.of();
        LocalDate signedOn=resolveSignedOn(input,extracted);
        String monthlySalary=resolveSalary(input,extracted);
        String action=Db.required(input,"matchAction");
        String employee;
        if("ATTACH_EXISTING".equals(action)){
            employee=Db.required(input,"employeeId");
            if(input.containsKey("employee")||(!manual&&!employee.equals(item.get("matched_employee_id"))))
                throw ApiError.bad("INVALID_EMPLOYEE","仅可关联审核时匹配的员工，不能修改账号资料");
            repo.verifyRole(a,employee,founder);
            repo.attach(a,employee,Db.version(Collections.singletonMap("version",input.get("employeeVersion"))));
        }else if("CREATE_NEW".equals(action)&&input.get("employee") instanceof Map<?,?> user){
            ensureCanCreateNew(a,item,extracted,user,input);
            var fields=db.read(user);
            if(Db.required(fields,"password").length()<12)throw ApiError.bad("INVALID_PASSWORD","初始密码至少 12 位");
            try{employee=Db.str(admin.create(a,fields,founder),"id");}
            catch(EmployeeConflict conflict){throw translateConflict(conflict);}
        }else throw ApiError.bad("INVALID_ACTION","请选择新建或关联已有员工");
        if(input.containsKey("duties")){
            var duties=Db.required(input,"duties");
            int version=Db.version(Collections.singletonMap("version",input.get("dutiesVersion")));
            hr.duties(a,employee,Map.of("duties",duties,"version",version));
        }
        var contract=new LinkedHashMap<String,Object>();
        contract.put("employeeId",employee);contract.put("version",0);contract.put("title",Db.required(input,"contractTitle"));
        contract.put("startsOn",Db.required(input,"startsOn"));contract.put("endsOn",Db.required(input,"endsOn"));
        contract.put("attachmentId",item.get("attachment_id"));contract.put("signedOn",signedOn.toString());
        contract.put("signedConfirmed",true);if(monthlySalary!=null)contract.put("monthlySalary",monthlySalary);
        var archived=hr.archiveIntake(a,id,contract);
        String contractId=Db.str(archived,"id");
        repo.committed(a,id,employee,contractId,contract);
        db.audit(a,"CONTRACT_PROOF_VERIFIED",contractId,null,Map.of("manual",manual,"itemId",id,
            "proofType",founder?"FOUNDER_APPOINTMENT":"EMPLOYMENT_CONTRACT"),"核对签署材料和归属");
        return Map.of("itemId",id,"employeeId",employee,"contractId",contractId);
    }

    private LocalDate resolveSignedOn(Map<String,Object> input,Map<String,Object> extracted){
        Object raw=input.getOrDefault("signedOn",extracted.get("signedOn"));
        if(raw==null||raw.toString().isBlank())
            throw ApiError.bad("SIGNED_DATE_NOT_FOUND","请对照原件填写签署日期");
        String value=raw.toString().strip();
        if(!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            throw ApiError.bad("SIGNED_DATE_INVALID","合同签署日期格式无效，请核对原件");
        try{return LocalDate.parse(value);}
        catch(java.time.DateTimeException e){throw ApiError.bad("SIGNED_DATE_INVALID","合同签署日期无效，请核对原件");}
    }

    private String resolveSalary(Map<String,Object> input,Map<String,Object> extracted){
        Object raw=input.getOrDefault("monthlySalary",extracted.get("monthlySalary"));
        if(raw==null||raw.toString().isBlank())return null;
        return EmployeeInput.salary(raw);
    }

    private void ensureCanCreateNew(Actor a,Map<String,Object> item,Map<String,Object> extracted,
                                    Map<?,?> user,Map<String,Object> input){
        if(item.get("matched_employee_id")!=null){
            String matched=Db.str(item,"matched_employee_id");
            String name=Objects.toString(extracted.get("matchedName"),"该员工");
            if(!"ACTIVE".equals(repo.employeeStatus(a,matched)))
                throw new ApiError(409,"EMPLOYEE_INACTIVE","合同匹配到的员工“"+name+"”已停用，请先核实员工状态，不能新建重复员工");
            if("phone".equals(Db.str(extracted,"matchField")))
                throw new ApiError(409,"PHONE_MATCHED","合同手机号已匹配员工“"+name+"”，请选择关联已有员工，不能重复新建");
            throw new ApiError(409,"ID_CARD_MATCHED","合同身份证号已匹配员工“"+name+"”，请选择关联已有员工，不能重复新建");
        }
        var fields=db.read(user);
        String card=Db.str(fields,"idCardNumber"),phone=Db.str(fields,"phone"),
            account=Db.str(fields,"account"),name=Db.str(fields,"name");
        var matches=repo.userMatches(a,card,phone,account,name);
        String cardId=Db.str(matches,"card_id"),phoneId=Db.str(matches,"phone_id");
        if(!cardId.isBlank()){
            if(!"ACTIVE".equals(repo.employeeStatus(a,cardId)))
                throw new ApiError(409,"EMPLOYEE_INACTIVE","身份证号匹配到的员工已停用，请先核实员工状态，不能新建重复员工");
            throw new ApiError(409,"ID_CARD_MATCHED","身份证号已关联员工“"+Db.str(matches,"card_name")+"”，请选择关联已有员工，不能重复新建");
        }
        if(!phoneId.isBlank()){
            if(!"ACTIVE".equals(repo.employeeStatus(a,phoneId)))
                throw new ApiError(409,"EMPLOYEE_INACTIVE","手机号匹配到的员工已停用，请先核实员工状态，不能新建重复员工");
            throw new ApiError(409,"PHONE_MATCHED","手机号已关联员工“"+Db.str(matches,"phone_name")+"”，请选择关联已有员工，不能重复新建");
        }
        if(!Db.str(matches,"account_id").isBlank())
            throw new ApiError(409,"ACCOUNT_TAKEN","登录账号已被使用，请更换账号");
        if(((Number)matches.get("same_name")).longValue()>0&&!Boolean.TRUE.equals(input.get("identityConfirmed")))
            throw new ApiError(409,"SAME_NAME_ONLY","存在同名员工，请核对身份；确认不是同一人后再新建");
    }

    private static ApiError translateConflict(EmployeeConflict conflict){
        if(conflict.fieldErrors.containsKey("idCardNumber"))
            return new ApiError(409,"ID_CARD_MATCHED","身份证号已关联员工，请选择关联已有员工，不能重复新建");
        if(conflict.fieldErrors.containsKey("phone"))
            return new ApiError(409,"PHONE_MATCHED","手机号已关联员工，请选择关联已有员工，不能重复新建");
        if(conflict.fieldErrors.containsKey("account"))
            return new ApiError(409,"ACCOUNT_TAKEN","登录账号已被使用，请更换账号");
        return conflict;
    }
}
