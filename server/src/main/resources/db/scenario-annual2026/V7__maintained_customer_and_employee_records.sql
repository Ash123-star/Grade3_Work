-- Explicit annual-2026 fixtures only. All people, businesses and contact details are synthetic.
-- Fixed operating history through 2026-12-04; never run as a production schema migration.
-- Published migrations and existing user-entered business data remain intact.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM companies WHERE id='annual-cm')
       OR NOT EXISTS (SELECT 1 FROM users WHERE id='annual-admin' AND company_id='annual-cm' AND status='ACTIVE') THEN
        RAISE EXCEPTION 'Annual company and active administrator are required';
    END IF;
    IF (SELECT count(*) FROM users WHERE company_id='annual-cm' AND id LIKE 'annual-%'
        AND status='ACTIVE' AND role<>'FOUNDER' AND NOT must_change_password)<10 THEN
        RAISE EXCEPTION 'Annual operating history requires the original active staff';
    END IF;
END $$;

CREATE TEMP TABLE operating_clients (
    n integer PRIMARY KEY, id text UNIQUE NOT NULL, kind text NOT NULL, name text NOT NULL,
    industry text NOT NULL, contact text NOT NULL, preference text NOT NULL, budget integer NOT NULL,
    existing boolean NOT NULL DEFAULT false
) ON COMMIT DROP;
INSERT INTO operating_clients(n,id,kind,name,industry,contact,preference,budget) VALUES
 (1,'annual-ops-c01','ENTERPRISE','栖岸空间设计有限公司','建筑设计','许清禾','小规模交流，需提前提供空间动线图',18000),
 (2,'annual-ops-c02','ENTERPRISE','沐川智能设备有限公司','智能制造','蒋亦辰','关注生产线与数字化运营案例',32000),
 (3,'annual-ops-c03','ENTERPRISE','知禾品牌咨询有限公司','专业服务','沈念安','偏好品牌主理人与策展人对谈',22000),
 (4,'annual-ops-c04','ENTERPRISE','汀澜酒店管理有限公司','酒店管理','罗清越','需要中英文活动介绍及停车指引',45000),
 (5,'annual-ops-c05','ENTERPRISE','棠序健康管理有限公司','健康服务','苏意宁','餐食少油少糖，需标注过敏原',26000),
 (6,'annual-ops-c06','ENTERPRISE','和屿数字科技有限公司','软件服务','陆景初','希望安排产品负责人参与交流',36000),
 (7,'annual-ops-c07','ENTERPRISE','墨庭文化传播有限公司','文化传媒','何知遥','偏好室内乐与艺术展览联合场次',28000),
 (8,'annual-ops-c08','ENTERPRISE','景栖供应链有限公司','物流服务','周书言','工作日午后方便，需确认大巴停靠',38000),
 (9,'annual-ops-c09','ENTERPRISE','澜杉新材料有限公司','新材料','秦予川','关注材料研发与绿色生产案例',42000),
 (10,'annual-ops-c10','ENTERPRISE','启棠教育科技有限公司','教育服务','叶安澜','亲子友好场次，注意未成年人活动安全',16000),
 (11,'annual-ops-c11','ENTERPRISE','序白服饰设计有限公司','服装设计','夏知微','希望保留设计师交流及材料展示时间',23000),
 (12,'annual-ops-c12','ENTERPRISE','禾映食品有限公司','食品制造','方景宁','需要提供素食选项与溯源介绍',30000),
 (13,'annual-ops-c13','ENTERPRISE','远棠企业管理有限公司','企业服务','陈予舟','重视活动纪要和嘉宾观点整理',25000),
 (14,'annual-ops-c14','ENTERPRISE','泊原环保科技有限公司','环保科技','林时雨','优先考察有节能数据的示范项目',34000),
 (15,'annual-ops-c15','ENTERPRISE','南栖文旅发展有限公司','文化旅游','赵言希','安排项目主理人分享及小组交流',48000),
 (16,'annual-ops-c16','ENTERPRISE','松序医疗器械有限公司','医疗器械','顾清晏','避免产品宣传，聚焦企业经营经验',39000),
 (17,'annual-ops-c17','ENTERPRISE','岸禾创意园运营有限公司','园区运营','唐可宁','关注园区招商与公共空间经营',31000),
 (18,'annual-ops-c18','ENTERPRISE','映川家居有限公司','家居零售','梁星禾','需要留出体验及供应商对接时间',24000),
 (19,'annual-ops-c19','ENTERPRISE','云棠会展服务有限公司','会展服务','温书宁','采用分组签到，提前核对主持词',27000),
 (20,'annual-ops-c20','ENTERPRISE','清屿精密仪器有限公司','精密制造','邵予安','厂区参观需提前报备名单与鞋码',35000),
 (21,'annual-ops-c21','ENTERPRISE','鹿汀出版策划有限公司','出版服务','孟知南','偏好作家交流、阅读与音乐结合',19000),
 (22,'annual-ops-c22','ENTERPRISE','初岸农业科技有限公司','农业科技','宋星澜','关注供应链溯源和新消费渠道',33000),
 (23,'annual-ops-c23','ENTERPRISE','聿川商务服务有限公司','商务服务','许言川','重点接待合作伙伴，座次须提前确认',46000),
 (24,'annual-ops-c24','ENTERPRISE','晴序数字内容有限公司','数字内容','沈知意','需要演示设备及内容授权说明',29000),
 (25,'annual-ops-c25','INDIVIDUAL','江晚晴','', '江晚晴','偏好弦乐四重奏，周末与家人参加',4800),
 (26,'annual-ops-c26','INDIVIDUAL','陈予宁','', '陈予宁','偏好安静座位，不接收工作时段电话',6800),
 (27,'annual-ops-c27','INDIVIDUAL','林清和','', '林清和','关注当代艺术沙龙，希望收到展览导览',8800),
 (28,'annual-ops-c28','INDIVIDUAL','陆知远','', '陆知远','常携一位朋友参加，需要电子邀请函',5600),
 (29,'annual-ops-c29','INDIVIDUAL','苏映雪','', '苏映雪','偏好家庭包场，需照顾长者通行',12800),
 (30,'annual-ops-c30','INDIVIDUAL','许书瑶','', '许书瑶','关注茶文化和室内乐，晚间微信沟通',7200),
 (31,'annual-ops-c31','INDIVIDUAL','周景言','', '周景言','偏好企业开放日，需提前一周确认行程',9800),
 (32,'annual-ops-c32','INDIVIDUAL','叶知珩','', '叶知珩','常出差，优先提供可改期的活动方案',6800),
 (33,'annual-ops-c33','INDIVIDUAL','沈沐宁','', '沈沐宁','偏好小型私宴，同行者一位不食海鲜',15800),
 (34,'annual-ops-c34','INDIVIDUAL','方予乔','', '方予乔','重视活动照片隐私，不公开合影',8600),
 (35,'annual-ops-c35','INDIVIDUAL','顾星遥','', '顾星遥','希望收到季度艺术活动清单',10800),
 (36,'annual-ops-c36','INDIVIDUAL','温以南','', '温以南','偏好周六下午场次，停车信息提前发送',7600);

-- Only the eight positively identified local fixtures are completed/renamed.
-- Other customers, including records entered by the user, are not selected.
INSERT INTO operating_clients
SELECT 36+row_number() OVER(ORDER BY seed.n),c.id,c.kind,seed.name,seed.industry,seed.contact,seed.preference,seed.budget,true
FROM (VALUES
 (1,'local-ui-preview-01','林悦','','林悦','艺术沙龙与亲子活动，优先微信联系',6800),
 (2,'local-ui-preview-02','陈嘉宁','','陈嘉宁','季度演出安排与同行座位预留',4800),
 (3,'local-ui-preview-03','周沐','','周沐','会员续期回访，偏好小规模活动',8800),
 (4,'local-ui-preview-04','星澜文化有限公司','文化传媒','程清语','联合举办季度艺术沙龙',28000),
 (5,'local-ui-preview-05','青禾科技有限公司','软件服务','周庭安','经营主题参访，提前确认参加人员',32000),
 (6,'local-ui-preview-06','远山生活有限公司','生活服务','余知夏','年度合作交流，关注客户服务体验',22000),
 (7,'cus_9bdcf18f-8338-476a-9ece-080392192a2b','鸣川企业服务有限公司','企业服务','江清越','采购接洽和嘉宾接待，分阶段确认预算',26000),
 (8,'cus_c0f4cd2e-cb40-4ab9-b15e-180e11757eb8','望禾文化咨询有限公司','文化咨询','方书宁','沙龙策划与季度客户答谢',24000)
) AS seed(n,reference,name,industry,contact,preference,budget)
JOIN customers c ON c.company_id='annual-cm' AND (c.external_id=seed.reference OR c.id=seed.reference);

DO $$
DECLARE
 c constant text := 'annual-cm'; p record; employee record; slot integer; j integer;
 owners text[]; owner text; collaborator text; manager text; cid text; base_version integer;
 opened date; moment timestamptz; next_time timestamptz; member text; aid text; did text; bid text;
 profile_note text; follow_note text; event_type text; kind text; activity_title text; review_id text;
 actions text[]; action text; snap jsonb; contract_id text; attachment_id text; contract_end date;
 content text; data_bytes bytea; prior text; current_version integer;
BEGIN
 SELECT array_agg(id ORDER BY account) INTO owners FROM users
 WHERE company_id=c AND id LIKE 'annual-%' AND status='ACTIVE' AND role<>'FOUNDER' AND NOT must_change_password;

 INSERT INTO commerce_imports(company_id,id,sha256,actor_id,imported_at,member_applied,order_applied)
 VALUES(c,'annual-ops-commerce',md5('annual-ops-members')||md5('annual-ops-orders'),'annual-admin',
 '2026-12-03 18:30+08',(SELECT count(*) FROM operating_clients),(SELECT count(*)*4 FROM operating_clients));

 FOR p IN SELECT * FROM operating_clients ORDER BY n LOOP
  cid:=p.id;
  owner:=owners[1+(p.n-1)%array_length(owners,1)];
  collaborator:=owners[1+p.n%array_length(owners,1)];
  opened:=date '2026-06-08'+(p.n%19);
  profile_note:=p.preference||'。已形成固定对接机制，活动前核对名单、餐饮禁忌与交通安排；活动后两日内完成回访。';
  IF NOT p.existing THEN
   INSERT INTO customers(id,company_id,kind,name,phone,email,external_id,note,owner_id,contacts,
       gender,birth_date,wechat,address,credit_code,industry,company_scale,website,company_profile,
       source,tier,lifecycle_stage,tags,version,created_at,updated_at)
   VALUES(cid,c,p.kind,p.name,'1991100'||lpad(p.n::text,4,'0'),'contact'||p.n||'@customers.example',
       'CRM-2026-'||lpad(p.n::text,4,'0'),profile_note,owner,
       CASE WHEN p.kind='ENTERPRISE' THEN jsonb_build_array(
         jsonb_build_object('id',cid||'-contact-1','name',p.contact,'role','业务负责人','phone','1991200'||lpad(p.n::text,4,'0'),
           'email','business'||p.n||'@customers.example','wechat','contact_'||p.n,'note','活动、预算与名单确认'),
         jsonb_build_object('id',cid||'-contact-2','name',(ARRAY['李清宁','陈书禾','周景初','林意然'])[1+p.n%4],
           'role','行政及结算','phone','1991300'||lpad(p.n::text,4,'0'),'email','finance'||p.n||'@customers.example',
           'wechat','finance_'||p.n,'note','开票信息及接待安排')) ELSE '[]'::jsonb END,
       CASE WHEN p.kind='INDIVIDUAL' THEN (ARRAY['男','女'])[1+p.n%2] END,
       CASE WHEN p.kind='INDIVIDUAL' THEN make_date(1978+p.n%18,1+p.n%12,1+p.n%27) END,
       'service_'||lpad(p.n::text,4,'0'),'上海市'||(ARRAY['徐汇区','静安区','长宁区','浦东新区'])[1+p.n%4]||'预约接待中心',
       CASE WHEN p.kind='ENTERPRISE' THEN '91310000M'||lpad(p.n::text,9,'0') END,
       nullif(p.industry,''),CASE WHEN p.kind='ENTERPRISE' THEN (ARRAY['SMALL','MEDIUM','LARGE'])[1+p.n%3] END,
       CASE WHEN p.kind='ENTERPRISE' THEN 'https://client-'||p.n||'.example' END,
       CASE WHEN p.kind='ENTERPRISE' THEN p.name||'主要从事'||p.industry||'，合作集中于客户交流、员工文化与行业参访。' END,
       (ARRAY['MALL','PERFORMANCE','PRIVATE_BANQUET','COMPANY_VISIT','SALON','PARTNER_REFERRAL'])[1+p.n%6],
       (ARRAY['SILVER','GOLD','BLACK_VIP','STRATEGIC'])[1+p.n%4],
       CASE WHEN p.n%9=0 THEN 'AT_RISK' ELSE 'ACTIVE_CUSTOMER' END,
       jsonb_build_array(CASE WHEN p.kind='ENTERPRISE' THEN '企业年度合作' ELSE '个人会员' END,
         CASE WHEN p.n%9=0 THEN '续期回访' ELSE '稳定合作' END,p.preference),2,
       opened::timestamp AT TIME ZONE 'Asia/Shanghai','2026-12-03 16:00+08');
  ELSE
   -- Retain existing contacts and meaningful profile values; replace only known fixture labels.
   UPDATE customers SET name=p.name,
     owner_id=CASE WHEN owner_id IN(SELECT id FROM users WHERE company_id=c AND status='ACTIVE') THEN owner_id ELSE owner END,
     phone=coalesce(nullif(phone,''),'1991100'||lpad(p.n::text,4,'0')),
     email=coalesce(nullif(email,''),'contact'||p.n||'@customers.example'),
     external_id=coalesce(nullif(external_id,''),'CRM-2026-'||lpad(p.n::text,4,'0')),
     note=CASE WHEN note='' OR note LIKE '%虚构%' THEN profile_note ELSE note END,
     wechat=CASE WHEN wechat IS NULL OR wechat LIKE 'demo_%' OR wechat LIKE 'before-%' THEN 'service_'||p.n ELSE wechat END,
     address=coalesce(nullif(address,''),'上海市徐汇区预约接待中心'),
     gender=CASE WHEN p.kind='INDIVIDUAL' THEN coalesce(gender,'女') ELSE gender END,
     birth_date=CASE WHEN p.kind='INDIVIDUAL' THEN coalesce(birth_date,make_date(1985+p.n%10,1+p.n%12,1+p.n%27)) ELSE birth_date END,
     credit_code=CASE WHEN p.kind='ENTERPRISE' THEN coalesce(nullif(credit_code,''),'91310000M'||lpad(p.n::text,9,'0')) ELSE credit_code END,
     industry=CASE WHEN p.kind='ENTERPRISE' THEN coalesce(nullif(industry,''),p.industry) ELSE industry END,
     company_scale=CASE WHEN p.kind='ENTERPRISE' THEN coalesce(company_scale,'MEDIUM') ELSE company_scale END,
     website=CASE WHEN p.kind='ENTERPRISE' THEN coalesce(nullif(website,''),'https://client-'||p.n||'.example') ELSE website END,
     company_profile=CASE WHEN p.kind='ENTERPRISE' THEN coalesce(nullif(company_profile,''),p.name||'面向'||p.industry||'开展客户服务与业务交流。') ELSE company_profile END,
     contacts=CASE WHEN p.kind='ENTERPRISE' AND contacts='[]'::jsonb THEN jsonb_build_array(
       jsonb_build_object('id',cid||'-contact-1','name',p.contact,'role','业务负责人','phone','1991200'||lpad(p.n::text,4,'0'),
         'email','business'||p.n||'@customers.example','wechat','contact_'||p.n,'note','名单、方案与预算确认')) ELSE contacts END,
     source=coalesce(source,'PARTNER_REFERRAL'),lifecycle_stage='ACTIVE_CUSTOMER',
     tags=jsonb_build_array('稳定合作',CASE WHEN p.kind='ENTERPRISE' THEN '企业年度合作' ELSE '个人会员' END),
     version=version+1,updated_at=now() WHERE id=cid AND company_id=c;
   SELECT owner_id INTO owner FROM customers WHERE id=cid;
  END IF;
  IF collaborator=owner THEN collaborator:=owners[1+(p.n+2)%array_length(owners,1)]; END IF;

  FOR slot IN 1..4 LOOP
   INSERT INTO customer_entries(id,company_id,customer_id,title,content,actor_id,created_at,updated_at)
   VALUES(cid||'-ops-entry-'||slot,c,cid,
     (ARRAY['需求与沟通偏好','季度服务安排','预算与结算约定','服务交接清单'])[slot],
     CASE slot WHEN 1 THEN p.preference||'。主要通过微信同步，重要变更电话二次确认。'
       WHEN 2 THEN '每季度安排一场主题交流；演出与私宴按参加人数确认，参访提前七日提交名单。12月优先安排年度回访和下一年度计划。'
       WHEN 3 THEN '季度活动预算约'||p.budget||'元，先确认服务清单再开票；专属报价与折扣由创始人确认，避免对外传播。'
       ELSE '活动前三日复核名单、饮食禁忌和交通；结束后收集反馈、核对权益次数、整理照片授权及下次安排。' END,
     'annual-founder',(opened+slot)::timestamp AT TIME ZONE 'Asia/Shanghai','2026-12-03 16:00+08');
  END LOOP;

  FOR slot IN 1..8 LOOP
   moment:=((ARRAY[opened+2,date '2026-08-10'+p.n%8,date '2026-09-16'+p.n%7,
     date '2026-10-14'+p.n%8,date '2026-11-04'+p.n%4,date '2026-11-16'+p.n%4,
     date '2026-11-25'+p.n%3,date '2026-12-02'+p.n%2])[slot]+time '15:00') AT TIME ZONE 'Asia/Shanghai';
   next_time:=moment+CASE WHEN slot=8 THEN interval '7 days' ELSE interval '10 days' END;
   follow_note:=CASE slot
     WHEN 1 THEN '与'||p.contact||'确认合作目标：'||p.preference||'。已建立固定联系人和沟通时间。'
     WHEN 2 THEN '完成首轮方案沟通，提供两档活动组合与费用明细。客户优先选择小规模交流，要求提前确认嘉宾背景。'
     WHEN 3 THEN '确认演出场次与座位安排，会员权益已核对；同行人数无变更，电子凭证已发送。'
     WHEN 4 THEN '完成私宴及参访后回访，客户认可接待节奏；建议压缩自由交流前的介绍时长，已同步执行团队。'
     WHEN 5 THEN '核对11月沙龙议题和报名名单，客户希望增加行业案例。场地、餐饮和交通安排已落实。'
     WHEN 6 THEN '回访上次活动反馈，主要意见为签到需分流、会后资料集中发送。已完成资料交付并登记改进责任人。'
     WHEN 7 THEN '沟通年度服务使用情况，核对商城订单、年卡剩余次数与待结算项目。客户确认目前记录一致。'
     ELSE CASE WHEN p.n%9=0 THEN '客户预算审批延后，暂缓续期决定。已保留12月回访安排，待确认下一年度服务组合。'
       ELSE '确认12月交流安排与下一年度合作意向。已发送活动清单，约定下周确认参加人数及开票抬头。' END END;
   INSERT INTO customer_progress(id,company_id,customer_id,stage,note,actor_id,created_at,follow_up_type,next_follow_up_at)
   VALUES(cid||'-ops-follow-'||slot,c,cid,(ARRAY['需求确认','方案沟通','报名确认','活动回访','执行准备','满意度回访','年度盘点','续期沟通'])[slot],
     follow_note,CASE WHEN slot IN(4,6) THEN collaborator ELSE owner END,moment,
     (ARRAY['PHONE','WECHAT','WECHAT','CALLBACK','PHONE','VISIT','WECHAT','CALLBACK'])[slot],next_time);
  END LOOP;
  UPDATE customers SET last_follow_up_at=(SELECT max(created_at) FROM customer_progress WHERE customer_id=cid AND company_id=c) WHERE id=cid;
  content:=p.name||E'\n12月服务安排确认\n联系人：'||p.contact||E'\n客户要求：'||p.preference||
    E'\n执行事项：参加名单提前三日核对；现场按预约顺序签到；活动后回传资料并核对会员权益。'||
    E'\n后续安排：下一周回访年度合作计划，费用以书面确认方案为准。';
  data_bytes:=convert_to(content,'UTF8');
  INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,size_bytes,storage_provider,created_at)
  VALUES(cid||'-ops-follow-file',c,owner,p.name||'_服务安排确认.txt','text/plain; charset=utf-8',data_bytes,
    encode(sha256(data_bytes),'hex'),octet_length(data_bytes),'DATABASE',moment);
  INSERT INTO customer_progress_attachments(company_id,progress_id,attachment_id,created_at)
  VALUES(c,cid||'-ops-follow-8',cid||'-ops-follow-file',moment);

  -- Explicit least-privilege grants. Pricing/settlement entry stays founder-only.
  INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by,created_at)
  SELECT c,cid,recipient,resource,'annual-founder',opened::timestamp AT TIME ZONE 'Asia/Shanghai'
  FROM unnest(ARRAY[owner,collaborator]) recipient CROSS JOIN (
    SELECT 'field:'||unnest(ARRAY['kind','name','phone','email','note','status','ownerId','ownerName','gender','birthDate','wechat',
      'address','industry','companyScale','website','companyProfile','source','tier','lifecycleStage','tags','lastFollowUpAt']) AS resource
    UNION ALL SELECT 'entry:'||cid||'-ops-entry-'||s FROM generate_series(1,4) s WHERE s<>3
    UNION ALL SELECT 'progress:'||cid||'-ops-follow-'||s FROM generate_series(1,8) s
    UNION ALL SELECT 'contact:'||(item->>'id') FROM customers cust CROSS JOIN LATERAL jsonb_array_elements(cust.contacts) item
      WHERE cust.id=cid AND item->>'id' IS NOT NULL
  ) resources ON CONFLICT DO NOTHING;

  member:='00002026'||lpad(p.n::text,12,'0');
  -- Preserve an already-bound member instead of silently replacing its order linkage.
  SELECT coalesce((SELECT mall_member_id FROM customer_memberships WHERE customer_id=cid),member) INTO member;
  INSERT INTO commerce_members(company_id,external_member_id,level,status,joined_at,expires_at,source_updated_at,import_id,source_row)
  VALUES(c,member,CASE WHEN p.kind='ENTERPRISE' THEN '企业合作会员' ELSE '悦享会员' END,'ACTIVE',opened,date '2027-06-30',
     '2026-12-03 16:00+08','annual-ops-commerce',p.n) ON CONFLICT DO NOTHING;
  INSERT INTO customer_memberships(customer_id,company_id,mall_member_id,level,joined_at,expires_at,status,updated_at)
  VALUES(cid,c,member,CASE WHEN p.kind='ENTERPRISE' THEN '企业合作会员' ELSE '悦享会员' END,opened,date '2027-06-30','ACTIVE','2026-12-03 16:00+08')
  ON CONFLICT DO NOTHING;
  FOR slot IN 1..4 LOOP
   INSERT INTO commerce_orders(company_id,external_order_id,external_member_id,status,currency,amount,ordered_at,source_updated_at,import_id,source_row)
   VALUES(c,'00002026'||lpad(p.n::text,8,'0')||lpad(slot::text,6,'0'),member,
     CASE WHEN slot=4 THEN CASE WHEN p.n%5=0 THEN 'PENDING_PAYMENT' ELSE 'PAID' END
       WHEN slot=2 AND p.n%6=0 THEN 'REFUNDED' WHEN slot=3 AND p.n%7=0 THEN 'PARTIALLY_REFUNDED' ELSE 'COMPLETED' END,
     'CNY',round(p.budget*(ARRAY[0.35,0.15,0.25,0.25])[slot],2),
     ((ARRAY[date '2026-08-05',date '2026-09-10',date '2026-11-03',date '2026-12-02'])[slot]+time '10:00') AT TIME ZONE 'Asia/Shanghai',
     ((ARRAY[date '2026-08-20',date '2026-09-28',date '2026-11-20',date '2026-12-03'])[slot]+time '16:00') AT TIME ZONE 'Asia/Shanghai',
     'annual-ops-commerce',(p.n-1)*4+slot);
  END LOOP;

  FOR slot IN 1..3 LOOP
   bid:=cid||'-ops-benefit-'||slot;
   INSERT INTO customer_benefits(id,company_id,customer_id,kind,name,valid_from,valid_to,max_uses,created_at,updated_at)
   VALUES(bid,c,cid,(ARRAY['ANNUAL_CARD','MALL_MEMBER','OTHER'])[slot],
     (ARRAY['2026悦享演出年卡','会员专属沙龙席位','年度参访及接待权益'])[slot],opened,date '2027-06-30',
     (ARRAY[6,4,3])[slot],opened::timestamp AT TIME ZONE 'Asia/Shanghai','2026-11-20 16:00+08');
   FOR j IN 1..CASE WHEN slot=1 THEN 3 ELSE 1 END LOOP
    INSERT INTO customer_benefit_redemptions(id,company_id,benefit_id,customer_id,event_key,redeemed_at,note,used_at_redemption,remaining_at_redemption)
    VALUES(bid||'-use-'||j,c,bid,cid,bid||'-visit-'||j,
      ((ARRAY[date '2026-08-15',date '2026-09-18',date '2026-11-12'])[j]+time '19:00') AT TIME ZONE 'Asia/Shanghai',
      CASE slot WHEN 1 THEN '演出入场，已核对参加人及预约凭证' WHEN 2 THEN '主题沙龙签到，已确认本人到场' ELSE '参访接待，已核对当日名单' END,
      j,(ARRAY[6,4,3])[slot]-j);
   END LOOP;
  END LOOP;

  FOR slot IN 1..4 LOOP
   kind:=(ARRAY['PERFORMANCE','PRIVATE_BANQUET','COMPANY_VISIT','SALON'])[slot];
   activity_title:=(ARRAY['秋日室内乐会员专场','合作伙伴主题私宴','城市创新企业开放日','年度经营与艺术交流沙龙'])[slot];
   aid:='annual-ops-activity-'||slot; did:=cid||'-ops-delivery-'||slot;
   INSERT INTO offline_activities(id,company_id,activity_code,kind,title,business_date,location,description,created_by,created_at,updated_at)
   VALUES(aid,c,'ACT-2026-'||lpad(slot::text,3,'0'),kind,activity_title,
      (ARRAY[date '2026-08-15',date '2026-09-18',date '2026-11-12',date '2026-12-10'])[slot],
      (ARRAY['徐汇滨江音乐空间','静安庭院会客厅','浦东创新交流中心','长宁文化交流中心'])[slot],
      '预约制主题活动，包含签到、现场接待、名单核验、服务反馈及会后资料交付。','annual-admin','2026-07-10 10:00+08','2026-11-24 14:00+08')
   ON CONFLICT DO NOTHING;
   moment:=((ARRAY[date '2026-08-15',date '2026-09-18',date '2026-11-12',date '2026-12-10'])[slot]+time '20:30') AT TIME ZONE 'Asia/Shanghai';
   INSERT INTO offline_deliveries(id,company_id,customer_id,owner_id,kind,title,business_date,activity_id,
     activity_status,delivery_status,ended_at,delivered_at,version)
   VALUES(did,c,cid,owner,kind,activity_title,(moment AT TIME ZONE 'Asia/Shanghai')::date,aid,
      CASE WHEN slot<4 THEN 'ENDED' ELSE 'SCHEDULED' END,
      CASE WHEN slot<4 THEN 'DELIVERED' ELSE 'PENDING' END,
      CASE WHEN slot<4 THEN moment END,CASE WHEN slot<4 THEN moment+interval '2 days' END,CASE WHEN slot<4 THEN 3 ELSE 1 END);
   INSERT INTO offline_delivery_participants(company_id,delivery_id,employee_id) VALUES(c,did,owner),(c,did,collaborator);
   IF slot<4 THEN
    FOR j IN 1..2 LOOP
     review_id:=did||'-review-'||j;
     INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,
       reason,status,approval_mode,decision_source,created_at)
     VALUES(review_id,c,'annual-admin','OFFLINE_DELIVERY',did,j,
       jsonb_build_object('activityStatus',CASE WHEN j=1 THEN 'SCHEDULED' ELSE 'ENDED' END,'deliveryStatus','PENDING'),
       jsonb_build_object('action',CASE WHEN j=1 THEN 'END_ACTIVITY' ELSE 'CONFIRM_DELIVERY' END),
       CASE WHEN j=1 THEN '现场活动已结束，签到名单与照片交接完成' ELSE '客户回访完成，资料及权益核对无误' END,
       'APPROVED','DIRECT_MANAGER','DIRECT_MANAGER',moment+(j-1)*interval '2 days'-interval '1 hour');
     INSERT INTO review_steps(request_id,reviewer_id,position,state,reason,decided_at,company_id,applicant_id)
     VALUES(review_id,'annual-founder',1,'APPROVED','已复核名单、交接材料和客户确认记录',moment+(j-1)*interval '2 days',c,'annual-admin');
    END LOOP;
   END IF;
  END LOOP;

  -- Each maintained customer has a real-shaped approved change history and a distinct reviewer.
  SELECT coalesce((SELECT manager_id FROM reporting_relations WHERE employee_id=owner AND company_id=c),'annual-founder') INTO manager;
  SELECT version INTO base_version FROM customers WHERE id=cid;
  snap:=jsonb_build_object('customerId',cid,'changeType','PROFILE');
  review_id:=cid||'-ops-profile-approved';
  INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,reason,status,approval_mode,decision_source,created_at)
  VALUES(review_id,c,owner,'CUSTOMER_UPDATE',cid,base_version,
    snap||jsonb_build_object('changes',jsonb_build_object('note',(SELECT note FROM customers WHERE id=cid)),'customerVisibleName',p.name),
    snap||jsonb_build_object('changes',jsonb_build_object('note',profile_note||' 每次方案更新后发送书面确认。')),
    '客户回访后补充书面确认方式','APPROVED','DIRECT_MANAGER','DIRECT_MANAGER','2026-11-26 10:00+08');
  INSERT INTO review_steps(request_id,reviewer_id,position,state,reason,decided_at,company_id,applicant_id)
  VALUES(review_id,manager,1,'APPROVED','沟通偏好已与客户确认，可更新档案','2026-11-26 14:00+08',c,owner);
  UPDATE customers SET note=profile_note||' 每次方案更新后发送书面确认。',version=version+1 WHERE id=cid;
  IF p.n%5=0 OR p.n%7=0 THEN
   SELECT version INTO base_version FROM customers WHERE id=cid;
   review_id:=cid||'-ops-profile-'||CASE WHEN p.n%7=0 THEN 'pending' ELSE 'rejected' END;
   INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,
       reason,status,approval_mode,decision_source,created_at)
   VALUES(review_id,c,owner,'CUSTOMER_UPDATE',cid,base_version,
     snap||jsonb_build_object('changes',jsonb_build_object('wechat',(SELECT wechat FROM customers WHERE id=cid)),'customerVisibleName',p.name),
     snap||jsonb_build_object('changes',jsonb_build_object('wechat','service_contact_'||p.n)),
     '客户提出变更工作微信，申请核实后更新',CASE WHEN p.n%7=0 THEN 'PENDING' ELSE 'REJECTED' END,
     'DIRECT_MANAGER',CASE WHEN p.n%7<>0 THEN 'DIRECT_MANAGER' END,'2026-12-03 10:00+08');
   INSERT INTO review_steps(request_id,reviewer_id,position,state,reason,decided_at,company_id,applicant_id)
   VALUES(review_id,manager,1,CASE WHEN p.n%7=0 THEN 'PENDING' ELSE 'REJECTED' END,
     CASE WHEN p.n%7<>0 THEN '新微信尚未由原联系人确认，请完成电话复核后重新提交' END,
     CASE WHEN p.n%7<>0 THEN timestamptz '2026-12-03 15:00+08' END,c,owner);
  END IF;
  INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason,created_at)
  VALUES(c,'annual-founder','ANNUAL_OPERATING_CUSTOMER',cid,'{}',
     jsonb_build_object('source','annual-2026-v7','synthetic',true,'ownerId',owner),
     '年度经营场景迁移：客户档案、跟进、授权、订单、权益及交付关联','2026-12-04 08:00+08');
 END LOOP;

 -- Management access is explicit; no company-wide HR grant for ordinary employees.
 INSERT INTO hr_grants(company_id,user_id,access)
 SELECT c,id,'READ' FROM users WHERE company_id=c AND status='ACTIVE' AND role='FOUNDER'
 ON CONFLICT DO NOTHING;
 FOR employee IN SELECT * FROM users WHERE company_id=c AND id LIKE 'annual-%' AND status='ACTIVE' ORDER BY account LOOP
  content:=CASE employee.account
   WHEN 'admin' THEN '负责员工入职归档、劳动合同续签、组织资料核对与活动结算协调；每月复核到期合同及档案完整性。'
   WHEN 'zhou' THEN '负责客户与会员服务接口、订单数据核对、权限排查及线上问题定位；参与客户回访，将问题转化为可复现记录。'
   WHEN 'zhao' THEN '负责移动端客户查看、任务与日志体验、现场扫码与弱网支持；跟进客户端问题闭环。'
   WHEN 'chen' THEN '负责客户需求访谈、季度服务方案和验收口径；维护客户联系计划及跨团队需求排期。'
   WHEN 'lin' THEN '负责客户名单、活动资料整理、报名回访及需求记录；核对归档文件与跟进计划。'
   WHEN 'he01' THEN '负责活动邀请函、服务手册与客户体验设计；收集客户对报名、签到和现场动线的反馈。'
   WHEN 'xu01' THEN '负责视觉交付、会员内容体验和活动物料检查；跟踪客户反馈并维护改进清单。'
   WHEN 'tang' THEN '负责客户现场接待、参访排期、服务交付和满意度回访；落实安全、交通及饮食需求。'
   WHEN 'luo' THEN '负责商城订单、会员权益与活动名单核对；跟进数据差异、结算明细及客户资料更新。'
   ELSE CASE employee.role WHEN 'FOUNDER' THEN '负责年度经营计划、重点客户关系、合作预算与重大事项审批；定期复核交付质量及组织资源。'
     WHEN 'DIRECTOR' THEN '负责部门季度目标、客户服务资源协调和交付质量；审核团队变更，跟踪关键客户风险及人员培养。'
     ELSE '负责团队任务分配、客户方案复核、进度协调和交付验收；每周回顾客户反馈、任务风险及员工工作负荷。' END END;
  INSERT INTO employee_duties(company_id,employee_id,duties,version) VALUES(c,employee.id,content,2) ON CONFLICT DO NOTHING;
  contract_id:=employee.id||'-ops-contract'; attachment_id:=contract_id||'-file';
  contract_end:=CASE employee.account WHEN 'zhou' THEN date '2026-12-11' WHEN 'tang' THEN date '2026-12-19'
    WHEN 'chen' THEN date '2027-01-03' ELSE date '2028-05-17'+(length(employee.id)%60) END;
  content:='人员：'||employee.name||E'\n单位：澄明数字科技\n协议类型：'||
    CASE WHEN employee.role='FOUNDER' THEN '任职与职责协议' ELSE '劳动合同归档副本' END||
    E'\n起始日期：'||employee.employment_start_date||E'\n终止日期：'||contract_end||
    E'\n工作职责：'||content||E'\n工作地点：上海。工作安排按公司制度及双方约定执行。'||
    E'\n档案维护：岗位或合同事项变更需书面确认并保留历史版本。到期前由人事发起续签沟通。'||
    E'\n归档说明：本文件为本地验收环境的合成人员档案，不是现实主体签署的法律文件。';
  data_bytes:=convert_to(content,'UTF8');
  INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,size_bytes,storage_provider,created_at)
  VALUES(attachment_id,c,'annual-admin',employee.name||'_'||CASE WHEN employee.role='FOUNDER' THEN '任职协议' ELSE '劳动合同' END||'.txt',
    'text/plain; charset=utf-8',data_bytes,encode(sha256(data_bytes),'hex'),octet_length(data_bytes),'DATABASE',
    employee.employment_start_date::timestamp AT TIME ZONE 'Asia/Shanghai');
  INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,version,created_by,created_at)
  VALUES(contract_id,c,employee.id,employee.name||' · '||CASE WHEN employee.role='FOUNDER' THEN '任职与职责协议' ELSE '劳动合同' END,
    employee.employment_start_date,contract_end,attachment_id,2,'annual-admin',employee.employment_start_date::timestamp AT TIME ZONE 'Asia/Shanghai');
  INSERT INTO contract_recipients(contract_id,user_id) VALUES(contract_id,'annual-admin'),(contract_id,'annual-founder');
  SELECT to_jsonb(e)||jsonb_build_object('recipients',jsonb_build_array('annual-admin','annual-founder')) INTO snap
  FROM employee_contracts e WHERE e.id=contract_id;
  INSERT INTO employee_contract_versions(contract_id,version,snapshot,changed_by,changed_at)
  VALUES(contract_id,1,jsonb_set(jsonb_set(snap,'{version}','1'),'{recipients}',jsonb_build_array('annual-admin')),'annual-admin',employee.employment_start_date::timestamp AT TIME ZONE 'Asia/Shanghai'),
        (contract_id,2,snap,'annual-admin','2026-11-23 15:00+08');
  INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason,created_at)
  VALUES(c,'annual-admin','ANNUAL_OPERATING_HR',contract_id,'{}',jsonb_build_object('source','annual-2026-v7','synthetic',true),
    '年度场景：归档职责、合同正文与版本；数据库附件不代表OSS上传验证','2026-12-04 08:00+08');
 END LOOP;
END $$;
