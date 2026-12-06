-- Complete the explicitly seeded local records; never rewrite append-only audit/review history.
-- Keep provenance in audit_records while presenting natural business names in current records.
UPDATE customer_progress SET note=replace(replace(note,'；本条为本地演示记录。','。'),'；本地演示记录','，已约定下一次方案确认时间')
WHERE company_id='annual-cm' AND id IN (
 'prg_366ecd60-feb4-47ab-9a2d-9ea6ce2d8dab','prg_63a6abd1-cb33-4ccb-be7d-50c6cc5c4c07',
 'prg_74463258-7d8b-4b84-8999-b957be9b09fe','prg_4f30dc74-e530-4a6a-941e-1116b1d72cbc',
 'prg_47610b92-1e26-4465-bbbb-3e4ddee15173','prg_3f72ce1e-3b2c-444d-a7dd-72a6de1d4f9c',
 'prg_aed161f9-b9ff-41e2-9919-0f6e2e3a0517') AND note LIKE '%本地演示记录%';
UPDATE customer_entries SET content=replace(content,'虚构验收资料：',''),version=version+1
WHERE company_id='annual-cm' AND id IN (
 'ent_9dc3825e-aba6-4086-92df-994fdbcabaac','ent_afd313a5-f933-4631-b5a0-7bf225487a79',
 'ent_33b32616-203b-4b8b-b68f-68f2215288d8','ent_af295c75-94f1-45fb-b8c9-1596ed4c8c2d',
 'ent_50c28443-9f22-4cb7-96d1-eadb22cfd68f','ent_3153bb5e-5305-4922-b91e-66ac19f19866') AND content LIKE '虚构验收资料：%';
UPDATE customer_benefits SET name=replace(replace(name,'（演示）',''),'（验收）',''),version=version+1
WHERE company_id='annual-cm' AND id IN (
 'ben_55f7aebc-7701-4373-a49f-8381092be7cf','ben_b59f863f-c606-40a4-a3f8-918cf604bda8',
 'ben_aac8ade5-d49c-46e3-b5e3-58a9dc36fcad','ben_434e624c-c5f5-4fca-8ce7-b8d693f67438')
AND (name LIKE '%（演示）' OR name LIKE '%（验收）');
UPDATE offline_deliveries SET title=replace(title,'（演示）',''),version=version+1
WHERE company_id='annual-cm' AND id IN (
 '33bb35ed-7856-4d95-bb82-472b5651c22b','fa34d56d-aeba-42a9-99d9-b76f7fda13ee','39e35dc6-9fe8-4c02-a15f-1b4ba417e0ba',
 '5716108d-d8c8-43a9-9ac2-deb32f348c20','c07a3f32-3ea5-42f3-bb2f-f8c408be6c49','87897dea-ff4e-479c-ab01-a9b806844d46',
 '5a453297-6164-417c-b581-338863972f13','fdccf500-e750-44d2-866e-60fef98168b8','27f5bc62-8f5a-45eb-854b-c854ccf3c83f',
 'bb4ce857-9283-4215-aa57-9489b6683768','4f91ee27-5bcd-482f-ab2b-a8a3e80ce6f8') AND title LIKE '%（演示）';
UPDATE offline_activities SET title=replace(title,'（演示）',''),
 activity_code=replace(activity_code,'CLOSURE-DEMO-20261204-','ACT-20261204-'),
 description='预约制客户活动，提前核对参加名单、接待安排和会后资料，按服务清单完成交付。',version=version+1
WHERE company_id='annual-cm' AND activity_code LIKE 'CLOSURE-DEMO-20261204-%' AND description='本地验收合成活动';
-- This old acceptance fixture was intentionally fast-forwarded through approvals before its scheduled day.
-- Move only that identified fixture to its actual review day; preserve original approval history.
UPDATE offline_deliveries SET business_date=(ended_at AT TIME ZONE 'Asia/Shanghai')::date,
 activity_id=NULL,title='冬日艺术交流沙龙',version=version+1
WHERE company_id='annual-cm' AND id='4f91ee27-5bcd-482f-ab2b-a8a3e80ce6f8'
 AND business_date>(ended_at AT TIME ZONE 'Asia/Shanghai')::date AND activity_status='ENDED';

DO $$
DECLARE p record; n integer; j integer; benefit text; did text; rid text;
BEGIN
 INSERT INTO offline_activities(id,company_id,activity_code,kind,title,business_date,location,description,created_by,created_at,updated_at)
 VALUES('annual-ops-activity-5','annual-cm','ACT-2026-005','COMPANY_VISIT','创新企业参访与管理交流',
   '2026-11-27','浦东创新交流中心','参访已完成，会后资料分批整理，待客户确认最终交付清单。',
   'annual-admin','2026-11-10 10:00+08','2026-11-27 18:00+08');
 FOR p IN SELECT * FROM customers WHERE company_id='annual-cm' AND id ~ '^annual-ops-c[0-9]+$' ORDER BY id LOOP
  n:=substring(p.id from '[0-9]+$')::int;
  benefit:=p.id||'-ops-benefit-history';
  INSERT INTO customer_benefits(id,company_id,customer_id,kind,name,valid_from,valid_to,max_uses,created_at,updated_at)
  VALUES(benefit,'annual-cm',p.id,'ANNUAL_CARD','夏季音乐与艺术体验卡','2026-06-01','2026-07-31',2,
    '2026-06-01 10:00+08','2026-07-22 19:00+08');
  FOR j IN 1..2 LOOP
   INSERT INTO customer_benefit_redemptions(id,company_id,benefit_id,customer_id,event_key,redeemed_at,note,used_at_redemption,remaining_at_redemption)
   VALUES(benefit||'-'||j,'annual-cm',benefit,p.id,benefit||'-'||j,
    (date '2026-07-08'+(j-1)*14+time '19:00') AT TIME ZONE 'Asia/Shanghai','夏季场次签到，原体验卡已按约定使用',j,2-j);
  END LOOP;
  IF n%6=0 THEN
   INSERT INTO customer_benefits(id,company_id,customer_id,kind,name,valid_from,valid_to,max_uses,status,created_at,updated_at)
   VALUES(p.id||'-ops-benefit-cancelled','annual-cm',p.id,'OTHER','原定秋季加场席位','2026-09-01','2026-11-30',1,'DISABLED',
    '2026-08-25 10:00+08','2026-09-05 14:00+08');
  END IF;
  IF n%4=0 THEN
   did:=p.id||'-ops-delivery-review';rid:=did||'-ended';
   INSERT INTO offline_deliveries(id,company_id,customer_id,owner_id,kind,title,business_date,activity_id,activity_status,delivery_status,ended_at,version)
   VALUES(did,'annual-cm',p.id,p.owner_id,'COMPANY_VISIT','创新企业参访与管理交流','2026-11-27','annual-ops-activity-5',
    'ENDED','PENDING','2026-11-27 18:00+08',2);
   INSERT INTO offline_delivery_participants(company_id,delivery_id,employee_id) VALUES('annual-cm',did,p.owner_id);
   INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,reason,status,approval_mode,decision_source,created_at)
   VALUES(rid,'annual-cm','annual-admin','OFFLINE_DELIVERY',did,1,
    '{"activityStatus":"SCHEDULED","deliveryStatus":"PENDING"}','{"action":"END_ACTIVITY"}',
    '现场参访已结束，客户反馈表与会后资料待集中确认','APPROVED','DIRECT_MANAGER','DIRECT_MANAGER','2026-11-27 17:30+08');
   INSERT INTO review_steps(request_id,reviewer_id,position,state,reason,decided_at,company_id,applicant_id)
   VALUES(rid,'annual-founder',1,'APPROVED','现场记录已核对，后续资料交付另行跟进','2026-11-27 18:00+08','annual-cm','annual-admin');
  END IF;
 END LOOP;
 INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason)
 VALUES('annual-cm','annual-admin','ANNUAL_OPERATING_EDGE_CASES','annual-cm','{}',
   '{"source":"annual-2026-v9","synthetic":true}',
   '补充已过期/次数用尽/停用权益及活动结束待交付场景；修正明确标识的本地历史夹具名称与日期，原审核历史不改写');
END $$;
