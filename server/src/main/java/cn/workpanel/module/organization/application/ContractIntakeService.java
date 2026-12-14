package cn.workpanel.module.organization.application;

import cn.workpanel.core.*;
import cn.workpanel.module.aiwork.infrastructure.ParserProcess;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.organization.domain.EmployeeConflict;
import cn.workpanel.module.organization.infrastructure.ContractIntakeRepository;
import cn.workpanel.module.organization.infrastructure.ContractIntakeRepository.Original;
import cn.workpanel.shared.application.*;
import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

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
    public ContractIntakeService(HrAccess access,HrService hr,AdminConsoleService admin,ContractIntakeRepository repo,
        ContractIntakeWorker worker,BinaryFiles files,ParserProcess parser,CommandKeys commands,Db db){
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
    @Transactional public Map<String,Object> commit(Actor request,String batch,Map<String,Object> body,String key){
        var a=access.require(request);Db.fields(body,"items");
        if(!(body.get("items") instanceof List<?> items)||items.isEmpty()||items.size()>20)
            throw ApiError.bad("INVALID_SELECTION","请勾选要录入的合同");
        return commands.execute(a,"CONTRACT_INTAKE_COMMIT",key,Map.of("batch",batch,"items",items),()->{
            if(!"REVIEW_READY".equals(repo.batch(a,batch,true).get("status")))throw ApiError.conflict();
            var receipts=new ArrayList<Map<String,Object>>();
            for(var raw:items){
                if(!(raw instanceof Map<?,?>))throw ApiError.bad("INVALID_ITEM","合同格式错误");
                var input=db.read(raw);String id=Db.required(input,"itemId");
                try{receipts.add(save(a,batch,id,input));}
                catch(ApiError e){throw new ItemError(id,e);}
            }
            repo.complete(a,batch,items.size());
            return Map.of("batchId",batch,"status","COMMITTED","items",receipts);
        });
    }
    private Map<String,Object> save(Actor a,String batch,String id,Map<String,Object> input){
        Db.fields(input,"itemId","version","matchAction","employee","employeeId","employeeVersion",
            "duties","dutiesVersion","contractTitle","startsOn","endsOn");
        var item=repo.valid(a,batch,id,Db.version(input));
        String action=Db.required(input,"matchAction");
        String employee;
        if("ATTACH_EXISTING".equals(action)){
            employee=Db.required(input,"employeeId");
            if(input.containsKey("employee")||!employee.equals(item.get("matched_employee_id")))
                throw ApiError.bad("INVALID_EMPLOYEE","仅可关联审核时匹配的员工，不能修改账号资料");
            repo.attach(a,employee,Db.version(Collections.singletonMap("version",input.get("employeeVersion"))));
        }else if("CREATE_NEW".equals(action)&&input.get("employee") instanceof Map<?,?> user){
            var fields=db.read(user);
            if(Db.required(fields,"password").length()<12)throw ApiError.bad("INVALID_PASSWORD","初始密码至少 12 位");
            employee=Db.str(admin.create(a,fields),"id");
        }else throw ApiError.bad("INVALID_ACTION","请选择新建或关联已有员工");
        if(input.containsKey("duties")){
            var duties=Db.required(input,"duties");
            int version=Db.version(Collections.singletonMap("version",input.get("dutiesVersion")));
            hr.duties(a,employee,Map.of("duties",duties,"version",version));
        }
        var contract=Map.<String,Object>of("employeeId",employee,"version",0,"title",Db.required(input,"contractTitle"),
            "startsOn",Db.required(input,"startsOn"),"endsOn",Db.required(input,"endsOn"),"attachmentId",item.get("attachment_id"));
        var archived=hr.archiveIntake(a,id,contract);
        String contractId=Db.str(archived,"id");
        repo.committed(a,id,employee,contractId,contract);
        return Map.of("itemId",id,"employeeId",employee,"contractId",contractId);
    }
}
