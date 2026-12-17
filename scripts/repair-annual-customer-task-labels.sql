-- 运维修复 #170：仅 annual-cm；先备份并在隔离副本验证，再通过 psql -v ON_ERROR_STOP=1 执行。
-- 不修改已发布 Flyway，不改组织、客户资料、任务正文/日期/参与人或既有历史。
-- 客户标签按客户 ID 稳定绑定；名称仅用于识别现有任务，歧义或冲突必须人工核对。
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '8s';
SET LOCAL statement_timeout = '60s';
SET LOCAL search_path = public;
SELECT pg_advisory_xact_lock(hashtext('annual-cm:customer-task-label-repair'));
LOCK TABLE customers, tasks, task_labels, task_label_links IN SHARE ROW EXCLUSIVE MODE;

DO $guard$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM users WHERE id='annual-admin' AND company_id='annual-cm' AND role='ADMIN' AND status='ACTIVE')
       OR NOT EXISTS (SELECT 1 FROM users WHERE id='annual-founder' AND company_id='annual-cm' AND role='FOUNDER' AND status='ACTIVE') THEN
        RAISE EXCEPTION 'Expected annual-cm operations identities are missing';
    END IF;
    IF EXISTS (SELECT 1 FROM customers WHERE company_id='annual-cm' AND (btrim(name)='' OR length(name)>100)) THEN
        RAISE EXCEPTION 'Customer name cannot be represented by a task label';
    END IF;
END $guard$;

CREATE TEMP TABLE customer_label_plan ON COMMIT DROP AS
SELECT c.id customer_id,c.name,
       'annual-customer-label-'||md5(c.id) label_id,
       (ARRAY['#D6E2DE','#D8E1EC','#E3DCE8','#E9DFD5','#E7DADC','#DFE4D5','#D9E4E6','#E7E2D5'])
           [1+((row_number() OVER (ORDER BY c.id)-1)%8)::int] color,
       CASE WHEN EXISTS (SELECT 1 FROM users u WHERE u.id=c.created_by AND u.company_id=c.company_id AND u.role='FOUNDER')
            THEN c.created_by ELSE 'annual-founder' END creator_id
FROM customers c WHERE c.company_id='annual-cm';

CREATE TEMP TABLE customer_task_map ON COMMIT DROP AS
SELECT t.id task_id,p.customer_id,p.label_id
FROM tasks t JOIN customers c ON c.company_id=t.company_id
JOIN customer_label_plan p ON p.customer_id=c.id
WHERE t.company_id='annual-cm' AND
      (t.body->>'customerId'=c.id OR starts_with(t.title,c.name||' · ') OR starts_with(t.title,c.name||'：'));

DO $guard$
BEGIN
    IF EXISTS (SELECT 1 FROM customer_task_map GROUP BY task_id HAVING count(*)<>1) THEN
        RAISE EXCEPTION 'Ambiguous customer task; explicit customer-ID mapping is required';
    END IF;
    IF EXISTS (SELECT 1 FROM review_requests r JOIN customer_task_map m ON r.target_id=m.task_id
               WHERE r.company_id='annual-cm' AND r.status='PENDING') THEN
        RAISE EXCEPTION 'A mapped task has a pending review; resolve it before repair';
    END IF;
    IF EXISTS (SELECT 1 FROM task_labels l JOIN customer_label_plan p ON l.id=p.label_id
               WHERE l.company_id<>'annual-cm' OR l.customer_id IS DISTINCT FROM p.customer_id
                  OR l.department_id IS NOT NULL OR l.status<>'ACTIVE' OR l.name<>p.name OR l.color<>p.color) THEN
        RAISE EXCEPTION 'Existing repair label differs; preserve it for manual reconciliation';
    END IF;
    IF EXISTS (SELECT 1 FROM task_labels l JOIN customer_label_plan p
                 ON l.company_id='annual-cm' AND l.department_id IS NULL AND l.status='ACTIVE' AND l.name=p.name
               WHERE l.id<>p.label_id) THEN
        RAISE EXCEPTION 'Customer already has a same-name label; reconcile explicitly instead of duplicating it';
    END IF;
END $guard$;

CREATE TEMP TABLE created_customer_labels ON COMMIT DROP AS
WITH created AS (
    INSERT INTO task_labels(id,company_id,name,category,color,creator_id,customer_id)
    SELECT label_id,'annual-cm',name,'客户',color,creator_id,customer_id FROM customer_label_plan
    ON CONFLICT(id) DO NOTHING RETURNING *
) SELECT * FROM created;

INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason)
SELECT 'annual-cm','annual-admin','TASK_LABEL_CREATED_BY_OPERATIONS',id,'{}',
       jsonb_build_object('name',name,'customerId',customer_id,'color',color,'version',version),
       '运维修复 #170：按用户要求补齐客户同名低饱和标签，显式绑定客户 ID'
FROM created_customer_labels;

CREATE TEMP TABLE relabeled_tasks ON COMMIT DROP AS
SELECT t.id,t.company_id,t.version,t.phase,t.body,t.issuer_id,m.customer_id,m.label_id,
       COALESCE((SELECT jsonb_agg(x.label_id ORDER BY x.label_id) FROM task_label_links x
                 WHERE x.company_id=t.company_id AND x.task_id=t.id),'[]'::jsonb) old_labels
FROM tasks t JOIN customer_task_map m ON m.task_id=t.id
WHERE t.company_id='annual-cm' AND
      (t.body ? 'labelId' OR t.body->'labelIds' IS DISTINCT FROM jsonb_build_array(m.label_id)
       OR (SELECT count(*) FROM task_label_links x WHERE x.company_id=t.company_id AND x.task_id=t.id)<>1
       OR NOT EXISTS (SELECT 1 FROM task_label_links x WHERE x.company_id=t.company_id AND x.task_id=t.id AND x.label_id=m.label_id));

DELETE FROM task_label_links x USING relabeled_tasks r WHERE x.company_id=r.company_id AND x.task_id=r.id;
INSERT INTO task_label_links(task_id,label_id,company_id)
SELECT id,label_id,company_id FROM relabeled_tasks;
UPDATE tasks t SET body=(t.body-'labelId'-'labelIds')||jsonb_build_object('labelIds',jsonb_build_array(r.label_id)),
                   version=t.version+1
FROM relabeled_tasks r WHERE t.id=r.id AND t.company_id=r.company_id AND t.version=r.version;

-- 新版标签修订不改变验收标准，复制本版验收项，旧版和已提交成果保留。
INSERT INTO task_acceptance_items(company_id,task_id,version,item_id,body)
SELECT i.company_id,i.task_id,r.version+1,i.item_id,i.body
FROM task_acceptance_items i JOIN relabeled_tasks r
  ON i.company_id=r.company_id AND i.task_id=r.id AND i.version=r.version;

INSERT INTO task_events(company_id,task_id,actor_id,type,body,from_phase,to_phase,task_version)
SELECT r.company_id,r.id,'annual-admin','REVISED',
       t.body||jsonb_build_object('source','operations:customer-task-labels:170','customerId',r.customer_id),
       r.phase,r.phase,r.version+1 FROM relabeled_tasks r JOIN tasks t ON t.id=r.id AND t.company_id=r.company_id;
INSERT INTO audit_records(company_id,actor_id,type,object_id,before_value,after_value,reason)
SELECT company_id,'annual-admin','TASK_CUSTOMER_LABEL_REPAIRED',id,
       jsonb_build_object('labelIds',old_labels,'version',version),
       jsonb_build_object('labelIds',jsonb_build_array(label_id),'customerId',customer_id,'version',version+1),
       '运维修复 #170：将现有客户任务的通用标签换为客户名称标签，不改任务内容和阶段'
FROM relabeled_tasks;

-- 使用与任务修订相同的事务 outbox；重放不重复发通知。
INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
SELECT md5('customer-label-repair:170:'||r.id||':'||(r.version+1)||':'||x.user_id),
       r.company_id,x.user_id,'TASK_REVISED',r.id,
       jsonb_build_object('taskVersion',r.version+1,'actorId','annual-admin'),
       'task_revised:'||r.id||':'||(r.version+1)||':'||x.user_id
FROM relabeled_tasks r JOIN LATERAL (
    SELECT r.issuer_id user_id UNION SELECT p.user_id FROM task_participants p WHERE p.company_id=r.company_id AND p.task_id=r.id
) x ON true ON CONFLICT(dedup_key) DO NOTHING;

DO $verify$
BEGIN
    IF EXISTS (SELECT 1 FROM customer_task_map m JOIN tasks t ON t.id=m.task_id
               WHERE t.body ? 'labelId' OR t.body->'labelIds'<>jsonb_build_array(m.label_id)
                  OR NOT EXISTS (SELECT 1 FROM task_label_links x JOIN task_labels l ON l.id=x.label_id AND l.company_id=x.company_id
                                 WHERE x.task_id=t.id AND x.company_id=t.company_id AND l.customer_id=m.customer_id
                                   AND l.status='ACTIVE' AND l.department_id IS NULL)) THEN
        RAISE EXCEPTION 'Customer-task label consistency check failed';
    END IF;
END $verify$;
SELECT (SELECT count(*) FROM created_customer_labels) labels_created,
       (SELECT count(*) FROM relabeled_tasks) tasks_changed,
       (SELECT count(*) FROM customer_task_map) matched_tasks,
       (SELECT count(DISTINCT customer_id) FROM customer_task_map) customers_with_existing_tasks;
COMMIT;
