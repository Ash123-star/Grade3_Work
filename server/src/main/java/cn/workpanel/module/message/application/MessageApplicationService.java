package cn.workpanel.module.message.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;

import org.springframework.beans.factory.annotation.Value;
import cn.workpanel.module.organization.infrastructure.HrAdministrator;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.*;
import java.util.concurrent.*;

@Service
public class MessageApplicationService {
    final cn.workpanel.module.push.application.PushService pushes; final Db db; final boolean enabled; final ScheduledExecutorService streams=Executors.newScheduledThreadPool(2);
    private final HrAdministrator hr;
    public MessageApplicationService(Db db,@Value("${app.jobs-enabled}") boolean enabled,cn.workpanel.module.push.application.PushService pushes,HrAdministrator hr) { this.db=db; this.enabled=enabled; this.pushes=pushes; this.hr=hr; }
    @Scheduled(fixedDelay=2000) @Transactional
    public void deliver() {
        if(enabled) deliverNow();
    }
    /** Explicit transactional delivery entry for operations and integration verification; no HTTP endpoint. */
    @Transactional public void deliverNow() {
        for(var e:db.rows("SELECT * FROM outbox_events WHERE delivered_at IS NULL AND type<>'MEMORY_SOURCE' ORDER BY created_at LIMIT 100 FOR UPDATE SKIP LOCKED")) {
            if("FOLLOWUP_DUE".equals(e.get("type")) && db.count("SELECT count(*) FROM customer_personal_plans WHERE company_id=? AND actor_id=? AND id=? AND next_follow_up_at<=now()",e.get("company_id"),e.get("recipient_id"),e.get("object_id"))==0){
                db.update("UPDATE outbox_events SET delivered_at=now() WHERE id=?",e.get("id"));
                continue;
            }
            if(Set.of("CONTRACT_EXPIRY","BANQUET_USED").contains(e.get("type"))) {
                String company=Db.str(e,"company_id"), recipient=Db.str(e,"recipient_id");
                db.rows("SELECT id FROM users WHERE company_id=? AND id=? FOR SHARE",company,recipient);
                if(!hr.allows(company,recipient) || ("CONTRACT_EXPIRY".equals(e.get("type")) && db.count(
                        "SELECT count(*) FROM employee_contracts WHERE company_id=? AND id=? AND status='SIGNED' AND version::text=?",
                        company,e.get("object_id"),Db.str(db.read(e.get("body")),"version"))==0)) {
                    db.update("UPDATE outbox_events SET delivered_at=now() WHERE id=?",e.get("id"));
                    continue;
                }
            }
            db.update("INSERT INTO notifications(id,company_id,recipient_id,type,object_id,body) VALUES (?,?,?,?,?,?::jsonb) ON CONFLICT(id) DO NOTHING",e.get("id"),e.get("company_id"),e.get("recipient_id"),e.get("type"),e.get("object_id"),db.write(e.get("body")));
            if(!Set.of("CONTRACT_EXPIRY","BANQUET_USED").contains(e.get("type")))pushes.enqueue(e);
            db.update("UPDATE outbox_events SET delivered_at=now() WHERE id=?",e.get("id"));
        }
    }
    @Scheduled(fixedDelay=60000) @Transactional
    public void reminders() {
        if(!enabled) return;
        // Deadline stages are handled by DeadlinePushReminders for all real participants.
        enqueueFollowups();
        db.update("DELETE FROM sessions WHERE expires_at<now()");
    }
    @Transactional public int enqueueFollowups(){
        return db.update("""
            INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
            SELECT gen_random_uuid()::text,company_id,actor_id,'FOLLOWUP_DUE',id,'{}','followup:'||id
            FROM customer_personal_plans p WHERE next_follow_up_at<=now()
              AND NOT EXISTS(SELECT 1 FROM outbox_events WHERE dedup_key='followup:'||p.id)
            ON CONFLICT(dedup_key) DO NOTHING
            """);
    }
    public SseEmitter stream(String token,long after,boolean web) {
        SseEmitter emitter=new SseEmitter(55000L); long[] sequence={after}; ScheduledFuture<?>[] future=new ScheduledFuture<?>[1];
        future[0]=streams.scheduleAtFixedRate(()->{
            try {
                Actor a=Security.authenticate(db,token); if(!a.status().equals("ACTIVE")||a.mustChange()) throw ApiError.forbidden();
                var rows=db.rows("SELECT sequence,id,type,object_id,created_at FROM notifications n WHERE company_id=? AND recipient_id=? AND sequence>? AND "+hr.notificationPredicate(web)+" ORDER BY sequence LIMIT 100",a.company(),a.id(),sequence[0]);
                for(var row:rows) { emitter.send(SseEmitter.event().id(row.get("sequence").toString()).name("notification").data(row)); sequence[0]=((Number)row.get("sequence")).longValue(); }
                if(rows.isEmpty()) emitter.send(SseEmitter.event().comment("keepalive"));
            } catch(Exception e) { emitter.complete(); }
        },0,2,TimeUnit.SECONDS);
        Runnable stop=()->future[0].cancel(false); emitter.onCompletion(stop);
        emitter.onTimeout(()->{ stop.run(); emitter.complete(); });
        emitter.onError(e->stop.run()); return emitter;
    }
    @jakarta.annotation.PreDestroy void stop() { streams.shutdownNow(); }
}
