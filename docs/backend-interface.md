# 后端接口文档

## 客户访问与审核分派

以下为 v4.0 工作区的接口，运行时路径见 [OpenAPI](openapi.json)。验收环境是否已升级，见[后端验证](backend-validation.md)。

- `GET /api/customers/discovery?search=名称`：员工只可搜索本人当前已分享的客户，创始人可搜索本公司客户，管理员调用返回 403；空搜索或超过 100 字返回 400 `INVALID_SEARCH`，不能借此查询全库。`GET /api/customers` 仍按当前有效授权过滤，创始人可见本公司全部客户，员工仅见已分享客户。
- `POST /api/customers/{id}/sharing`：创始人提交 `version,recipientId,resources,startsAt,reason`，可选 `endsAt`、`includeFuture`，时间须带时区。任一有效分享窗口内的员工自动成为对接员工，不再依赖 `collection:followup`，也不再区分“允许修改资料”权限；所有对接员工均可提交跟进和资料修改申请，由自动分派的创始人审核。`includeFuture` 默认 `false`：`collection:entries`、`collection:progress`、`collection:tasks`、`collection:memberHistory` 仅展开分享时已有的条目、跟进、关联任务和会员流水，字段始终读取最新值，会员摘要读取当前金额；设为 `true` 后后续新增内容也自动可见。旧窗口迁移保留后续可见。多个窗口按有效授权取并集；全量会员历史授权优先于旧快照截止时间。`POST /api/customers/{id}/sharing/{window}/revoke` 提交 `version,reason`，仅撤销指定来源，撤权后下一次读取或下载立即按剩余授权过滤。
- `POST /api/customers/{id}/access-requests` 提交 `resources,reason`，可选 `endsAt`，仅用于已分配员工申请本人尚未可见的字段（`field:*`）；未分配、已归档或跨公司客户返回 404，已可见字段返回 400 `ALREADY_AUTHORIZED`，已有待审申请返回 409 `ACCESS_PENDING`。纠错经 `POST .../change-requests` 提交 `changeType,expectedVersion,changes,reason`，支持 `PROFILE,ENTRY_CREATE,ENTRY_UPDATE`；所有已分享员工均可提交，仍受当前可见范围与版本校验，按本节客户分派规则审核。责任失效后仍可由在职创始人 `PUT .../review-founder`，传 `founderId,version,reason`。移交不改变创建人和归档权。上述分享、撤销、申请、移交均须 `Idempotency-Key`。
- `GET /api/customers/{id}/progress` 只返回当前可见的正式记录。可组合 `actorId`、`followUpType`、`from` 和 `to`，按提交时间倒序，历史记录没有提交时间时用创建时间。起止时间须带时区，含起点、不含终点。例：`?followUpType=PHONE&from=2026-12-01T00:00:00Z&to=2027-01-01T00:00:00Z`。无效方式、时间倒置或重复参数返回 400；无客户权限返回 404。
- `POST /api/customers/{id}/progress` 必填 `stage,note,followUpType` 与 `Idempotency-Key`。方式可选 `PHONE,WECHAT,VISIT,CALLBACK,OTHER`，仅 `OTHER` 接受非空 `followUpOther`。可传 `feedback,outcome,nextPlan,attachmentIds,nextFollowUpAt,banquetPeriodId`。创始人普通跟进返回 201；员工提审返回 202。只有对接员工能报告宴请，审核通过时原子核销指定有效期；冲突 409。`GET /api/customers/followup-plans` 仅返回本人计划。纯日期按上海 09:00 提醒；没有日期的较新正式记录结束本人旧计划。
- `GET /api/customers/{id}/tasks` 按基础任务权限或该客户有效的 `collection:tasks` 授权返回关联任务；分享关闭 `includeFuture` 时仅返回分享时已有关联任务，开启后包含后续新增任务。标签只按本公司唯一全名自动关联，绑定后改名不换客户；重名由创始人 `PUT .../task-labels/{label}` 明确绑定，传 `bound,version`。
- 基础资料模板 `GET /api/customers/imports/template` 的第八列是来源说明，不再导入 VIP 等级。`POST .../imports/preview` 和 `POST .../imports/{id}/confirm` 限创始人；预览同步归档原文件至私有 OSS（2h 预览 TTL，返回 `archiveAttachmentId`），确认须传 `skipInvalid` 和幂等键，成功后转为永久审计归档；创始人可通过 `GET /api/customers/imports/{id}/file` 下载原始表格。`GET /api/customers/export` 复用目录权限、未授权字段留空，并经 `GeneratedFiles` 持久化至私有 OSS 返回 `X-Generated-File-Id`。此模板不办理会员入账。

`GET /api/reviews/routing-incidents?cursor=0&limit=20` 仅向使用移动会话的本公司指定管理账号返回待配置摘要，不返回客户名称、申请内容、理由或联系方式。处理关系修复后重用原申请；重建审核步骤不表示批准，也不改变业务目标版本。

非 CRM 后备审批使用公司级配置，见[后备审核规则](#非-crm-后备审批2026-12-11issue-130)。

### 归档与“其他”说明

- 创始人归档本人创建的客户时可提交 `PUT /api/customers/{id}`，请求只带 `version` 和 `status=ARCHIVED`。归档后客户详情返回 `readOnly=true`，可按原权限查看历史。档案更新（含恢复启用）、跟进、补充条目和分享写入由服务端检查，归档客户返回 409 `CUSTOMER_ARCHIVED`。无读取权限时按原规则返回拒绝结果。
- 客户来源为 `OTHER` 时须在同次建档、编辑或导入中填 `sourceOther`，跟进方式为 `OTHER` 时须填 `followUpOther`，联系人决策角色为 `OTHER` 时须填 `decisionRoleOther`。说明去掉首尾空白后须为 1 至 100 字，空白不通过。跟进说明随 `details` 写入跟进和审核记录，联系人说明随联系人 JSON 保存。改选预设项后不保存对应旧说明。

## 移动任务管理与客户关联详情（#172）

- `GET /api/tasks/management?cursor=0&limit=50&search=关键词&filters={}&dates={}`：只读正式任务表。`cursor` 是非负偏移，`limit` 为 1–50；返回 `{items,total,nextCursor}`，条目复用 `TaskListItem` 安全投影。列表、总数和候选选项按同一公司及实时组织范围计算。个人置顶优先，其次按截止时间及 ID 排序；日历和原任务列表契约不变。
- `filters` 为 JSON 对象，键限任务名称、标签、参与人、完成情况，值为最多 100 个、每个最多 200 字的文本数组；同列任选、跨列同时满足，空字符串表示未设置。`dates` 的键限开始时间、截止时间、派发时间，值为 `YYYY-MM-DD`：开始日期包含当日及以后，截止日期包含当日及以前，派发日期为上海自然日。`search` 最多 200 字，匹配七列的展示内容，`%`、`_` 按字面查询。JSON、列名、日期或分页无效返回 400。
- `GET /api/tasks/management/options?column=标签`：返回 `{items:[文本]}`，列名限上述四个文本列，只返回授权任务的去重选项；不会读取正文。401/403 沿用会话及业务访问限制。
- `GET /api/customers/{id}/tasks/{task}`：每次重验客户访问、任务与有效客户标签的关联，以及原任务权限或该客户的 `collection:tasks` 授权；返回正式任务详情、历史和 `readOnly=true`。未关联、失权或跨公司统一 404。客户授权不扩大原任务写权限；该入口不提供评论、置顶、接收、反馈或验收操作。以上 GET 均不需要版本号或幂等键，本批没有数据库迁移。
- 移动表格只保存当前页；筛选回第一页，返回保留页码与筛选，置顶成功重读当前页。网络失败保留原页并可重试；鉴权失败、切号清除旧内容，迟到请求不得恢复。移动客户界面、筛选及分享选项移除跟进负责人，跟进记录真实提交人和有效授权派生的对接关系继续保留。

## OSS文件与公开素材

Issue #79 / OpenSpec `unified-oss-resource-storage`：上传文件正文统一写入私有OSS，历史bytea在迁移前兼容读取，附件ID不变。`POST /api/attachments`原multipart契约及10MB/AI用途限制不变，只有对象写入、读回哈希校验和READY元数据提交后返回成功；`GET /api/attachments/{id}`每次检查当前身份/公司/业务范围，禁止公开URL和共享缓存。503 `STORAGE_UNAVAILABLE`、502 `FILE_INTEGRITY_ERROR`、404 `FILE_NOT_FOUND`均保留统一错误及traceId，不返回供应商异常或凭据。

既有统计 CSV 导出、制度模板预填（`POST /api/procedures/{id}/template-files/{file}`）、客户基础资料导出（`GET /api/customers/export`）和入职前待签劳动合同打包（`POST /api/hr/contracts/prepare`）均先持久化至私有 OSS 再通过原接口返回二进制，并统一附带响应头 `X-Generated-File-Id`。`GET /api/generated-files/{id}` 仅允许同公司本人且来源仍授权/版本有效时下载；默认 24 小时过期，404 过期/不存在、403 越权、409 `SOURCE_CHANGED`。附件兼容入口也重验生成文件来源。生成不修改业务版本，重复生成可产生新文件，无幂等键要求。

新增公开只读 `GET /api/assets/manifest`（当前完整版本清单，ETag/304、无版本404）和 `GET /api/assets/{release}/{*path}`（已发布白名单静态文件，内容类型、哈希ETag及不可变缓存）。仅用于产品图片/SVG/纹理/字体/许可证，不接受任意OSS Key、Bucket或URL；非法/未发布/目录穿越路径拒绝，不授予业务文件访问权。原生启动必需资源保留安装副本，运行时客户端经统一资源加载器访问并校验/缓存。部署、历史迁移和回滚见 `docs/oss-storage.md`。

## 契约来源与通用约定

实现事实以 SpringDoc 运行时文档 `GET /api/openapi` 为准；提交到仓库的 `docs/openapi.json` 是同一份契约快照，本文件只解释调用规则。三者必须同步更新，客户端不得根据旧版本猜测字段。

`docs/openapi.json`包含每日事项等运行时契约；快照生成和专项测试均有提交/环境范围。最新已记录完整自动化及未验设备/外部依赖统一见 [验证入口](backend-validation.md)，不把旧批次失败或快照刷新等同当前验收结论。

根路径为 `/api`。除公开登录、健康检查、公开素材与接口说明外均需 `Authorization: Bearer <session-token>`。每个响应带 `X-Trace-Id`；错误体为 `{code,message,traceId}`。列表使用 `{items,total,nextCursor}`，`cursor` 为偏移量，`limit` 范围 1–100。时间使用 UTC ISO-8601，业务日期按 `Asia/Shanghai` 且周一为周首。

接口变化须同步运行时 SpringDoc、[OpenAPI 快照](openapi.json)、调用方和契约测试。移动端接入范围见[接口覆盖说明](../mobile/docs/api-surface-coverage.md)，实际验证见[后端验证](backend-validation.md)；Mock 不能替代服务端验收。

写请求只接受文档列出的字段。更新请求携带 `version`；创建请求可携带 `Idempotency-Key`。版本冲突返回 `409`，越权对象通常返回 `404`，明确的人员筛选越权返回 `403`。

每日事项与首页任务看板新增契约见 [personal-todos-interface.md](personal-todos-interface.md)（Issue #63）。事项仅本人可见，所有写请求必须有幂等键；该约束比下文通用创建规则更严格。二期客户/会员/权益、跟进附件与线下交付产品规则统一见 [产品需求文档](../方案.md#7-客户经营员工档案与合同)，接口契约见本文下方对应章节。

## 客户经营 `/api/customer-operations`

仅指定管理员的 Web 会话可用。`GET /api/customer-operations` 返回 `counts,wallet,team`，`wallet` 分别汇总各期的 `total`、`used` 和 `balance`。任一期缺某项金额，该项合计就留空，不把部分合计当成总额。`unverifiedPeriods` 为至少缺一项金额的期数。`GET /api/customer-operations/members` 支持 `search,offset,limit`，只按名称或会员编号查会员。每人显示最近已开始的一期；若都未开始，显示最近将开始的一期。

`GET /api/customer-operations/members/{customerId}/periods?offset=0&limit=10` 按开始日期倒序返回 `items,total`。每期提供会员编号、起止日、金额、`banquetUsed` 和 `banquetUsedAt`，不返回跟进正文或联系方式。`status` 按上海日期分为 `CURRENT`、`UPCOMING`、`EXPIRED`。非会员与跨公司 ID 均返回 404。旧的全客户钻取、交接和个人提醒处理接口不再提供。

`GET /api/customer-operations/members/{customerId}/redemptions?offset=0&limit=10` 按兑现日期倒序返回 `items,total`。每条含 `id,periodId,memberNo,redeemedOn,amount,orderNo`，其中 `amount` 为两位小数文本，`redeemedOn` 为上海业务日期。记录包括已归档的历史兑现和商城导入中实际扣减的订单。商城订单以确认入账日期和实际扣减金额为准，同一客户的同一订单号只显示一次。只读，分页、权限及 404 语义与会员期接口一致。

## Web 管理控制台 `/api/admin/console`

仅指定管理员的 Web 会话可用。`GET /employees` 支持 `search` 与 `departmentId` 服务端筛选，返回部门、组、直属上级、性别、身份证号录入标记和年龄；完整身份证号不会出现在目录响应。`GET /departments`、`GET /teams`、`GET /managers` 提供录入选项；上级限同部门在职团队长及以上。不再单独创建员工。合同批次确认时核对部门、组、直属上级、性别和身份证，归档成功后新账号首次登录须改密。`POST /employees/{id}/revisions` 携带 `version`、`reason`，支持资料、组织关系及身份证资料修改，身份证号不会写入审计明文。`GET /history` 分页返回管理员直接操作审计。Web 管理员的员工及公司事项修改直接生效并保留版本校验和审计；手机端与普通员工原有审核链保持不变。年龄依据身份证出生日期按 Asia/Shanghai 时区计算，无身份证号时使用既有 `users.age`。

## 商城会员订单导入

仅指定 Web 管理员可用。`GET /api/commerce/imports/member-orders/template` 下载《线上商城订单导出模板.xlsx》。`POST /api/commerce/imports/member-orders/preview` 用 multipart 字段 `file` 上传同版 XLSX，限 1 MiB、500 行。只接受单表“宇宙大爆炸和星球大战订单”，列顺序见[二十列规格](../openspec/changes/phase2-commerce-overview/specs/commerce-overview/spec.md)。含公式、外链、错误表头或失真编号返回 400，超限文件 413。

同一次预检可另传 `previousFile`，两份原表各自适用上述限制。响应增加 `comparison[]`，按订单编号对照，列出 `orderId,previousRows,currentRows,changedFields,status`。`ONLY_PREVIOUS`、`ONLY_CURRENT` 仅说明订单出现在哪一份文件，不代表退款或新入账。`CHANGED`、`UNCHANGED` 比较用户名称、到期日、已省金额、参与次数、会员备注及是否中奖、交易单号和商品至支付状态各列。行顺序和金额尾零不算变化，空金额与零不同。缺编号或疑似科学计数法的行标记 `UNCOMPARABLE`，不互相匹配。差异只列字段名，不回传旧表中的个人资料。

预检返回 `X-Import-State: PREVIEW_ONLY`，此步不入账。G 列表头必须是“是否中奖”，旧版“未中奖次数”表格须重新导出，不按次数推断中奖。`sourceRows` 统计非空行。`orders` 和 `decisions` 一一对应，`rows` 定位原表行。每条决定含 `orderId,action,message,winner,customerLabel,before,deducted,after`，金额为两位小数字符串，不适用时留空。客户名称脱敏，不返回联系方式或物流。

- D 会员备注去首尾空白后，精确匹配本公司有创建人的有效客户。B 用户名称和收货人不参与。未匹配或已过期跳过（`SKIP`），同名阻断（`ERROR`）。C 到期日包含上海当天。首次开通（`OPEN`）和过期续期（`RENEW`）从确认日生效，每期 10000 元并有一次宴请；有效期内只接收相同到期日的订单（`APPLY`），不能重置宴请或剩余额度。
- G 为“是”时扣除 P 订单金额，最多扣至零；“否”不扣。Q 实付应为 0，E 已省金额不计入余额。不处理退款或取消。H 订单编号按公司去重，保留前导零；同单多行只扣一次，已入账的相同订单标记 `DUPLICATE`。同编号客户、到期日、金额或中奖标识冲突时阻断整批。一个文件中按订单首次出现的顺序计算。
- `confirmable=true` 才能提交。`POST /api/commerce/imports/member-orders/confirm` 使用 multipart 字段 `file`（本次预检原文件）、`previewToken` 和请求头 `Idempotency-Key`。预检有错误、无有效订单，或文件、客户、日期、余额等已变时，不写入业务数据。预检失效及同键异内容返回 409；同键同内容重试返回原回执。成功将确认原表归档至私有 OSS，返回 `batchId,archiveAttachmentId,imported,opened,renewed,skipped,deducted`，分别表示批次、归档附件 ID、入账订单数、开通人数、续期人数、跳过订单组数和实际扣减总额；指定 Web 管理员可通过 `GET /api/commerce/imports/member-orders/batches/{batchId}/file` 下载批次原表。网络中断时用原文件、原预检值和原键重试。权限不足 403。

## 认证 `/auth`

公开注册及注册前部门查询已关闭。历史 `PENDING` 账号仅可访问本人、改密与退出，不可通过原成员审核或资料编辑启用。

| 方法 | 路径 | 用途与权限 | 请求 | 返回/错误 |
| --- | --- | --- | --- | --- |
| POST | `/auth/web-login` | 指定管理员创建 Web 会话；公开 | `account,password` | 令牌及用户信息；非指定账号不能进入管理后台 |
| POST | `/auth/login` | 创建移动端会话；公开 | `account,password` | token、过期时间和用户；401 凭据错误，429 限流 |
| GET | `/auth/me` | 当前用户；已登录 | 无 | 用户公开资料；401 会话失效 |
| POST | `/auth/password` | 首次或主动改密；本人 | `oldPassword,newPassword` | `reloginRequired`；401 原密码错误，400 密码策略 |
| POST | `/auth/logout` | 撤销当前会话；本人 | 无 | `{ok:true}`；401 会话失效 |

## 组织 `/organization`

2026-10-30（Issue #49，源码实现，未运行验收）：`GET /organization/people` 每项新增 `participatingTaskCount`、`activeTaskCount`、`todayLogStatus`、`summaryDate`。任务计数同时限制在当前请求人任务权限和该成员参与关系内，未结束任务排除 ACCEPTED/ARCHIVED/WITHDRAWN；日志状态为 SUBMITTED/MISSING/UNKNOWN，以服务端上海业务日及已提交记录计算，待确认账号 UNKNOWN，不返回他人草稿信息。前端字段缺失显示未知，不伪造0或缺交。

任务事件 `actor_name`、审核步骤 `reviewer_name`、审计 `actor_name` 为同公司 `users.name`。姓名缺失显示未知成员，不回退登录账号/内部ID。日志保留业务日期，但列表/卡片标题从work首个非空行生成最多48字符摘要，无正文显示工作日志，无新增存储字段。运行时OpenAPI模式已同步；`docs/openapi.json`快照留待统一验收时重新导出。

组织树和 `/people` 返回范围内数据。人员目录项增加可空 `employmentStartDate`（真实入职日期，YYYY-MM-DD），沿用原组织查询权限，无新增表或接口。移动端点击授权员工可展示入职日期及按上海业务日计算的工龄；缺失/未来日期不从注册时间推测。管理员策略、人员和组织单元的关键变更使用 `version`、`reason`，通过审核后生效。主要接口：`GET /organization`、`GET /organization/departments`、`GET /organization/people`、`GET /organization/review-policy`、`POST /organization/review-policy/revisions`、`POST /organization/users/{id}/revisions`、`POST /organization/{departments|teams}/revisions`、`GET /organization/audit`。（旧 `POST /organization/reviewer-application` 已随复核职责直配机制下线。）

- `GET /api/organization/task-audit`：仅ADMIN，taskId可选（最多100字）、cursor>=0、limit为1至100。返回items/total/nextCursor；条目包含审计原字段及actor_name/task_id。过滤任务直接事件、任务审核申请/决定及最终生效；数据库按公司过滤后计数分页。无权/未知taskId均空，非法分页400、非ADMIN403。无版本及幂等键，只读。

## 任务 `/tasks`

2026-10-30（Issue #49）：`GET /tasks/received-card` 仅返回当前用户本人参与的任务（包括本人派发且参与），包含全部生命周期状态，不再返回仅下属参与的授权范围任务。`items/total/nextCursor`使用相同过滤；每项增加`issuer_id`。导图卡片与完整列表共用该资源，管理任务表继续使用`GET /tasks`授权范围查询。

受控新版派发（#28，V40）：服务端 `TASK_PROPOSALS_ENABLED=true` 且 `POST /api/tasks` 同时携带 `Task-Dispatch-Policy: recipient-confirmation-v1` 和原幂等键时，允许本公司已确认在职人员发起；开关关闭或策略名不支持返回 409 `DISPATCH_POLICY_UNAVAILABLE`，无策略头使用既有规则。新只读 `/api/organization/task-proposal-people?search=&cursor=0&limit=30` 仅返回同公司有效成员标识、工作姓名和组织归属，不包含手机号、日志或任务计数。任务仍返回 `TASK_CREATE` 申请；`TASK_MANAGER` 为直属审批，`TASK_RECIPIENT` 为当前接收人本人确认。两者复用 `/reviews/{id}/decision` 和 `expectedVersion`；任一驳回须原因，全部必要确认后才原子建单并通知。旧申请不提升权限；新申请不支持通用 reroute 越过同意，关系失效时重新发起。App 验收包另加 `--dart-define=TASK_PROPOSALS_ENABLED=true`。停用开关后不再接收新策略请求，已产生的申请继续按固化的模式完成。此增量面向 App 的人工新建入口；AI 自动写入、任务转派、月历移动和查看他人面板不因申请权开放而放宽。

`GET /tasks` 使用显式授权投影，不返回主负责人或协作人；参与人使用无角色的 `participants` 集合，标签以本文“统一集成兼容约定”的 `labels` 集合及旧 `label` 兼容规则为准。流转事件在 `GET /tasks/{id}` 的 `events` 中返回。`POST /tasks` 提交创建审核，需 `title,participants,deadline`、可选 `startAt,labelId,labelIds,attachments,acceptanceChecklist` 和 `Idempotency-Key`；审核批准后才产生正式任务，同键重放返回同一审核申请。

**2026-11-05实现增量（部署与验证状态另见统一验证入口）**：复用Issue #53确认的可选只读 `phase`，任务管理在开始时间前展示完成情况，派发表单仍不显示或接收该字段。映射为 `DISPATCHED` 待接收、`RECEIVED` 进行中、`FEEDBACK` 待验收、`ACCEPTED` 已验收、`ARCHIVED` 已归档、`WITHDRAWN` 已撤回；`RETURNED`是事件，生效后phase为RECEIVED。缺失/未知显示“情况未知”，不从截止时间、备注或任一参与人反馈推断。另返回可空 `dispatchAt`，取同公司同任务最早真实DISPATCHED事件时间，旧数据缺失为null，不能拿created_at伪造派发时间。增量字段向后兼容，旧客户端可忽略，新客户端连接旧服务端时显示未知/未提供；列表授权范围、分页与审核政策不变，不暴露未过滤body/事件。任务状态只读，创建/修订伪造状态仍由服务端拒绝。验收见 [产品需求文档 A03](../方案.md#1022-任务管理与日志a01a06)。

`GET /api/tasks/calendar-summary?from=&to=&search=&participantId=&ownerId=&previewLimit=4` 为高密度月视图按上海业务日聚合摘要接口（最多 62 日），沿用与 `GET /tasks` 相同的组织范围与参与人授权，返回每日 `count`、`overflow` 及最多 10 条预览，避免万级任务场景全量下发明细。`GET /api/calendar/holidays?year=YYYY` 支持 `2007..2100`（越界 `400 INVALID_YEAR`），返回 `year,days(date/name/isOffDay),papers,status(FRESH/STALE/UNAVAILABLE),fetchedAt`，服务端内存缓存 24h 并限单源 3s/总预算 6s/256KiB。

`GET /tasks?date=YYYY-MM-DD&period=day|week|month` 使用上海自然日/周/月按任务区间相交筛选：`COALESCE(start_at,deadline) < 范围结束 && deadline >= 范围开始`，排除反向区间。移动端自行计算月历可见网格并发送成对带时区的 `from/to`；不得与 `date/period` 混用。`participantId` 为正式参与人参数，`ownerId` 是兼容别名，同时出现且不同返回400。

移动端新月历调用的正式目标形状为 `GET /tasks?from=<inclusive-ISO8601>&to=<exclusive-ISO8601>&ownerId=<optional-id>`；导图接收卡片使用 `GET /tasks/received-card?cursor&limit&search`，返回 `id/title/version/dispatchAt/phase` 和卡片所需的参与人、标签字段。`phase` 必须区分 `DISPATCHED/RECEIVED/ACCEPTED/ARCHIVED/WITHDRAWN`，服务端不得让客户端从缺失字段推导完成状态。

`POST /tasks/{id}/events` 请求至少包含当前 `version` 和 `type`。事件枚举及附加字段如下：

| type | 权限 | 必填附加字段 | 结果 |
| --- | --- | --- | --- |
| `RECEIVED` | 负责人 | 无 | 任务进入已接收 |
| `FEEDBACK` | 负责人/协作人 | `text` | 追加反馈 |
| `ACCEPTED` | 派发人/管理员 | 无 | 任务验收 |
| `TRANSFERRED` | 派发人/管理员 | `ownerId` | 更换负责人并重建主负责人关联 |
| `RESCHEDULED` | 派发人/管理员 | `deadline` | 更新截止时间，必须晚于当前时间 |
| `ARCHIVED` | 派发人/管理员 | 无 | 归档已验收任务 |
| `WITHDRAWN` | 派发人/管理员 | `text` | 撤回未验收任务 |

事件更新使用乐观锁；版本不匹配返回 `409 VERSION_CONFLICT`，字段缺失或时间格式错误返回 `400`。事件写入和任务更新在同一事务中完成。

`POST /tasks/{id}/revisions` 修改已发布任务并携带版本、理由和候选内容，批准后才生效；候选可调整参与人、唯一标签、开始/截止时间和说明。`POST /tasks/{id}/deletions` 带 `{version,reason}` 提交删除审核，批准后归档而非物理删除。两个操作均拒绝旧版本覆盖。

转派/改期继续走专用复核申请；`REASSIGNED`/`RESCHEDULED` 只在审核生效后写入时间线，不能通过事件接口直接写入。

`GET/POST /tasks/{taskId}/comments` 读取或新增任务公开评论。评论包含作者、昵称、头像标识、时间、正文与可选 `parentId`；有任务读取权限者可读，派发人、参与人或管理员可写。新增必须给 `Idempotency-Key`，评论不可编辑或删除，评论、审计与通知 outbox 同一事务写入。标签由 `GET/POST/PUT /task-labels` 管理，直接写入仅创始人可用，更新携带 `version`。

`PUT /tasks/{id}/pin`、`DELETE /tasks/{id}/pin` 为个人置顶：调用者须能读取该任务（范围外404），只影响本人 `GET /tasks` 排序（置顶优先、最近置顶在前，其后按截止时间），列表项增加 `pinned`/`pinnedAt`；不改变任务 version、不走审核、不写通知。每人最多10项（仅计仍可见任务），超出409 `PIN_LIMIT`；重复置顶返回原 `pinnedAt`，取消未置顶任务也返回成功。日历、导图公司任务卡和已接收任务卡不受置顶影响。

## 日志 `/logs`

`GET /logs` 只返回本人草稿或授权范围内已提交日志；下属列表、月状态与详情共享组织范围和真实祖先关系。`PUT /logs/draft` 保存每日唯一草稿，首次提交仅允许上海今天和此前两日。已提交正文由本人在原始24小时内 `PUT /logs/{id}/content` 直改。已删除日志修订、撤回和阅读登记三条旧 HTTP 路由（请求返回404 `NOT_FOUND`），历史待审LOG候选迁移为 `SUPERSEDED`，不能延迟覆盖正文；旧历史字段和版本保留。阅读登记不再提供写入口，统计不再使用待阅指标。

- `GET /api/logs/subordinates` 增加 `departmentId`、`search`，可与原 `ownerId/date/period/cursor/limit` 组合。search为最多100字的字面子串，匹配日志JSON内容、人员姓名或账号。原日志结构没有独立标题字段；不虚构标题搜索字段。部门取人员当前归属。
- 下属返回 `items/total/nextCursor` 并新增 `groups:[{department:{id,name},items:[...]}]`；groups只分组当前日志页，同一部门可能跨页。条目新增 `author:{id,name}`、`department:{id,name}`。total在权限与筛选之后计算。未知/越权部门均空结果；员工入口403；不返回他人草稿。
- 日志评论回复使用 `parentId`，客户端接受 HCJ 的 `parentCommentId` 并转换；读取保留 `id`、`authorName`、`parentCommentId`、`time` 和原始响应字段。日志评论发布没有幂等键，网络超时后客户端不得自动重放 POST；跨日志回复由服务端拒绝。任务评论接口仍未提供。

移动端日期范围列表同时支持 `from/to`；成员月状态使用 `GET /logs/subordinates/calendar?ownerId=<id>&month=YYYY-MM`，返回 `employmentStartDate` 和逐日 `SUBMITTED/MISSING/FUTURE/UNKNOWN`。首次提交后的直接正文修改使用 `PUT /logs/{id}/content`，请求 `{work,version,taskIds?}`，只能由本人在 `submitted_at + 24h` 前执行，必须保留首次提交时间并递增版本。

Issue #94：“今日任务”候选来自完整的本人参与任务，仅 `RECEIVED` 可新增勾选，不按日志日期筛选；服务端同样检查参与关系和生命周期，并锁定新增任务避免并发完成。已有且仍可读取的关联在完成后可以保留。草稿保存及正文修改将 `taskIds` 与正文、`log_tasks` 和版本历史同事务写入；修改时省略 `taskIds` 保留旧值，传空数组清空，非数组400，新关联不是未完成任务400、非参与人403、不可读取对象404。移动端正文下方使用主题奶油黄下拉框多选，展开显示同标签色胶囊，查看和历史版本显示关联；日志页右上角取消下属日志入口，既有成员日志读取接口和权限不变。复用已有表，无新增Flyway迁移。

本人及下属日志列表在指定起止时间时均发送成对的`from/to`，移除互斥的`date/period`。近三天为上海前天零点至明天零点的左闭右开区间；例如2026年11月6日发送`2026-11-03T16:00:00Z`至`2026-11-06T16:00:00Z`，不得将三天区间转换成前天的单日查询。提交后沿用既有日志列表失效刷新，不需要修改后端或重新提交已保存日志。

## 审核 `/reviews`

`GET /reviews` 和 `GET /reviews/{id}` 按申请人、当前审核权限和客户审核范围过滤。`POST /reviews/{id}/decision` 提交 `{approve,reason,expectedVersion}`，驳回必须写明理由。服务端复核审核人、申请状态和目标版本，禁止自审。并发决定只生效一次，其余返回 409。

客户申请提交时直接分派给创建人或正式接任人。无合资格责任人时，优先使用公司已配置的合格备用创始人，再按固定用户标识顺序选同公司其他合格创始人。当前审核人失效时在原申请自动改派。只有无可用创始人才暂留待分派。详情在原有审核字段外提供可选 customer_reviewer，包含 name、role（CREATOR、SUCCESSOR、FALLBACK）与 previous_name，供客户端展示当前审核人及变更。非客户业务使用直属审核及合格后备规则，创始人在自身业务权限内免审，任务参与人确认仍按任务规则执行。`POST /reviews/{id}/reroute` 供原申请人按当前关系重新路由，不能恢复已作废的申请。`POST /reviews/{id}/withdraw-customer` 仅允许申请人撤回本人待审客户申请，跟进撤回须带 `Idempotency-Key`。Web 管理会话不提供业务审批。

## 仪表盘、通知、分析和附件

仪表盘提供 `/dashboard`、`/dashboard/company`、`/dashboard/personal`、`/profiles/{id}` 和 `/private-notes`；私人备注始终仅本人可见。`PUT /profiles/me` 的移动端协议字段为 `introduction/phone/email/gender/age/avatarAttachmentId/version`，姓名、部门、职位、角色和状态只读。`gender` 选填，仅接受男/女，空文本或 null 清空，缺席保留；其他值返回 400 `INVALID_GENDER`（类型错误为 `INVALID_FIELD`）。历史非标准值通过资料接口显示为 null，数据库原值保留至本人修改，无数据库迁移。通知提供 `GET /notifications`、`POST /notifications/read-all`、`POST /notifications/{id}/read` 和支持 `Last-Event-ID` 的 `/notifications/stream`。分析提供 `/analytics`、`/analytics/details`、`/timeline` 和 `/analytics/export`；汇总、钻取与 CSV 必须共用 `groupBy/departmentId/teamId/ownerId`、日期窗口和权限范围。附件 `POST /attachments` 使用 multipart，单文件最大 10MB；`GET /attachments/{id}` 每次重新鉴权，不提供公开 URL。

`GET /api/attachments/{id}/preview` 复用附件读取、业务归属和撤权校验，返回应用内只读预览。`kind` 为 `IMAGE`、`PDF`、`WORD`、`SHEET`、`TEXT` 或 `FILE`：图片返回 data URL，PDF 最多渲染前 16 页，Word/Excel 返回有界结构，文本最多 30,000 字符；超出限制时 `truncated=true` 并给出提示。不支持或已加密的文件返回 `previewAvailable=false`，提示下载到本地。预览不改变附件内容，下载仍使用 `GET /api/attachments/{id}`。

通知读取沿用`cursor/limit/type`，新增可选`category`（任务/审批/评论/待阅提醒/截止提醒/审核结果）、`unreadOnly`（默认false）、`search`（最多200字，按中文通知标题及当前可读目标摘要搜索）。过滤在分页与计数之前执行，响应保留`items/total/nextCursor/unread`；末页`nextCursor=null`，`unread`为本人全量未读数，不受分类、搜索及已加载页数影响。每项新增`message_title/summary`：任务标题复用TaskAccess，日志摘要复用本人或已提交日志的组织/直属范围，审核摘要复用当前申请人/有效审核人范围；不可读目标仅显示通用不可用提示，不能因为收到消息而读取目标标题。客户端首屏30条，显式加载更多，移除逐消息详情HTTP补读；首页和个人页共用首屏及全量未读数。旧客户端仍可读取原字段；新客户端的历史筛选和摘要须先部署新版服务端。

业务安全限额（Redis 固定窗口，超限 `429 RATE_LIMITED` + `Retry-After` ≥1s，Redis 不可用 `503 LIMITER_UNAVAILABLE`）：登录 `/auth/login` 和 `/auth/web-login` 共享 150 次/60 秒（按 IP，另加同账号 5 次失败锁 10 分钟）、已认证通用接口 600 次/60 秒（按用户 ID）、AI 作业创建/重试 25 次/60 秒（按用户 ID）、长期记忆模型调用 25 次/60 秒（按用户 ID），详见 [产品需求文档 3.4 节](../方案.md#34-全局接口安全与频率限流规范)。客户端不再合成本地429拒绝其他业务操作；仅后台同步调度遵循真实429的Retry-After或默认60秒延后，不重放写入。消息页按会话和筛选条件缓存已加载分页，离页保留5分钟、重新进入先显示缓存；有订阅且在前台时每30秒静默核对，无订阅或后台暂停，相同请求合并。GET /notifications支持If-None-Match，实时授权及查询后按当前分页/摘要/未读数生成用户隔离的弱ETag；匹配304无响应体，Cache-Control: private, no-cache，Vary: Authorization。CORS允许If-None-Match并暴露ETag。客户端304复用缓存对象，普通失败不覆盖已有列表；显式重试失败显示操作错误，401/403丢弃旧内容。SSE只负责其他业务定向事件，首次连接先获取本人最新sequence跳过历史重放，后续按序号断线恢复，不驱动消息页重复失效。前台常规身份校验静默进行，身份/权限未变不替换会话，退出/切号/权限变化销毁缓存；缓存仅在内存，最末已加载历史页亦按条件GET重新验证。

## AI `/ai`

AI 协作工作台主入口为 `/api/ai/work-items*`（含创建/重试 25 次/分钟限流）、`/api/procedures*`（含 `POST /api/procedures/{id}/template-files/{file}` 返回 `X-Generated-File-Id`）与下方长期记忆/发展分析接口。早期 `/api/ai/jobs*`、`GET /api/ai/usage`、`GET /api/ai-maps` 与 `/api/ai-maps/edges` 已退役，保留 `/api/ai-maps/development`。

## Flutter 接口缺口（待完成）

任务评论/日志回复和 RETURNED 已接通客户端退回及通知映射；成果反馈增加最多5个attachments（仅本人上传同公司可用材料，复用任务读取授权）。`GET /organization/teams`返回当前组织树范围内团队目录。意见反馈已由用户取消，移动端入口/表单/Mock资源移除，旧深链返回帮助页；不新增feedback接口。阅读登记已停用，不新增阅读人员清单。

AI作业创建增加 `scope=SELF|AUTHORIZED`（默认AUTHORIZED），服务端权限仍是上限，SELF仅本人日志、参与/派发任务和本人重点，后台执行/重试保留范围。确认请求为 `{version,actionIndex,task}`，必须携带1–128位Idempotency-Key；作业行锁、当前来源及派发权限、版本检查、任务/审核创建和V23确认回执同事务。首次旧版本返回409 VERSION_CONFLICT，同键同规范化命令重放原结果，同键异内容409 IDEMPOTENCY_CONFLICT；重放仍重验当前及原行动来源。返回TASK_CREATE审核对象，客户端跳转审核结果，不能将申请ID当任务ID。上述源码均未编译、测试、启动或迁移；最终统一验收时重新生成运行时快照。

## 长期记忆与发展分析（2026-10-15 整合）

所有接口由服务端按当前用户、公司及个人/组织范围鉴权；来源版本、撤权与遗忘状态重新校验。具体字段和成功响应 schema 见运行时 `/api/openapi` 与 `docs/openapi.json`。

- `/api/ai-maps/development`：查询当前发展分析；`POST /api/ai-maps/development/jobs` 使用 `Idempotency-Key` 创建异步分析，返回 202；作业支持查询、重试、取消、证据和反馈。
- `/api/ai-memories`：授权记忆查询与新增；修订、确认使用版本校验，组织关键记忆走独立审核；删除创建遗忘作业，返回 202，并可查询清理状态。
- `/api/ai-memories/preferences/me`：仅本人读写目标和偏好；更新携带 version。
- `/api/ai-memories/knowledge-status`：授权知识索引状态；管理员可回填、重建索引及重试失败索引作业。
- 无 DeepSeek 配置或供应商异常返回受控错误，基础任务日报不依赖模型成功；分析内容是建议，不自动创建任务。

部署新增 V10/V11，旧实验库升级限制与验证见 `local-memory-integration.md`。

## 调用示例

```http
POST /api/tasks
Authorization: Bearer <token>
Idempotency-Key: task-20261009-001
Content-Type: application/json

{"title":"整理周报","deadline":"2026-10-10T09:00:00Z","ownerId":"user-id","body":{}}
```

```json
{"code":"VERSION_CONFLICT","message":"数据已被其他操作修改","traceId":"..."}
```

### 审核与通知业务展示（Issue #51）

GET /api/reviews/{id} 在现有审核读取权限校验之后追加 `display_references`：people、labels、departments、teams 分类下的 `{引用ID: 当前名称}`。只解析 before_value/candidate 内已有引用，查询必须限定 review_requests.company_id；缺失、已删除或跨公司引用不返回名称。该字段只供展示，不能提交为审核输入；原始快照、expected_version 及所有写入接口保持不变，无数据库迁移。名称反映读取时的当前名称，不能当作历史名称证据。

移动端将审核快照显示为中文业务字段；时间按 Asia/Shanghai 展示，附件显示数量；缺失引用显示“名称暂不可用”，不回退内部ID。创建申请无“当前生效v0”，通过/驳回/失效记录无待审生效提示。GET /notifications 的 type/object_id 保持现有契约：历史 TASK_DISPATCHED 与 TASK_ASSIGNED 均显示收到新任务并指向 tasks；TASK_EVENT/REVISED/REASSIGNED/RESCHEDULED/COMMENT、DEADLINE、DELIVERY_CHECKED 指向 tasks；LOG_SUBMITTED/UPDATED/COMMENT 指向 logs；REVIEW_PENDING/APPROVED/REJECTED 指向 reviews；AI_READY 指向既有作业结果页，AI_WORK_UPDATED 指向工作详情页。未知类型显示“工作通知”，缺失或不支持目标明确提示；目标详情仍执行既有服务端权限校验，不新增旧接口或绕过鉴权。标记已读的网络失败保留错误提示并允许打开合法详情，401/403仍阻断。

### 组织团队名称与操作反馈（Issue #52）
GET /organization/people沿用原组织数据范围，追加可空team_name，按teams.id及company_id联合关联；无团队或名称不存在时返回null。客户端将team_name/嵌套team.name归一化为teamName；统计筛选优先取当前授权组织树teams名称，不将team_id当显示名称。无需数据库迁移，旧客户端可忽略新增字段。任务和组织查询权限保持现有规则。



## 管理控制台参数补充（`/api/admin/console`）


| 方法与路径（前缀省略） | 契约 |
| --- | --- |
| GET /employees | search最多100字，支持departmentId，cursor>=0、limit 1..100；按公司/部门分页；增加组、直属上级、业务职位、性别及证件录入标记/派生年龄，不含完整证件号和哈希 |
| GET /departments | 本公司id/name目录，只读幂等 |
| POST /employees/{id}/revisions | name/departmentId/teamId/managerId/gender/idCardNumber/businessPosition/status可选，version/reason必填；status仅ACTIVE/DISABLED；管理员直接生效并留审计，返回APPLIED和新版本，不能改系统角色；无幂等键，外公司404、最终版本冲突409 |
| GET /priorities | 含撤下的本公司事项，cursor/limit分页，items/total/nextCursor，只读幂等 |
| POST /priorities/revisions | id更新时必填、version新建为0、title/text/pinned/archived/position/reason；标题最多200字，正文最多20000字，position为0..10000整数；管理员直接生效并审计，返回APPLIED和新版本；无幂等键，保留最多十条置顶/版本校验 |

以上契约v1，错误沿用code/message/traceId。首次改密复用 `/api/auth/password`，失权前端清空页面和会话。Web管理员修改员工和公司事项直接生效并审计；其他入口沿用原有审核规则。产品与输入校验规则见 [产品需求文档第 7 节](../方案.md#7-客户经营员工档案与合同)，Web 启动与部署见 [Web 连接与部署配置](remote-backend-connection.md)。

### 本人身份证与年龄（2026-11-18）
PUT /api/profiles/me 不接受 idCardNumber（400 ID_CARD_READ_ONLY）或 age（400 AGE_READ_ONLY）。证件号仅由管理员维护；年龄按北京时间从证件出生日期计算，无证件为 null。本人读取仅返回 hasIdCard/idCardMasked，其他人不返回证件信息，完整号码不进入响应或审计。

### Web 员工维护补充（Issue #101）

仅指定 Web 管理员可调用。员工开户须通过合同录入。合同录入中的 `employee` 可选填 businessPosition，值为NONE（默认）、GENERAL_MANAGER、DEPUTY_GENERAL_MANAGER；创建任职不授予管理员权限。姓名/手机号/身份证校验规则见 [产品需求文档第 7 节](../方案.md#7-客户经营员工档案与合同)。POST /employees/{id}/revisions允许businessPosition，仍必填version/reason并原子写入组织、身份、任职和审计。只修改姓名时不强制补录旧证件。已有手机号仍只读。

GET /employees与GET /managers增加business_position；目录增加manager_role/manager_business_position，已有manager_id/manager_name保持。部门经理或具有公司级任职的员工，可跨部门选择本公司在职创始人或总经理/分管副总；普通岗位仅同部门业务管理人员。候选列表不授予写入权限，服务端在保存时再次校验及检查循环。

重复返回409 ACCOUNT_EXISTS、PHONE_EXISTS、ID_CARD_EXISTS，多个预检查冲突为EMPLOYEE_FIELDS_EXIST；均保留code/message/traceId并增加fieldErrors（account/phone/idCardNumber到中文提示的映射），不得返回冲突人员信息或证件原文。并发唯一约束冲突同样映射字段。非法格式400 INVALID_NAME/INVALID_ACCOUNT/INVALID_PHONE/INVALID_PHONE_PREFIX/INVALID_ID_CARD/INVALID_ID_ADDRESS/IDENTITY_GENDER_MISMATCH/INVALID_BUSINESS_POSITION；非法上级400 INVALID_MANAGER。无幂等键，写请求不自动重试；重复与旧版本都不会产生成功审计。

## 合同录入与档案

组织树、列表和文件深链均打开统一档案。`GET /api/admin/console/employees/{employeeId}/archive` 返回脱敏 `employee`、`duties`、`dutiesVersion`、`files`，来源为 BASIC、ARCHIVE、INTAKE 或 DRAFT。签署原件经 `GET /api/hr/contracts/{id}/versions/{version}/original` 鉴权下载，草稿编辑继续 PUT 原 draft 接口并携带 version。仅已改密在职管理员可读，跨公司不可见。

合同导入先在本机隔离解析 JVM 中提取 PDF/DOCX 文本；扫描页与图片走 OCR，并保留页码或区域定位。随后仅对文档内容做合同分类，由模型返回带原文引用的结构化字段；服务端逐项校验引用与值，低置信度、缺少原文依据或格式无效的字段留空并提示。模型结果只用于预填，管理员核对后提交，批次上传不会自动创建员工。签署日期预填自原件的签署信息，月薪预填自原件约定的金额。管理员可对照原件改填。

合同录入基址 `/api/admin/console/contracts/intake`，仅限指定管理员本人使用 Web 会话，未登录 401、无权 403、不可见或过期 404。`POST` multipart `files[]` 非幂等，1–20 份、单份 10 MiB、整批 50 MiB；PNG/JPEG/WebP/PDF/DOCX 分别识别，旧 `.doc` 415，超限 413，危险文档 422。202 返回队列；`GET /{batchId}/events` 订阅进度，断线用 `GET /{batchId}` 回读 `files,validItems,ignoredItems,failedItems`。解析失败不写员工。`POST /{batchId}/commit` 必传 `Idempotency-Key` 和 `items[]`，每项含 `itemId,version,contractTitle,startsOn,endsOn,signedConfirmed,matchAction`，可选 `duties,dutiesVersion,signedOn,monthlySalary`；人工补录另传 `manualReason,identityConfirmed`，创始人任职证明另传 `proofType=FOUNDER_APPOINTMENT`。签署日期和月薪省略时沿用识别值。无法识别签署日期时须人工补填。日期未提供或格式无效分别返回 `SIGNED_DATE_NOT_FOUND`、`SIGNED_DATE_INVALID`。显式提交空月薪表示不更新员工薪资。逐份核对后传布尔值 `signedConfirmed=true`。CREATE_NEW 传 `employee`（账号、初始密码、姓名、手机、性别、证件号、部门、组、直属上级和岗位信息）；ATTACH_EXISTING 须明确提交 `employeeId,employeeVersion`。提交前先检查原件是否已归档、成为待签稿或属于未签模板，命中返回 400 `DUPLICATE_ORIGINAL`，即使选择 CREATE_NEW 也不创建员工。新建员工还需按手机号、身份证号、账号和同名分别返回 409 `PHONE_MATCHED`、`ID_CARD_MATCHED`、`ACCOUNT_TAKEN`、`SAME_NAME_ONLY`（确认不是同一人后传 `identityConfirmed=true` 可继续）；关联或新建命中停用员工返回 409 `EMPLOYEE_INACTIVE`，证明类型与角色不符返回 409 `PROOF_ROLE_MISMATCH`。文件通过安全校验、签署日期合法、合同起止合法、原件未重复、员工有效或新员工必填资料/组织/账号/不少于 12 位初始密码完整、可选月薪合法时整批原子归档并返回员工/合同 ID；任一校验、版本或唯一性失败返回 400/409，整体回滚且不残留员工、合同或附件占用。批次 24 小时过期。

待签稿只使用管理员核对的字段，不代填示例工资和期限。待签文件不能充当签署原件，具体字段见下方员工合同生命周期。

合同录入 `GET /api/admin/console/contracts/intake` 只读幂等、无参数和版本，401/403 同上。按创建时间倒序返回本公司当前管理员本人最近 20 个未过期的排队、解析中或待审核批次摘要（批次 ID、状态、创建时间、首文件名及计数），禁止缓存。继续审核回读服务端结果，不保留未提交的修改及勾选。

`GET /api/admin/console/employees/{employeeId}/archive` 的 `employee.job_title` 与名册一致。编辑表单沿用该值，提交时使用 `jobTitle`。接口只返回脱敏证件号和录入状态。

`GET /api/admin/console/contracts/intake/{batchId}/items/{itemId}/original` 供批次发起人在有效期内下载原件。识别失败或被忽略的文件可以在 `EMPTY` 或 `REVIEW_READY` 批次内人工补录，须提交 `manualReason`（1–300 字）、`identityConfirmed=true` 和完整业务字段。创始人另传 `proofType=FOUNDER_APPOINTMENT`，核对身份后不设直属上级。其他人员默认 `EMPLOYMENT_CONTRACT`，角色不能通过 `employee.role` 指定。

## 人事与合同版本
`/api/hr` 保留。GET `/me`、`/employees?cursor=0&limit=100`、`/contracts?cursor=0&limit=20&employeeId=`（employeeId 可选、≤128字，计数和列表同步按该员工过滤；不传保持全公司分页）、`/contracts/{id}`、`/contracts/{id}/history`、`/reminders`，以及合同、职责写入和 POST `/reminders/run` 均要求使用 `/api/auth/web-login` 签发的 Web 会话。仅同公司在职、已改密且账号匹配 `WEB_ADMIN_ACCOUNT` 的 `ADMIN` 可用；未配置时回退到 `ADMIN_ACCOUNT`。人事权限由指定管理账号决定，不按旧授权表放行。

`GET /api/hr/employees` 返回可空的 `salary`（两位小数文本）与 `salary_version`。`PUT /api/hr/employees/{id}/salary` 仅有效管理账号可用，提交 `monthlySalary,version`；金额限 0–999999999.99 元且最多两位小数，非法返回 400 `INVALID_SALARY`；`version=0` 首次录入，后续递增，旧版本返回 409。合同归档、修订或导入提交有效 `monthlySalary` 时同步员工薪资，金额未变化不新增版本；修订省略月薪时保留原值。`GET /api/hr/contracts/{id}` 在合同有月薪时返回 `monthlySalary`。

已有员工的签署件：`POST /api/admin/console/employees/{employeeId}/signed-originals`，multipart 字段 `file`，单文件不超过 10 MiB，支持 PDF、PNG、JPEG、WebP 和 DOCX。PDF 直接用原件预览，其他格式先生成独立 PDF，系统绑定同一员工的原件和预览件，客户端只提交原件 ID。转换环境不可用或繁忙返回 503，原合同不变。成功返回 `id,filename,size,hash`，不自动归档。传 `prefill=true` 时追加 `suggestedFields`，包含能够从签署件确认的 `signedOn` 和 `monthlySalary`。识别不到的字段留空，管理员核对后可编辑。每次上传生成新 ID，无幂等键；格式不支持 415、解析失败 422。仅供指定管理员核对后使用，不代表系统已鉴定签名真实性。

`POST /api/hr/contracts` 新建、`PUT /api/hr/contracts/{id}` 换版。必填 `employeeId,title,startsOn,endsOn,signedOn,signedConfirmed,attachmentId,version`，可选 `monthlySalary`（数值月薪同步员工薪资）。`attachmentId` 取本人专用上传结果，`signedConfirmed` 必须为布尔值 `true`。签署日不得晚于上海今天或合同截止日，换版不能早于上一版签署日。员工归属不可改。同公司旧原件或已生成待签稿换名重传仍返回 400 `DUPLICATE_ORIGINAL`。读回失败不切换版本。

`GET /api/hr/contracts/{id}/versions/{version}/original` 下载对应原件，`?preview=true` 在线查看 PDF；`GET .../versions/{version}/pdf` 下载同版 PDF。历史缺件返回 404；历史列表以 `originalState` 标识 AVAILABLE、MISSING、LEGACY_TEXT 或 SHARED_ORIGINAL，`hasPdf` 表示是否有关联 PDF。每次读取前后复验权限，禁止缓存。Flyway V70 按历史快照的附件 ID 关联同公司原件，缺失时不拿当前文件代替。回滚旧服务前先停止合同写入，保留历史引用和私有对象，避免旧清理任务误删。

新建 version=0，更新须传当前版本。日期 YYYY-MM-DD；可省略 `recipients`，旧客户端只兼容单元素数组 `[当前管理账号ID]`，其他值 400。职责写入 duties/version。401 认证、403 无权、404 对象不可见/不存在、400 输入错误、409 版本冲突。附件沿用 `/api/attachments/{id}`，合同权限优先于原上传者权限。

初始未签草稿：`GET /api/hr/employees` 返回可空的 `contract_draft_version`、`contract_draft_status`、`contract_draft_title`、`contract_draft_starts_on` 和 `contract_draft_ends_on`。有效管理员通过 `GET /api/hr/employees/{id}/contract-draft` 获取 `employee_id/status/version/template_version/fields` 及期限、签署日期、归档引用。`PUT` 传 `{version,fields}`，可同时提交 `title,startsOn,endsOn`，仅在DRAFT状态修改提供的字段（`employer/employee/term/work/hours/pay/benefits/protection/termination/additional`，每项最多4000字，拒绝非法控制字符）；同版同值不产生新版本，旧版409，待签和已签不可覆盖。已有归档不因V58补建草稿。

Web 合同管理中，「待签署」对应 `DRAFT`，预览后经管理员确认，按保存返回的版本调用 `/submit`。独立制稿只下载文件，不产生草稿记录。「待归档」只选择已有 `PENDING_SIGNATURE`，回读员工和版本、显示只读合同信息，通过 `signed-originals?prefill=true` 上传新签署件。核对预填值后调用 `/sign`，可提交 `monthlySalary` 同步员工薪资。此流程不自动启用员工；新员工入职仍走签署材料核对入口。

员工目录返回数组，cursor为偏移、limit为1至100；合同列表返回items/total。合同详情返回数据库snake_case字段及历史recipients数组，历史返回version/snapshot/changed_by/changed_at。每次修订保留不可修改快照；换版必须提供新签署件。`GET /api/hr/reminders` 实时返回本公司已到期及 60 天内到期的当前已签合同，按截止日排序，每份合同一条，无分页。响应中的 `id` 和 `object_id` 均为合同 ID，`created_at` 为合同创建时间，`version` 为当前版本。`level` 为 `EXPIRED`（已到期）、`URGENT`（0 至 30 天）或 `SOON`（31 至 60 天），`days` 为 30 或 60 天档位，`remainingDays` 最小为 0。`POST /api/hr/reminders/run` 仅处理本公司上海当天距到期 60 天与 30 天两个节点，按合同版本、节点和接收人去重，不补发错过的历史节点，不生成 7 天或到期当天提醒；扫描后立即投递站内通知，`queued` 为本次新入队数量。合同提醒列表可直接读取，无需先扫描。写接口不自动重试。

首次入职仍须按 §7.9 归档有效签署材料，完成后账号直接为 `ACTIVE`，不经过待确认状态。已入职员工在资料编辑中可由管理员停用或恢复启用；`DISABLED → ACTIVE` 不重复检查合同归档或合同有效期。权限、公司范围、版本、原因、组织合法性及唯一管理员校验不变，已撤销的旧会话不会随恢复而复活，员工须重新登录。历史待确认账号仍不能通过普通资料编辑绕过首次入职。

`GET /api/hr/contracts` 支持 `search`（员工姓名或合同标题）和 `filter`（ACTIVE、EXPIRING、EXPIRED、TERMINATED、HISTORY）。EXPIRING 含今天至未来 60 天。每条合同返回 `remainingDays` 与 `expiryLevel`（`URGENT` 为 30 天内，`SOON` 为 60 天内，另有 `ACTIVE`、`NOT_STARTED`、`EXPIRED`、`PENDING`、`TERMINATED`）。HISTORY 仅返回有至少两个同公司、原件就绪且非空的版本的合同，不按版本号推断。历史接口保留缺件标记供审计，阅读器不列出缺件版本。`POST /api/hr/contracts/{id}/terminate` 提交 `version,reason,effectiveOn`。有效终止日期须在合同期内且不晚于今天。终止保留历史，并与停用账号、撤销已有会话同事务提交。初始合同终止入口的停用行为相同。旧版本返回 409，停用最后一个管理员返回 400 `LAST_ADMIN`。

`POST /api/hr/contracts/{id}/renew` 限有效指定 Web 管理员续签本公司合同。请求字段同修订，必填 `employeeId,title,startsOn,endsOn,signedOn,signedConfirmed,attachmentId,version`，可选 `monthlySalary`。必须上传新签署件，续签截止日须晚于原截止日。返回当前合同及递增后的版本，旧版本和原件继续可读。失权 403，不可见 404，参数或原件不合法 400，版本已变化或已终止 409。无独立幂等键，重复提交旧版本返回 409。修订或续签使旧提醒失效，后续扫描按新截止日生成提醒。提交月薪时同步员工档案，留空保留员工当前月薪。

## 员工合同生命周期（#130）

指定 Web 管理员可通过 `POST /api/hr/contracts/template` 上传企业模板：multipart `file` 为不超过 10 MiB 的 DOCX，`sourceNote` 可选，最多 500 字。返回 `id,attachmentId,templateVersion,sourceNote`。无前置版本或幂等键，即使文件内容相同也会新增历史和审计记录，网络中断后应先核对当前模板；格式或说明错误 400，失权 403，超限 413，存储不可用 503。

入职前可用 `GET /api/hr/contracts/template` 下载当前生效劳动合同 DOCX（优先返回本公司上传至私有 OSS 的确认版正式模板，未上传时回退通用示范文本），响应头 `X-Template-Version` 标明版本（企业模板为 `custom-<sha256前12位>`，回退示范文本为 `general-pds-2020-b5de5d49`）。`POST /api/hr/contracts/prepare` 提交 `title,startsOn,endsOn,fields`，`fields` 必填 `employer,employee,term,work,hours,pay,benefits,protection,termination`，可选 `additional`。返回同一份待签信息的 DOCX/PDF 压缩包，同时持久化至私有 OSS（默认 24h）并返回响应头 `X-Template-Version` 与 `X-Generated-File-Id`。此操作不创建员工。回退示范来源：平顶山市人社局《劳动合同（通用）》`https://rsj.pds.gov.cn/contents/66103/753807.html`。

在既有未签草稿接口上增加状态推进；全部接口仅限同公司配置管理账号，401/403/404/409 语义沿用 `/api/hr`。

- `POST /api/hr/employees/{employee}/contract-draft/submit`：`{version}`。要求名称、起止日期及九项必填条款完整；锁定当前内容版本并生成同版 DOCX/PDF。成功返回 `status=PENDING_SIGNATURE`、`generated_version`、`docx_attachment_id`、`pdf_attachment_id` 和递增后的 `version`。同版本重放返回当前状态；旧版本 409；条款不完整 400 `CONTRACT_INCOMPLETE`；渲染/存储失败 502 `CONTRACT_GENERATION_FAILED`，状态保持 DRAFT 并记录 `generation_attempts`/`last_generation_error`，可用同版本重试。
- `POST .../contract-draft/sign`：`{version,signedOn,signedConfirmed:true,attachmentId}`。仅限 `PENDING_SIGNATURE`，必须另传本人签署件，不再使用生成的 PDF 代替。成功返回 `SIGNED`、`contract_id` 和递增版本；状态或版本不符返回 409。
- `POST .../contract-draft/terminate`：`{version,reason,effectiveOn?}`。仅 SIGNED；reason 必填≤500 字；更新归档为 TERMINATED 并停止后续到期提醒，历史归档与文件保留。
- `GET .../contract-draft` 增加 `status/title/starts_on/ends_on/generated_version/docx_attachment_id/pdf_attachment_id/contract_id/signed_at/terminated_at/termination_reason/termination_effective_on/generation_attempts/last_generation_error`；`PUT` 可同时更新 `fields/title/startsOn/endsOn`，已锁定返回 409 `CONTRACT_LOCKED`。
- 生成文件为私有合同附件，下载沿用 `/api/attachments/{id}` 并实时校验管理账号；不产生公开 URL。

## 非 CRM 后备审批（2026-12-11，Issue #130）

- `GET /api/reviews/fallback-reviewer`：仅使用移动会话的 ADMIN，返回 `reviewerId/reviewerName/version/candidates`；`candidates` 为同公司在职、已改密且具备管理资格人员。
- `PUT /api/reviews/fallback-reviewer`：`{reviewerId,version,reason}`；仅使用移动会话的 ADMIN 可操作。`reviewerId` 空串清空；version/reason 必填，旧版本 409；直接生效并写 `REVIEW_FALLBACK_UPDATED` 审计，同事务重路由待分派申请。
- `GET /api/reviews/{id}/reviewer-candidates`：待分派 DIRECT_MANAGER 申请可由申请人或 ADMIN 读取候选，排除申请人本人。
- `POST /api/reviews/{id}/reviewer`：`{reviewerId,expectedVersion}`；申请人仅限尚未分配时指派，ADMIN 可替换；自审 403 `SELF_REVIEW`，无资格 400 `INVALID_REVIEWER`，非 DIRECT_MANAGER 409 `REVIEWER_SELECTION_UNSUPPORTED`；写入显式步骤、通知并审计。
- 路由优先级：有效直属上级优先；无直属时使用公司后备审核人；仍无合格人员则保持 PENDING 并在 `/api/reviews/routing-incidents` 记录配置异常。
