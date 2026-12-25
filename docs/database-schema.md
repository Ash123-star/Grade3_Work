# 后端数据库字段说明

## v4.0 工作区迁移 V68–V77

- V68–V69：`sessions.web_admin` 默认 false。`customers.created_by` 保留有证据的创建人，`review_founder_id` 记录审核责任；历史注册和线下待审单作废。`customer_share_windows.revoked_at` 仅撤销单个来源。`customer_personal_plans` 按客户、提交人、提交时间取最新正式记录。`customer_member_periods` 保存独立会员期和核销引用，金额未知时保留 NULL，不迁移旧 VIP 余额。
- V70–V71：`attachments.signed_for` 绑定已有员工；`employee_contract_versions.original_id` 只关联同公司快照中的原件。`unsigned_contract_hashes` 记录入职前待签件摘要，`employee_contracts.proof_type` 区分劳动合同与任职证明，历史未知留空。
- V72 固定标签及会员期触发器的架构搜索路径。V73–V74 的 `pdf_id` 分别关联正式版本和待核对批次文件。PDF 原件复用原文件，其他格式以独立私有附件保存转换件。已归档的原件和 PDF 不随暂存批次过期删除。

- V75：`signed_original_previews` 将已有员工的非 PDF 原件和转换件一一配对，两个附件与员工均以公司内复合外键校验。原始 PDF 仍使用 V70 的 `signed_for`。配对不代表归档；签署、换版前需复查员工、上传人、文件状态及两份内容的摘要。归档后按版本引用读取，未归档对象仍按暂存策略清理。

- V76：`customer_member_periods.allowance` 保存授权额度，区别于实付 `paid`。新期额度为 10000.00，实付为 0；`redeemed + remaining = allowance`。历史额度不自动填充。`member_import_batches` 保存文件摘要、操作者、行数及回执，`member_import_orders` 以公司和订单编号为主键，关联批次及会员期，保存来源行、中奖、订单金额、实际扣减和前后余额。文件正文、备注、电话、物流不写入流水。沿用 `CommandKeys` 记录确认请求，操作类型 `MEMBER_IMPORT_V4`。

- V77：`member_import_batches` 与 `customer_import_batches` 新增可空 `attachment_id`，新增 `company_contract_templates`（单公司同时至多一条 `active=true`，保留历史模板版本），三处均以同公司复合外键引用 `attachments`。扩展 `hr_reserved_attachments`、`customer_bound_files` 防止模板与导入原件被跨用途复用。已确认的导入原件和历史模板受清理保护；未确认的客户预检在批次和附件均过期后可清理。

以下历史模型与上述变更冲突时，以 Flyway 已应用版本及[运行契约](backend-interface.md)为准。

本文说明当前运行 Spring Boot 后端使用的 PostgreSQL 数据库。实际启动时使用 `server/src/main/resources/db/migration/` 的 Flyway 迁移；`deploy/postgresql/` 是独立的数据基础设施包，字段模型和 ID 类型不同，不能把两套脚本混合执行。

V81 更新 customer_review_routes，客户审核按在审步骤、责任创始人、公司备用创始人及同公司其他合资格创始人分派。显式移交给有效创始人时优先采用接任人。待审申请由路由恢复任务重新核对，沿用已有 review_steps 和审计表记录变更。

V62 合同生命周期与 V63 公司后备审批见下文。V64 为 `offline_deliveries` 追加 location/outcome（旧记录为空串），新增带公司/客户/参与记录及附件复合外键的 `customer_participation_attachments`。

V65（#130 / #107 / #116）允许 `member_value_entries` 记录带符号的前后净额，保留冲正约束；CREDIT 必须在原 `source_id` 和公司内 `commerce_import_id` 间二选一，新增客户活动时间索引。`commerce_import_previews.summary` 存预检报告，默认 30 分钟过期；升级前未确认的预检失效，须重新上传。

`hr_contract_intake_batches` 按公司及发起人隔离，24 小时到期；`hr_contract_intake_items` 每文件一行，保存附件、识别证据、状态、版本及确认关联。`attachments.contract_intake` 在上传前标识原件；`hr_reserved_attachments` 统一引用待审核原件、合同档案及 V62 草稿生成件，禁止跨业务复用。清理到期批次不得清理已归档原件。回退时先停写并保留 V65 数据；已有负净额或七列入账时不能直接恢复旧约束或旧服务。

V40 仅扩展 `review_requests` 的审核模式和决定来源约束，`TASK_MANAGER`、`TASK_RECIPIENT` 只允许用于 `TASK_CREATE`。历史行不回填、不重路由；新机制沿用带公司外键、禁止自审的 `review_steps`，关闭新入口不删除历史决定。依赖 V36 的员工职位与目录基线。

V41 为二期 D 新增 `offline_deliveries`、`offline_delivery_participants`、`offline_delivery_commands`。前两者用复合公司外键关联客户、员工及线下记录；主记录存活动和交付的独立状态、对应时间及版本，约束要求交付不能早于活动结束。`review_requests` 增加 `OFFLINE_DELIVERY` 和同公司同记录的待审唯一索引；命令回执按公司、操作者及键隔离。应用回退前应先处理待审 D 申请，避免旧版本识别不了新审核类型；保留 V41 表和 Flyway 历史，不手工降级迁移。

## 使用约定

V54 新增客户团队、授权时段和授权项；`effective_customer_grants` 合并历史条目和当前有效时段，`editable_customer_grants` 不包含由只读申请产生的授权。有效区间为 `[starts_at, ends_at)`，不依赖作业改写过期状态。旧待审的客户修改保留申请并停止旧步骤，需明确配置团队后恢复。没有批量选择默认创始人。

V55 新增 `review_routing_incidents`、待审重查索引和步骤恢复来源。定时重查跳过行锁，后续轮次重试；步骤与通知同事务处理。升级前备份正式库；回退应用不会撤销迁移或恢复 V54 停止的旧审批步骤，不应手工降级 Flyway 历史。

V56 只为 `offline_deliveries` 增加同公司活动名单索引、未关联候选的类型与日期索引。关联复用原 `activity_id`，不另存出席名单，不修改任何历史数据；回退应用仍可读取原记录。

V57 为 `task_labels` 增加可空 `customer_id`、同公司复合外键和查询索引；仅公司级标签可以绑定。历史标签默认未绑定，不按名称回填。改名保留绑定，转为部门标签或删除目标客户时解除绑定；不删除标签或任务。

V59 新增 `member_value_accounts/sources/entries/allocations`。原表行、决策、摘要及经办人按公司/客户归档，不向普通员工返回收货资料。只有确认订单才能入账，CNY 金额采用 `numeric(20,2)`；公司订单号、客户期初、原交易冲正各有唯一约束。分摊与流水同事务完成。旧订单及次数不迁移、不删除；回退应用时保留 V59 表、数据与 Flyway 记录。

V60 给来源表追加 `ingest_sequence` 和可空的 `reported_used`，不推算旧批次的累计已省。补记限最新已核实的非期初批次；`member_value_reconciliations` 按公司唯一约束逐笔外部凭据，并用公司和客户复合外键关联来源与消费。补记、证据和原单分摊同事务更新。回退应用保留 V60 表、列、已记流水和 Flyway 记录，不能靠删数据撤销消费。

- `company_id`：公司租户标识。所有业务表都必须沿公司外键关联，服务端查询还要额外执行角色和组织范围检查。
- `id`：业务对象唯一标识，当前后端使用文本 ID；客户端只能使用 API 返回的 ID。
- `version`：乐观并发版本。新增对象从 `0` 作为请求版本，数据库记录从 `1` 开始；更新必须携带当前版本。
- `created_at`、`submitted_at`、`decided_at` 等时间字段使用 PostgreSQL `timestamptz`，保存 UTC。日报的 `business_date` 是 Asia/Shanghai 业务日期。
- `body`、`input`、`output`：JSONB 载荷，只保存对应模块的业务内容。密码、手机号、API Key 和私人备注不得写入 AI 输入。

## 组织与权限

| 表 | 字段 | 作用 |
|---|---|---|
| `companies` | `id`, `name` | 公司租户及名称 |
| `companies` | `version`, `review_policy` | 公司配置版本与旧审核策略兼容载荷；当前固定直属上级单级，MEMBERSHIP由管理员确认，不允许恢复旧多级策略 |
| `departments` | `id`, `company_id`, `name` | 部门及所属公司 |
| `teams` | `id`, `company_id`, `department_id`, `name` | 团队及部门归属 |
| `users` | `id`, `company_id`, `account`, `password_hash` | 登录身份和密码摘要 |
| `users` | `phone`, `name`, `profile` | 手机号、姓名和个人资料；手机号不能重复 |
| `users` | `email`, `gender`, `age` | V22权威资料列；可空，邮箱最长320、性别最长32、年龄为非负整数；简介/头像仍merge至profile，读列不被旧JSON值覆盖 |
| `users` | `employment_start_date` | V22可信入职业务日；历史无来源为NULL，新成员确认生效时写上海日期；NULL不推导缺交 |
| `users` | `department_id`, `team_id` | 组织归属；复合外键防止跨公司或跨部门团队引用 |
| `users` | `role`, `status` | 主角色和 `PENDING/ACTIVE/DISABLED` 状态 |
| `users` | `must_change_password` | 是否必须首次改密 |
| `users` | `dispatch_enabled`, `company_reviewer` | 派发资格和独立公司复核职责开关 |
| `roles` | `id` | `ADMIN/FOUNDER/DIRECTOR/LEADER/EMPLOYEE` 角色代码 |
| `permissions` | `id` | 权限代码；当前主要用于保留权限目录 |
| `user_roles` | `user_id`, `role_id` | 角色关联表；应用修改角色时需与 `users.role` 同步 |
| `reporting_relations` | `employee_id`, `manager_id`, `company_id` | 直属汇报关系；V4 触发器阻止直接和间接循环 |
| `sessions` | `token_hash`, `user_id`, `expires_at` | 会话摘要、所属用户和过期时间 |

## 导图、任务和附件

| 表 | 字段 | 作用 |
|---|---|---|
| `dashboard_items` | `kind`, `owner_id` | `COMPANY` 公司重点或 `PERSONAL` 个人重点 |
| `dashboard_items` | `title`, `body`, `pinned`, `archived`, `position` | 重点内容、置顶、归档和排序 |
| `private_notes` | `owner_id`, `resource`, `object_id`, `text` | 仅本人可见的任务或公司重点备注 |
| `tasks` | `issuer_id`, `owner_id` | 派发者及兼容负责人投影；当前业务参与人以task_participants为准 |
| `tasks` | `title`, `start_at`, `deadline`, `body` | 标题、可空开始时间、截止时间和表单字段；不保存派发页面的完成情况字段 |
| `task_participants` | `task_id`, `user_id`, `company_id` | V20无角色参与人集合，复合外键限制同公司；查询按start_at/deadline与网格区间相交 |
| `tasks` | `phase`, `version` | 后台流转阶段和并发版本 |
| `task_assignees` | `task_id`, `user_id`, `kind` | 主负责人或协作者；主负责人由唯一索引保证只有一名 |
| `task_events` | `sequence`, `type`, `actor_id`, `body` | 任务事件时间线，包含派发、接收、反馈、验收、撤回、归档和修订 |
| `attachments` | `owner_id`, `filename`, `content_type`, `data` | 元数据及历史数据库副本；新文件正文写私有OSS，授权由服务端再次判断 |
| `attachments` | `storage_provider`, `object_key`, `size_bytes`, `file_hash`, `storage_state`, `storage_version`, `storage_updated_at` | V33新增存储来源、完整性和PENDING/READY/DELETING/DELETED状态；仅READY未过期文件可读/绑定 |
| `storage_delete_jobs` | `object_key`, `attachment_id`, `attempts`, `available_at` | 持久化、幂等的外部对象删除与重试 |
| `generated_files` | `owner_id`, `attachment_id`, `kind`, `sources` | 临时CSV/模板产物的全部来源及版本；沿附件有效期拒读，不能作为长期附件绑定 |
| `asset_releases`, `asset_current` | `manifest`, `manifest_hash`, `release_id`, `version` | 不可变全量静态清单与原子激活指针，不含私有用户文件 |
| `attachment_migrations` | `attachment_id`, `object_key`, `file_hash`, `expected_version`, `state` | 历史迁移意图、断点恢复及版本核对；备份/清除/回滚见[OSS说明](oss-storage.md) |
| `attachments` | `task_id` | 已关联任务；未关联时只有上传者可见 |
| `attachments` | `expires_at` | 已有附件有效期；成果反馈引用要求有实际文件且未过期，单次最多5个、任务累计最多100个，绑定与事件同事务 |

## 日报

| 表 | 字段 | 作用 |
|---|---|---|
| `daily_logs` | `owner_id`, `business_date` | 日报所有者和业务日期；二者唯一保证每天一份主日报 |
| `daily_logs` | `body` | `work`、`blockers`、`tomorrow`、`hours`、兼容字段 `taskIds` |
| `daily_logs` | `submitted`, `submitted_at`, `version` | 草稿/已提交状态、提交时间和并发版本 |
| `log_tasks` | `company_id`, `log_id`, `task_id` | 日报与任务的结构化关系；V4 增加跨公司复合外键 |
| `log_versions` | `log_id`, `version`, `body` | 已提交日报及审核生效修订的历史版本 |
| `log_reads` | `log_id`, `reader_id`, `read_at` | 阅读记录，不修改日报正文 |
| `log_comments` | `log_id`, `actor_id`, `text` | 独立日报评语 |

`daily_logs.body.taskIds` 为现有客户端兼容字段，后端保存草稿和审核生效时同步 `log_tasks`。后续统计和关联查询应优先使用 `log_tasks`。

## 审核与审计

| 表 | 字段 | 作用 |
|---|---|---|
| `review_requests` | `kind`, `target_id`, `applicant_id` | 被审核对象、对象 ID 和申请人 |
| `review_requests` | `expected_version`, `before_value`, `candidate` | 版本基线、原值和候选值 |
| `review_requests` | `reason`, `status` | 变更理由和 `PENDING/APPROVED/REJECTED/SUPERSEDED` 状态 |
| `task_pins` | `user_id`, `task_id`, `company_id`, `pinned_at` | V29个人任务置顶；主键(user_id,task_id)，租户外键随用户/任务级联删除；不影响任务version |
| `review_requests` | `approval_mode`, `decision_source` | V22增加DIRECT_MANAGER/ADMIN_MEMBERSHIP/LEGACY模式和DIRECT_MANAGER/ADMIN_MEMBERSHIP/FOUNDER_EXEMPT决定来源；V28增加FOUNDER_PEER模式与决定来源，创始人存量待审在公司另有在职创始人时转为互审，失效审核步骤SUPERSEDED并重新分配，仍无审核人写REVIEW_UNASSIGNED；历史待审迁移不应用候选，已决记录不变 |
| `review_steps` | `request_id`, `applicant_id`, `reviewer_id`, `position` | 审核申请人、审核人和审核顺序；V4 禁止审核人等于申请人 |
| `review_steps` | `state`, `reason`, `decided_at` | 步骤结果、驳回理由和决定时间 |

V22将旧待审步骤标记为SUPERSEDED并保留历史，每个申请至多一个PENDING步骤（部分唯一索引）；旧LOG正文候选失效。接口决定命令携带expectedVersion，重验当前直属关系；MEMBERSHIP不适用创始人免审。
| `audit_records` | `actor_id`, `type`, `object_id` | 操作者、审计事件和对象 |
| `audit_records` | `before_value`, `after_value`, `reason` | 修改前后内容和理由 |

## 消息与幂等

| 表 | 字段 | 作用 |
|---|---|---|
| `outbox_events` | `dedup_key`, `recipient_id`, `type`, `object_id` | 事务内写入的待投递通知，去重键防止重复提醒 |
| `outbox_events` | `delivered_at` | 成功投递到站内通知的时间 |
| `notifications` | `sequence`, `recipient_id`, `is_read` | SSE 顺序号、接收人和已读状态 |
| `idempotency_keys` | `actor_id`, `key`, `request_hash`, `task_id` | 派发请求幂等键、请求摘要和最终任务 |

## AI 地图

| 表 | 字段 | 作用 |
|---|---|---|
| `ai_jobs` | `owner_id`, `state`, `input`, `output` | AI 请求所有者、执行状态、脱敏输入和建议草稿 |
| `ai_jobs` | `partial`, `tokens`, `version`, `error` | 流式中间文本、用量、编辑版本和失败信息 |
| `ai_jobs.input` | `scope` | SELF或AUTHORIZED，旧输入缺失时按AUTHORIZED兼容；worker/retry保留选定范围，不另设重复列 |
| `ai_task_confirmations` | `company_id`, `owner_id`, `job_id`, `client_key` | V23确认回执；复合外键关联同公司同所有者作业，owner/job/key唯一 |
| `ai_task_confirmations` | `job_version`, `action_index`, `request_hash`, `source_refs`, `response` | 原确认版本、0–2行动索引、规范化命令摘要、原来源和原响应；与TASK_CREATE审核同事务，重放前重验来源权限 |
| `ai_map_nodes` | `owner_id`, `job_id`, `body` | 归用户所有的 AI 地图节点及来源 |
| `ai_map_edges` | `owner_id`, `source_id`, `target_id`, `body` | 节点关系；复合外键保证节点属于同一用户和公司 |

## 二期商城快照与来源（Issue #107）

V39 在 `server` Flyway 新增三张表。

| 表 | 标识与约束 | 数据 |
| --- | --- | --- |
| `commerce_imports` | `(company_id,id)` 主键，`(company_id,sha256)` 唯一 | 执行人、时间、原文件 SHA-256、会员及订单写入与跳过计数。复合外键限制执行人公司。 |
| `commerce_members` | `(company_id,external_member_id)` 主键 | 会员等级、状态、加入和到期日、源更新时间、导入批次和文件行。 |
| `commerce_orders` | `(company_id,external_order_id)` 主键，会员及批次复合外键限制同公司 | 可空会员 ID、下单时间、状态、币种、`numeric(19,4)` 原始金额、源更新时间、导入批次和文件行。 |

公司行锁覆盖文件查重、快照写入、回执和审计，各表唯一键保证并发下的外部身份一致性。订单索引支持公司下单窗口和按商城会员查询。C 的 `customer_memberships.mall_member_id` 保存显式客户关联。导入方保留原文件并用 SHA-256 对照，服务端保存凭据及当前快照来源。

客户与会员使用 V37/V38，商城导入使用 V39，任务申请使用 V40。回滚配套应用时保留 V39 表与数据。

V49 为客户主档增补档案、来源/等级/生命周期/标签与联系人稳定 ID，回填最近跟进时间并新增公司、授权和筛选索引；保留既有客户类型、字段值与版本。V50 为跟进追加方式和计划时间、注册两种客户审核类型，按公司/客户/申请者限制一条待审申请，并增加客户审核命令回执。V51 增加按公司及上传人隔离的订单表格预检；正式入库后仅保留回执，订单 `source_row` 兼容含表头的第 501 行。回退旧应用前先处理新类型待审单；不改写已发布迁移或直接删除新增业务数据。

## 二期活动主数据与会员引用（V52/V53）

| 表/字段 | 约束与用途 |
| --- | --- |
| `offline_activities` | V52 活动主数据。`id` 主键，`(company_id,id)` 唯一；公司/创建人、公司/导入批次复合外键。类型为四类线下业务，状态 ACTIVE/ARCHIVED；`version` 初始1，更新递增；保存编码、标题、日期、地点、说明与时间戳 |
| `offline_activities_code_uidx` | 仅 ACTIVE 且编码非空时，`(company_id,activity_code)` 唯一；无编码活动由应用层在公司锁内按类型/标题/日期查重。列表索引为公司/状态/日期倒序 |
| `offline_activity_imports` | 正式批次，`id` 主键，`(company_id,id)` 和 `(company_id,file_sha256)` 唯一；记录操作者、applied/skipped、创建时间。不同文件零写入时整个事务回滚，不保留空批次 |
| `offline_activity_import_previews` | 公司及上传者隔离，保存文件名、SHA-256、解析行、结果与1小时有效期；确认后清空解析行并保存回执。同文件预检可回显本公司既有批次，不新增正式批次或活动 |
| `offline_deliveries.activity_id` | V52 新增可空字段；`(company_id,activity_id)` 引用本公司活动。新客户端选活跃活动并保存当时快照；历史空值保留，不回填或强制改为 NOT NULL |
| `commerce_members.reference_only` | V53 新增，默认false。订单表格遇未建档会员号时补建引用占位；true 时约束状态 DISABLED、等级为空、加入/到期日为空，不能作为有效会员权益。正常会员资料导入后可更新为正式会员 |
| `commerce_members.source_row` | 正式会员资料范围1–500；引用占位兼容订单表格含表头的第501行 |
| `commerce_sheet_history_idx` | V53 对已有结果的订单预检按 `(company_id,file_sha256)` 建部分索引，加速表格重放查询 |

V52/V53 均为增量迁移；回退应用时保留新表、新列与 Flyway 历史，先处理新业务类型待审单。活动已归档不删除历史业务与批次；不要修改已发布迁移或删除唯一键来重新导入同一文件。接口和角色规则见 [接口说明](backend-interface.md#二期线下活动库接口)。

## 开发规则

新增字段先判断是否是稳定关系。跨表引用、统计维度、权限边界和需要唯一性的内容应使用列或关系表；仅用于展示且结构变化频繁的内容才放入 JSONB。已发布迁移不可修改，必须追加新的 `V` 版本，并同步 OpenSpec、后端代码、字段字典和集成测试。

## 私人每日事项增量（Issue #63）

`server` Flyway V26 新增 personal_todos 与 personal_todo_commands。前者保存公司、本人、自然日、标题/备注、完成时间、版本、时间戳与软删除标记；后者以公司/本人/幂等键为主键保存请求哈希、原响应及24小时有效期。两表均通过 `(company_id, owner_id)` 复合外键约束归属；未删除事项有按公司/本人/日期/完成状态/创建时间/id 的部分索引。

删除会清除事项正文，但24小时幂等响应可能仍含原正文；过期回执在该用户后续写入时清理，不宣称物理立即擦除。未接入审计正文、AI、导出或组织面板。

V26 原为避开待合并 PR 的 V24/V25 编号选择。五个 PR 整合后，已发布 V26/V27 保持原样，原待发布的创始人互审、任务置顶、多标签迁移分别调整为 V28/V29/V30；不启用 out-of-order。已验证空库与历史基线向 V30 升级。代码回滚可暂保留新增表，不删除历史数据；若确需删表，先备份本人事项和回执并安排独立维护迁移。

2026-11-11 全分支整合（#82）协调三条未进入 main 的 V31：每日事项日期范围/颜色保留 V31，停用创始人互审调整为 V32，OSS 资源调整为 V33；已发布 V1–V30 正文不变。部署前停止旧写入并备份，按顺序升级，不启用 out-of-order 或自动 repair。已经独立运行任一分支 V31 的开发库须先核对 `flyway_schema_history` 的脚本和校验和，再从已验证备份制定升级方案，不能直接运行整合版或删除历史记录。V32 作废操作不自动撤销，禁止回退到仍创建互审的旧版本；OSS 数据迁移及恢复另见 [OSS 运维](oss-storage.md)。本轮实际验证以 [验证入口](backend-validation.md) 为准。

## Android必要移动推送

V34 在整合版 V31–V33 之后新增必要移动推送；本次合并沿用每日事项 V31、退休互审 V32、OSS V33，既有迁移正文及校验值保持不变。曾单独部署 OSS V31 的环境仍须按上述历史核对和备份流程安排升级，不能直接套用此序列。

| 表/索引 | 约束与用途 |
| --- | --- |
| `push_preferences` | user主键、公司/用户复合外键；总开关默认false，分类默认true；上海小时范围及起止不同；version乐观锁 |
| `push_devices` | SDK device_id唯一，一台设备仅绑定一个当前会话；session_hash外键ON DELETE CASCADE，binding随机lease，30天不续租清理 |
| `push_deliveries` | notification外键、设备外键ON DELETE CASCADE；通知/设备/lease唯一；状态PENDING/ACCEPTED/CANCELLED/FAILED，attempts<=5，task_version/expiry/next_attempt用于有效性与重试；不保存正文或密钥 |
| `push_deliveries_pending` | 仅待投递的next_attempt_at索引，worker行锁SKIP LOCKED |
| `push_reminder_deadlines` | DISPATCHED/RECEIVED任务deadline部分索引，1分钟阶段窗口 |

不补推历史通知。设备注销、改密会话级联删除；投递诊断非待发记录保留30天。回滚先关闭开关，保留表及已发布迁移，不删除迁移历史。

## 合同生命周期与非 CRM 后备审批（2026-12-11，Issue #130）

V62 为 `employee_contract_drafts` 增加 `status(DRAFT/PENDING_SIGNATURE/SIGNED/TERMINATED)`、名称/起止日期、`contract_id`、`generated_version`、DOCX/PDF/签署件附件、提交/签署/终止人员与时间、终止原因/生效日及生成失败诊断；`employee_contract_draft_versions` 同步快照名称/日期/状态。`employee_contracts` 增加 `status(SIGNED/TERMINATED)`、`signed_on` 与终止字段，新增仅覆盖 SIGNED 的到期索引；到期扫描与提醒列表只处理 SIGNED 合同。草稿生成件已纳入合同附件保护和存储清理排除。

V63 新增 `company_review_fallbacks(company_id, reviewer_id, version, updated_by, updated_at)`，并在 `review_requests` 增加可空 `fallback_reviewer_id` 复合外键及待审索引；审核模式仍为 `DIRECT_MANAGER`，后备来源单独记录。历史审批行不回填，无配置时保持原有待分派行为。

## 客户经营（V67，Issue #105）

`customer_reminder_state` 按 `(company_id,customer_id,category)` 保存公司共享的最近事件 `occurrence`、处理状态、版本、操作人和更新时间。客户和操作人均为公司复合外键，客户删除时级联清理。未出现或事件不同视为待处理、版本 0；同一事件每次操作递增版本，下一事件首次处理从 1 开始。历史操作写入 `audit_records`。不改正式跟进、账本或审批数据。

交接复用 V66 `customer_owners`、`customers.owner_id` 和客户版本，审计类型 `CUSTOMER_HANDOFF`，两类写操作均复用命令回执。发布前备份，先迁移再开放 Web。回退先撤入口与新 API，保留 V67 表和 Flyway 记录；回退代码不撤销已交接的归属，需要按审计与最新版本逐笔核对，不能批量覆盖后续修改。

## 客户派发与跟进审核（V66，Issue #105、#130）

[V66](../server/src/main/resources/db/migration/V66__crm_refinement_and_followup_approval.sql) 将 `STANDARD` 转 `NORMAL`，其余旧等级（含 `SILVER`）转 `VIP`；细分值不可逆，升级前备份。`users.job_title` 可空、最长 64 字。`customer_owners` 按公司、客户、员工唯一，位置 0–19，旧 `owner_id` 回填第 0 位，后续保持首位镜像。`active_customer_owners` 只取在职已改密者，`customer_read_grants` 联合原授权和负责人基础身份、正式跟进；不扩展资料编辑、参与记录或消费授权。`customer_share_windows.delegable` 存量归零并约束为假。

`review_requests` 新增 `CUSTOMER_FOLLOWUP`。待审附件由 `customer_progress_pending_attachments` 唯一预留；通过时同事务迁移至正式关联并写入 `customer_progress.review_request_id`（唯一）、`approved_by`、`approved_at`，历史和创始人直存可空。驳回、撤回释放预留。`customer_bound_files` 统一供文件清理和跨用途绑定检查使用。回退旧应用前须处理新增待审单，不得回删已发布迁移。
