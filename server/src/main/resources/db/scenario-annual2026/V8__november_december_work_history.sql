-- Incremental, fixed 2026 operating calendar. Preserve all existing tasks and logs.
-- December future dates contain plans only; current-day logs remain drafts.
DO $$
DECLARE
 c constant text:='annual-cm'; person record; customer record; t record; day date;
 slot integer; idx integer; salt integer; month_no integer; duration integer;
 tid text; lid text; issuer text; label text; title text; focus text; detail text; result_note text;
 actions text[]; action text; previous_phase text; phase text; participants jsonb; payload jsonb; linked jsonb;
 starts timestamptz; ends timestamptz; dispatched timestamptz; event_at timestamptz; logged_at timestamptz;
 cutoff timestamptz:=least(now(),timestamptz '2026-12-04 23:59:59+08');
 final_day date:=least((now() AT TIME ZONE 'Asia/Shanghai')::date,date '2026-12-04');
 v integer; next_phase text; comment_text text;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM customers WHERE id='annual-ops-c01' AND company_id=c) THEN
  RAISE EXCEPTION 'V7 customer history must be applied before V8';
 END IF;
 FOR person IN SELECT * FROM users WHERE company_id=c AND id LIKE 'annual-%' AND status='ACTIVE' ORDER BY account LOOP
  SELECT coalesce((SELECT manager_id FROM reporting_relations WHERE employee_id=person.id AND company_id=c),
     CASE WHEN person.id='annual-founder' THEN 'annual-cofounder' ELSE 'annual-founder' END) INTO issuer;
  salt:=get_byte(decode(md5(person.id),'hex'),0);
  SELECT * INTO customer FROM customers WHERE company_id=c AND owner_id=person.id AND id LIKE 'annual-ops-c%' ORDER BY id LIMIT 1;
  focus:=coalesce(customer.name,'年度重点客户')||' · '||CASE person.role
    WHEN 'FOUNDER' THEN '年度经营与客户维护' WHEN 'DIRECTOR' THEN '部门交付与续期统筹'
    WHEN 'LEADER' THEN '团队服务质量改进' ELSE '客户服务与交付跟进' END;
  label:=c||'-label-'||CASE WHEN person.role='FOUNDER' THEN 'important' WHEN person.account IN('zhou','zhao','rlead','rdir') THEN 'quality' ELSE 'delivery' END;
  FOR month_no IN 11..12 LOOP
   FOR slot IN 1..CASE WHEN month_no=11 THEN 8 ELSE 6 END LOOP
    day:=make_date(2026,month_no,1)+CASE WHEN month_no=11 THEN (slot-1)*3+salt%2 ELSE slot-1 END;
    IF extract(isodow FROM day)=6 THEN day:=day+2;
    ELSIF extract(isodow FROM day)=7 THEN day:=day+1; END IF;
    duration:=CASE WHEN month_no=12 AND slot<=3 THEN 1 ELSE 1+(slot+salt)%3 END;
    starts:=(day+time '09:00') AT TIME ZONE 'Asia/Shanghai';
    ends:=(day+duration+time '17:00') AT TIME ZONE 'Asia/Shanghai';
    dispatched:=least(starts-interval '1 day',cutoff-interval '2 hours');
    tid:=person.id||'-ops-'||month_no||'-'||slot;
    title:=focus||'：'||(ARRAY['梳理需求与联系人','核对会员权益与订单','确认活动名单和资源','跟进交付差异','汇总客户回访意见','推进续期与下月排期','整理服务资料归档','复盘风险与改进措施'])[slot];
    detail:=CASE person.account
      WHEN 'zhou' THEN '核对客户档案、会员与订单关联；对异常记录定位原因并给出处理依据。'
      WHEN 'zhao' THEN '核验移动端客户字段、活动状态与提醒展示，记录现场反馈并完成复核。'
      WHEN 'he01' THEN '检查邀请函、导览与签到页面内容，按客户反馈调整阅读层级及信息顺序。'
      WHEN 'xu01' THEN '核对场地导视与电子物料版本，复查成员信息可读性和活动照片授权范围。'
      WHEN 'lin' THEN '逐项核对客户报名名单、联系信息和服务偏好，异常项先联系负责人确认。'
      WHEN 'luo' THEN '逐条核对订单金额、会员权益与活动签到，保留差异说明及原始凭证。'
      WHEN 'tang' THEN '落实场地、交通、接待与餐饮安排，向客户确认细节并完成活动后回访。'
      WHEN 'chen' THEN '将客户诉求转为交付清单，明确验收口径、责任人和下一次确认时间。'
      WHEN 'admin' THEN '核对人员职责、合同到期清单与活动结算资料，联系负责人补齐缺失文件。'
      ELSE '组织相关成员复核范围与服务质量，确认费用、排期与风险处理责任人。' END;
    participants:=jsonb_build_array(person.id);
    payload:=jsonb_build_object('title',title,'participants',participants,'startAt',starts,'deadline',ends,
      'urgency',CASE WHEN month_no=12 AND slot=2 THEN 'URGENT' ELSE 'NORMAL' END,'group',focus,
      'content',detail||' 本阶段事项：'||split_part(title,'：',2)||'。完成后提交核对清单，并在评论记录未关闭项。',
      'labelId',label,'attachments','[]'::jsonb);
    actions:=ARRAY['DISPATCHED'];
    IF starts+interval '30 minutes'<=cutoff THEN actions:=actions||ARRAY['RECEIVED']; END IF;
    IF ends-interval '2 hours'<=cutoff THEN
     actions:=actions||ARRAY['FEEDBACK'];
     IF slot=4 THEN actions:=actions||ARRAY['RETURNED'];
     ELSIF ends+interval '1 hour'<=cutoff THEN
      actions:=actions||ARRAY['ACCEPTED'];
      IF ends+interval '1 day'<=cutoff AND slot%3<>0 THEN actions:=actions||ARRAY['ARCHIVED']; END IF;
     END IF;
    END IF;
    phase:=CASE WHEN actions[array_length(actions,1)]='RETURNED' THEN 'RECEIVED' ELSE actions[array_length(actions,1)] END;
    INSERT INTO tasks(id,company_id,owner_id,issuer_id,title,start_at,deadline,body,phase,version,created_at)
    VALUES(tid,c,person.id,issuer,title,starts,ends,payload,phase,array_length(actions,1),dispatched);
    INSERT INTO task_participants(task_id,user_id,company_id,created_at) VALUES(tid,person.id,c,dispatched);
    INSERT INTO task_assignees(task_id,user_id,kind,company_id) VALUES(tid,person.id,'PRIMARY',c);
    INSERT INTO task_label_links(task_id,label_id,company_id,created_at) VALUES(tid,label,c,dispatched);
    v:=0;previous_phase:=NULL;
    FOREACH action IN ARRAY actions LOOP
     v:=v+1;next_phase:=CASE WHEN action='RETURNED' THEN 'RECEIVED' ELSE action END;
     event_at:=CASE action WHEN 'DISPATCHED' THEN dispatched WHEN 'RECEIVED' THEN starts+interval '30 minutes'
       WHEN 'FEEDBACK' THEN ends-interval '2 hours' WHEN 'RETURNED' THEN ends-interval '1 hour'
       WHEN 'ACCEPTED' THEN ends+interval '1 hour' ELSE ends+interval '1 day' END;
     result_note:=CASE action WHEN 'DISPATCHED' THEN '按本月服务排期推进，关键变化及时同步负责人。'
       WHEN 'RECEIVED' THEN '已收到任务，先核对现有资料和客户确认记录。'
       WHEN 'FEEDBACK' THEN '已完成清单核对；客户确认事项及差异处理结果已整理，待复核。'
       WHEN 'RETURNED' THEN '请补充两处差异的原始凭证并注明处理责任人，暂保留任务继续跟进。'
       WHEN 'ACCEPTED' THEN '交付清单与客户确认记录一致，复核通过。'
       ELSE '本阶段记录已归档，后续事项转入下月跟进。' END;
     INSERT INTO task_events(company_id,task_id,actor_id,type,body,from_phase,to_phase,task_version,created_at)
     VALUES(c,tid,CASE WHEN action IN('RECEIVED','FEEDBACK') THEN person.id ELSE issuer END,action,
       CASE WHEN action='DISPATCHED' THEN payload ELSE jsonb_build_object('text',result_note) END,
       previous_phase,next_phase,v,event_at);
     previous_phase:=next_phase;
    END LOOP;
    INSERT INTO task_comments(id,company_id,task_id,author_id,body,client_key,created_at)
    VALUES(tid||'-handoff',c,tid,issuer,'已同步客户联系窗口和上一轮服务记录。请先确认名单、权益和待处理事项。',tid||'-handoff',dispatched+interval '10 minutes');
    IF starts+interval '3 hours'<=cutoff THEN
     INSERT INTO task_comments(id,company_id,task_id,author_id,parent_id,body,client_key,created_at)
     VALUES(tid||'-reply',c,tid,person.id,tid||'-handoff',detail||' 已整理本轮核对清单，变化会及时反馈。',tid||'-reply',starts+interval '3 hours');
    END IF;
   END LOOP;
  END LOOP;

  FOR day IN SELECT generate_series(date '2026-11-01',final_day,interval '1 day')::date LOOP
   IF extract(isodow FROM day)>5 OR day<coalesce(person.employment_start_date,day) THEN CONTINUE; END IF;
   IF EXISTS(SELECT 1 FROM daily_logs WHERE company_id=c AND owner_id=person.id AND business_date=day) THEN CONTINUE; END IF;
   linked:='[]';detail:='';idx:=0;
   FOR t IN SELECT task.* FROM tasks task JOIN task_participants tp ON tp.task_id=task.id AND tp.company_id=task.company_id
      WHERE task.company_id=c AND tp.user_id=person.id AND task.id LIKE person.id||'-ops-%'
        AND (task.start_at AT TIME ZONE 'Asia/Shanghai')::date<=day
      ORDER BY CASE WHEN (task.deadline AT TIME ZONE 'Asia/Shanghai')::date>=day THEN 0 ELSE 1 END,task.start_at DESC,task.id LIMIT 2 LOOP
    idx:=idx+1;linked:=linked||jsonb_build_array(t.id);
    detail:=detail||idx||'. '||split_part(t.title,'：',2)||'：'||
      CASE WHEN idx=1 THEN '已核对客户确认信息和本轮清单，发现的差异已与负责人逐项确认。'
      ELSE '整理上次服务反馈，更新待办事项及资料归档位置，保持交接信息一致。' END||E'\n';
   END LOOP;
   IF idx=0 THEN CONTINUE; END IF;
   logged_at:=least((day+time '18:10') AT TIME ZONE 'Asia/Shanghai',cutoff-interval '1 minute');
   lid:=person.id||'-ops-log-'||to_char(day,'YYYYMMDD');
   payload:=jsonb_build_object('work',detail,'blockers',CASE WHEN (extract(day FROM day)::int+salt)%5=0
      THEN '一项客户名单变更等待联系人书面确认，已登记负责人和跟进时间，其余工作按计划推进。'
      ELSE '当前无影响交付的阻碍，继续留意客户排期变化。' END,
     'tomorrow','继续核对未关闭差异，确认下一场活动名单和服务资源，及时更新客户跟进记录。',
     'hours',6+(salt+extract(day FROM day)::int)%4*0.5,'taskIds',linked);
   INSERT INTO daily_logs(id,company_id,owner_id,business_date,body,submitted,version,created_at,submitted_at)
   VALUES(lid,c,person.id,day,payload,day<final_day,CASE WHEN day<final_day THEN 2 ELSE 1 END,
      logged_at-interval '2 hours',CASE WHEN day<final_day THEN logged_at END);
   INSERT INTO log_tasks(company_id,log_id,task_id) SELECT c,lid,value FROM jsonb_array_elements_text(linked);
   IF day<final_day THEN
    INSERT INTO log_versions(company_id,log_id,version,body,created_at) VALUES(c,lid,2,payload,logged_at);
    IF extract(day FROM day)::int%7=0 THEN
     INSERT INTO log_comments(id,company_id,log_id,actor_id,text,created_at)
     VALUES(lid||'-review',c,lid,issuer,'收到。请将客户确认结果同步至跟进记录，未关闭项继续保留责任人和期限。',least(logged_at+interval '20 minutes',cutoff));
    END IF;
   END IF;
  END LOOP;
 END LOOP;
 INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason)
 VALUES(c,'annual-admin','ANNUAL_OPERATING_WORK_HISTORY',c,'{}',jsonb_build_object('source','annual-2026-v8','synthetic',true,'through',final_day),
   '补齐11月至12月工作排期及缺失日志，保留原日志、账号状态和只追加事件');
END $$;
