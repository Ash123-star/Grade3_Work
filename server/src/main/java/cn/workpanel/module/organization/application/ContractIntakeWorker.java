package cn.workpanel.module.organization.application;

import cn.workpanel.core.*;
import cn.workpanel.module.aiwork.infrastructure.FileExtractor;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.module.organization.domain.ContractEvidence;
import cn.workpanel.module.organization.infrastructure.*;
import cn.workpanel.module.organization.infrastructure.ContractIntakeRepository.Job;
import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class ContractIntakeWorker {
    private final ContractIntakeRepository repo;
    private final BinaryFiles files;
    private final FileExtractor extractor;
    private final ContractModel model;
    private final HrAccess access;
    private final Semaphore extraction=new Semaphore(1,true);
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(3,3,0L,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(3),Thread.ofPlatform().name("contract-intake-",0).factory(),new ThreadPoolExecutor.DiscardPolicy());
    @Value("${app.jobs-enabled:true}") private boolean jobs;
    public ContractIntakeWorker(ContractIntakeRepository repo,BinaryFiles files,FileExtractor extractor,
        ContractModel model,HrAccess access){
        this.repo=repo;this.files=files;this.extractor=extractor;this.model=model;this.access=access;
    }
    @PreDestroy void stop(){pool.shutdownNow();}
    @Scheduled(fixedDelay=30000,initialDelay=30000) public void recover(){if(jobs)start();}
    public void start(){
        for(int i=0;i<3;i++)pool.execute(()->{
            while(!pool.isShutdown()){
                Job job=null;
                try{
                    // Wait before claiming a lease. Only the CPU-heavy stage is serial.
                    extraction.acquire();
                    Map<String,Object> parsed;
                    try{
                        if(pool.isShutdown())return;
                        job=repo.claim().orElse(null);
                        if(job==null)return;
                        access.require(job.actor());
                        parsed=extractor.contract(files.bytes(job.file()),job.type());
                    }finally{extraction.release();}
                    process(job,parsed);
                }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
                catch(RuntimeException e){
                    if(job==null)throw e;
                    String reason=e instanceof ApiError error&&error.status!=403?error.getMessage():"解析失败，请检查文件或稍后重试";
                    repo.finish(job,"FAILED",reason,null,null,null);
                }
            }
        });
    }
    public Map<String,String> signingFields(Actor actor,byte[] bytes,String type){
        access.require(actor);
        if(!extraction.tryAcquire())throw new ApiError(429,"CONTRACT_PARSER_BUSY","合同正在排队识别，请对照原件填写");
        Map<String,Object> parsed;
        try{parsed=extractor.contract(bytes,type);}
        finally{extraction.release();}
        var text=new StringJoiner("\n");
        for(Object item:(List<?>)parsed.get("parts"))if(item instanceof Map<?,?> part
            &&(!Boolean.TRUE.equals(part.get("unverifiable"))||part.containsKey("confidence")))
            text.add(Objects.toString(part.get("text"),""));
        access.require(actor);
        return ContractEvidence.signingFields(text.toString());
    }
    private void process(Job job,Map<String,Object> parsed){
        var actor=job.actor();
        var locations=new ArrayList<Map<String,String>>();
        var text=new StringJoiner("\n");var stats=new DoubleSummaryStatistics();
        for(Object item:(List<?>)parsed.get("parts"))if(item instanceof Map<?,?> part){
            if(!Boolean.TRUE.equals(part.get("unverifiable"))||part.containsKey("confidence"))
            {
                String fragment=Objects.toString(part.get("text"),"");
                text.add(fragment);
                locations.add(Map.of("text",fragment,"locator",Objects.toString(part.get("locator"),"")));
            }
            if(part.get("confidence") instanceof Number score)stats.accept(score.doubleValue());
        }
        String source=text.toString().replace("\0","").strip();
        if(source.length()>24000)source=source.substring(0,16000)+"\n...\n"+source.substring(source.length()-8000);
        String reason=ContractEvidence.reject(source);
        ContractEvidence verified=null;
        if(reason==null){
            var response=model.classify(access.require(actor),source);
            verified=ContractEvidence.verify(source,response).orElse(null);
            if(verified==null)reason="未找到有原文依据的员工合同信息";
        }
        access.require(actor);
        if(verified!=null){
            var evidenceLocations=new LinkedHashMap<String,List<String>>();
            verified.quotes().forEach((field,quote)->{
                var matches=locations.stream().filter(part->part.get("text").contains(quote))
                    .map(part->part.get("locator")).filter(l->!l.isBlank()).distinct().limit(20).toList();
                if(!matches.isEmpty())evidenceLocations.put(field,matches);
            });
            verified.fields().put("evidenceLocations",evidenceLocations);
        }
        String excerpt=verified==null?null:source.substring(0,Math.min(4000,source.length()));
        repo.finish(job,verified==null?"IGNORED":"VALID",reason,excerpt,stats.getCount()>0?stats.getAverage():null,verified);
    }
}
