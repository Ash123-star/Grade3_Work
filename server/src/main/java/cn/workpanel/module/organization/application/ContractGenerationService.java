package cn.workpanel.module.organization.application;

import cn.workpanel.core.*;
import cn.workpanel.module.organization.infrastructure.*;
import cn.workpanel.module.attachment.application.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;

@Service
public class ContractGenerationService {
    private final HrAccess access;private final HrRepository hr;private final ContractDraftRepository drafts;
    private final ContractGenerationRepository jobs;private final ContractRenderer renderer;private final BinaryFiles files;
    private final AttachmentApplicationService attachments;private final TransactionTemplate tx;private final boolean enabled;
    public ContractGenerationService(HrAccess access,HrRepository hr,ContractDraftRepository drafts,ContractGenerationRepository jobs,
        ContractRenderer renderer,BinaryFiles files,AttachmentApplicationService attachments,PlatformTransactionManager manager,@Value("${app.jobs-enabled:true}")boolean enabled){
        this.access=access;this.hr=hr;this.drafts=drafts;this.jobs=jobs;this.renderer=renderer;this.files=files;this.attachments=attachments;this.enabled=enabled;
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public Map<String,Object> get(Actor request,String employee,int version){
        Actor actor=access.require(request);drafts.snapshot(actor.company(),employee,version);return jobs.get(actor.company(),employee,version);
    }
    public Map<String,Object> enqueue(Actor request,String employee,Map<String,Object> body){
        Db.fields(body,"version");int version=Db.version(body);
        return tx.execute(s->{Actor actor=access.require(request);hr.lockEmployee(actor.company(),actor.id(),false);access.require(actor);
            drafts.snapshot(actor.company(),employee,version);jobs.enqueue(actor,employee,version);return jobs.get(actor.company(),employee,version);});
    }
    public record Download(String filename,byte[] data){}
    public Download download(Actor request,String employee,int version,String format){
        Actor actor=access.require(request);if(!Set.of("docx","pdf").contains(format))throw ApiError.bad("INVALID_FORMAT","请选择DOCX或PDF");
        var job=get(actor,employee,version);if(!"READY".equals(job.get("state")))throw new ApiError(409,"CONTRACT_FILE_NOT_READY","文件尚未生成，可重试生成");
        String attachment=Db.str(job,format.equals("docx")?"docxId":"pdfId");
        var file=attachments.read(actor,attachment);return new Download("contract-v"+version+"."+format,(byte[])file.get("data"));
    }
    @Scheduled(fixedDelay=10000,initialDelay=10000) public void tick(){if(enabled)runPending();}
    public void runPending(){
        for(int i=0;i<4;i++){
            var job=tx.execute(s->jobs.claim(Db.id()));if(job==null||job.isEmpty())return;
            try{
                Actor actor=access.require(jobs.requester(job));String employee=Db.str(job,"employee_id");int version=((Number)job.get("version")).intValue();
                var result=renderer.render(drafts.snapshot(actor.company(),employee,version));
                var docx=files.save(actor,"contract-v"+version+".docx",result.docx());
                var pdf=files.save(actor,"contract-v"+version+".pdf",result.pdf());
                tx.executeWithoutResult(s->{hr.lockEmployee(actor.company(),actor.id(),false);access.require(actor);
                    jobs.finish(job,Db.str(docx,"id"),Db.str(pdf,"id"));});
            }catch(Exception failure){tx.executeWithoutResult(s->jobs.fail(job));}
        }
    }
}
