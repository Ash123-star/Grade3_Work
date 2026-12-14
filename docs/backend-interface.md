> 当前审核规则：创始人权限内除 MEMBERSHIP/OFFLINE_DELIVERY 外的新操作免审，MEMBERSHIP 继续管理员确认；二期 OFFLINE_DELIVERY 按本文线下业务章节执行独立审批，创始人不得免审或自审。非CRM申请优先当前有效直属上级，缺失时仅可采用有效管理员显式配置的有业务资格后备，其他人员不可自行代审。V32 作废旧 FOUNDER_PEER 待审及待审步骤并留审计/通知，必须重新提交，禁止 reroute 恢复或更换审核人；已决历史保留。下文 V28 互审描述仅为历史，当前通用规格见 openspec/changes/multi-founder-review/specs/multi-founder-review/spec.md。

# 后端接口文档

## 客户访问与审核分派

`GET /api/customers/discovery` 是同公司有效员工的名称目录，仅投影 `id` 和 `name`；不更改正常 `/customers` 的可见客户。客户下的 `service-team` 由创始人查询和按独立团队版本保存，`sharing` 新增带生效时间、可选结束时间和资源范围的授权，旧 `grants` 契约保留。`access-requests` 仅申请读取，不授予写入或消费能力；新增命令使用 `Idempotency-Key`。审批按服务团队与当前权限单级分派，版本冲突须重新核对。

`GET /api/reviews/routing-incidents?cursor=0&limit=20` 仅向配置的本公司有效 Web 管理账号返回待配置摘要，不返回客户名称、申请内容、理由或联系方式。处理关系修复后重用原申请；重建审核步骤不表示批准，也不改变业务目标版本。

有效管理员可 `GET/PUT /api/admin/employees/{applicant}/review-fallback`。GET 未配置返回 `{reviewerId:"",version:0}`；PUT 提交 `{reviewerId,version,reason}`，空编号取消后备，旧版本409，跨公司404、自审/无业务管理资格400、非有效管理员403。只在有效直属审核人缺失时采用显式后备，不改变客户服务团队、成员确认、交付专门审批或任务参与者确认；不会赋予候选人原本没有的业务写权限。配置变更同事务恢复原待分派申请，不自动批准。业务职位与系统角色分开：普通 ADMIN 身份本身不提供后备审核资格。

客户参与登记沿用 `POST /api/customers/{customer}/participations`，必填 `Idempotency-Key`，body 为 `{participation,debit?}`。participation 含 kind/title/businessDate/ownerId/participants、可选 activityId、location（≤500字）、outcome（≤4000字）、attachmentIds（最多5份本人未占用的私有上传）。地点/结果/附件与可选扣款同事务保存；无效文件或不足余额不留下半条记录。附件回读必须仍有客户服务范围；普通员工另须为负责人或参与者，上传者不能绕过撤权，其他业务不得重用、清理不得误删。`GET /offline-deliveries/{id}` 返回这些字段和受保护附件元数据。

普通员工修改参与正文使用现有客户 `POST /api/customers/{customer}/change-requests`：`{changeType:"PARTICIPATION_UPDATE",deliveryId,expectedVersion,reason,changes}`，Idempotency-Key 必填，成功202，客户为审核目标、expectedVersion为参与记录版本。只允许当前有服务范围且本人参与的记录，changes 仅含 kind/title/businessDate/ownerId/participants/location/outcome，附件关联保持不变；禁止更改类型或已绑定活动的名称/日期。按客户服务团队单级审核，批准前原值不变；自审403、失权403、旧版本409，修改事实不会重复扣款。

## OSS文件与公开素材

Issue #79 / OpenSpec `unified-oss-resource-storage`：上传文件正文统一写入私有OSS，历史bytea在迁移前兼容读取，附件ID不变。`POST /api/attachments`原multipart契约及10MB/AI用途限制不变，只有对象写入、读回哈希校验和READY元数据提交后返回成功；`GET /api/attachments/{id}`每次检查当前身份/公司/业务范围，禁止公开URL和共享缓存。503 `STORAGE_UNAVAILABLE`、502 `FILE_INTEGRITY_ERROR`、404 `FILE_NOT_FOUND`均保留统一错误及traceId，不返回供应商异常或凭据。

既有统计CSV导出和模板预填文件先持久化OSS再通过原接口返回，CSV额外响应头 `X-Generated-File-Id`。新增 `GET /api/generated-files/{id}`仅允许同公司本人且来源仍授权/版本有效时下载；默认24小时过期，404过期/不存在、403越权、409 `SOURCE_CHANGED`。附件兼容入口也重验生成文件来源。生成不修改业务版本，重复生成可产生新文件，无幂等键要求。

新增公开只读 `GET /api/assets/manifest`（当前完整版本清单，ETag/304、无版本404）和 `GET /api/assets/{release}/{*path}`（已发布白名单静态文件，内容类型、哈希ETag及不可变缓存）。仅用于产品图片/SVG/纹理/字体/许可证，不接受任意OSS Key、Bucket或URL；非法/未发布/目录穿越路径拒绝，不授予业务文件访问权。原生启动必需资源保留安装副本，运行时客户端经统一资源加载器访问并校验/缓存。部署、历史迁移和回滚见 `docs/oss-storage.md`。

## 契约来源与通用约定

实现事实以 SpringDoc 运行时文档 `GET /api/openapi` 为准；提交到仓库的 `docs/openapi.json` 是同一份契约快照，本文件只解释调用规则。三者必须同步更新，客户端不得根据旧版本猜测字段。

`docs/openapi.json`包含每日事项等运行时契约；快照生成和专项测试均有提交/环境范围。最新已记录完整自动化及未验设备/外部依赖统一见 [验证入口](backend-validation.md)，不把旧批次失败或快照刷新等同当前验收结论。

根路径为 `/api`。除公开登录、注册和健康检查外均需 `Authorization: Bearer <session-token>`。每个响应带 `X-Trace-Id`；错误体为 `{code,message,traceId}`。列表使用 `{items,total,nextCursor}`，`cursor` 为偏移量，`limit` 范围 1–100。时间使用 UTC ISO-8601，业务日期按 `Asia/Shanghai` 且周一为周首。

[移动端补充快照](mobile-openapi-contract.yaml)保存历史补充契约，不覆盖Controller/运行时SpringDoc，也不独立维护完成度。其旧IMPLEMENTED_UNVERIFIED标签与“尚未编译/迁移”的结论已过期；状态统一见 [接口接入与待验收](backend-interface-gaps.md) 及验证入口。接口变化须同步运行时SpringDoc、OpenAPI、调用方和契约测试。

移动端与服务端的逐项缺口、当前实现状态和后端接手验收要求见 [`docs/backend-interface-gaps.md`](backend-interface-gaps.md)。其中“缺失/不匹配”只表示协议或运行端点尚未兑现，不表示移动端 Mock 已替代服务端业务。

写请求只接受文档列出的字段。更新请求携带 `version`；创建请求可携带 `Idempotency-Key`。版本冲突返回 `409`，越权对象通常返回 `404`，明确的人员筛选越权返回 `403`。

每日事项与首页任务看板新增契约见 [personal-todos-interface.md](personal-todos-interface.md)（Issue #63）。事项仅本人可见，所有写请求必须有幂等键；该约束比下文通用创建规则更严格。二期客户/会员/权益、跟进附件与线下交付产品规则统一见 [产品需求文档](../方案.md#7-二期核心业务需求专属-crm商城订单导入导出线下交付与人事合同)，接口契约见本文下方对应章节。

## 客户经营 `/api/customer-operations`（#105）

仅本公司在职、已改密 ADMIN，服务端复核当前身份；无会话 401，失权 403。GET 无命令键，POST 必须带 `Idempotency-Key`，同人同命令同键同参重放；非法输入 400、客户不可见 404、同键异参或状态冲突 409。失败不部分生效。

- `GET /api/customer-operations`：`counts`、`wallet`（上海日期 `today`，CNY 十进制字符串 `total/used/balance`，按实付、期初已用与扣减减冲正、账面差额）、`team`（未归档客户，按每位负责人统计总数、近 30 日覆盖数、近期到期和逾期）、`trend`（14 行，`added/vip` 为近 14 日新建及其中当前 VIP，前 7 行 `due` 为从今天起每日到期数）。
- `GET /customers`：必填 `filter`，可选 `search` 客户名子串至多 100 字、`offset` 从 0 起、`limit` 1 至 100 默认 10，返回 `total/items`。统计明细用 `ALL/NEW`（全部/本月新增）、`VIP/NORMAL`、`INDIVIDUAL/ENTERPRISE`、`LEDGER`（有金额账户）、`LEAD/PROSPECT/ACTIVE_CUSTOMER/AT_RISK/ARCHIVED`。仅未归档：`OWNER` 另传 `owner`；`DUE/LATE` 当日至第六天/已过期；`SILENT15/SILENT30` 自最后跟进或建档超过 15/30 天；`BIRTHS` 七日内个人生日，闰日平年取 2 月 28 日。统计不因处理而扣减。
- 提醒列表同上，`FOLLOW` 取最近正式跟进的逾期及七日内预约，`QUIET` 同 SILENT15，`BIRTHDAY` 同 BIRTHS，可传 `handled=true` 看已处理，默认待处理。`POST /reminder` 提交 `id,category,occurrence,version,handled`，事件与版本取列表的 `occurrence,revision`，返回 `handled,version`。按预约跟进 ID、沉默起点或生日日期隔离事件；仅标记或恢复，不对外发消息。
- `GET /handoff` 返回合资格接收人 `people` 和最近 20 批 `history`。`POST /handoff` 提交 `source,recipient,reason,customers:[{id,version}]`，返回批次 `id,amount`。原负责人可已停用，接收人必须为不同的已改密在职成员，原因 1 至 200 字，1 至 500 个不重复未归档客户。按 ID 顺序锁定、替换原负责人并去重、保留其他人、同步首位和递增版本，独立授权及审核关系不变。

## Web 管理控制台 `/api/admin/console`

仅当前 ACTIVE 管理员可用。`GET /employees` 支持 `search` 与 `departmentId` 服务端筛选，返回部门、组、直属上级、性别、身份证号录入标记和年龄；完整身份证号不会出现在目录响应。`GET /departments`、`GET /teams`、`GET /managers` 提供录入选项；上级限同部门在职团队长及以上。`POST /employees` 必须提交部门、组、直属上级、性别和有效身份证号，固定创建 EMPLOYEE/ACTIVE 并要求首次改密。`POST /employees/{id}/revisions` 携带 `version`、`reason`，支持资料、组织关系及身份证资料修改，身份证号不会写入审计明文。`GET /history` 分页返回管理员直接操作审计；`GET /reviews` 仅返回当前有效待审项，历史申请仍保存在数据库。Web 管理员的员工及公司事项修改直接生效并保留版本校验和审计；手机端与普通员工原有审核链保持不变。年龄依据身份证出生日期按 Asia/Shanghai 时区计算，无身份证号时使用既有 `users.age`。

## 二期商城 `/api/commerce`

`GET /api/commerce/imports/member-orders/template?format=xlsx|csv` 和 `POST /api/commerce/imports/member-orders/preview`（multipart `file`）仅允许有效 Web 管理员。二十列原表按表头读取，最多 1 MiB / 500 行；结果为 `sourceRows` 与 `orders`，包含来源行号、文本订单编号、商品、实付、来源累计已省及待核对项，不含收货资料。金额冲突或不可用为 `null`。预检不确认客户、会员身份或额度，不修改原七列导入或 JSON 接口。无权限 403，表头或数值编号不安全 400，文件超限 413。

`/api/commerce/member-value/{customer}` 面向已人工确认的单个客户，金额为人民币十进制字符串。以下写操作均要求 `Idempotency-Key`，同键不同内容或余额/归属冲突 409；权限 403、缺账户 404 或输入错误 400。无客户端余额与版本参数。

- `POST /imports`：有效管理员；multipart `file` 与 JSON `confirmation={completeHistory,cutoffNote,orders:[{orderNo,memberProduct,memberPaid}]}`。以明确选择的订单集合定位一个完整来源用户名组，不以用户名绑定 CRM 客户。多组分次确认；跨组重号、漏选同组订单或空白用户名拒绝。重名异人须在来源侧核清，不能据姓名拆账。混合商品填写会员实付分摊。可选 `snapshot={openingUsed,expiresOn,reason}` 表示人工核实的累计已省、期限（未知传空串）及依据，与原始行同时归档；不会放行有问题的支付或订单字段。初次历史不全或累计已省大于有效实付拒绝整笔；后续快照不覆盖已用或自动更新到期日。回执含 `sourceId/applied/openingCreated/sourceUsed/total/used/balance/expiresOn`。
- `GET` 根路径为金额摘要；`GET /entries?cursor=0&limit=50` 为独立明细授权，均不返回原始收货资料。新服务端在 CRM 详情返回 `memberValueEnabled`，已有账户按权限分别附 `memberValue` 和 `canReadMemberHistory`。仅有明细授权时流水不返回变动前后余额，手机也不显示摘要和扣减入口。
- `POST /imports/{source}/external-use`：仅有效管理员可凭该客户最新非期初批次补记外部已兑现的单笔消费。传 `expectedUsed`（核对时的本地累计已用）、`amount`、`businessAt`、公司内唯一逐笔 `evidenceRef` 和 `reason`。过时的金额、来源、重复凭据或超过正差/可用余额均返回 409，不留流水；相同幂等请求返回原回执 `id/balance/used`。负差不自动冲正或退款。凭据、来源与核对依据仅在管理员流水和导出可见；误记复用原全额冲正入口。
- `POST /debits`：有效客户消费授权（不是只读授权）；输入 `amount/businessAt/type/content/quantity/reason`，类型 `ACTIVITY/SERVICE/GOODS/OTHER`。事务校验余额，返回 `id/balance`。`POST /debits/{id}/reversal`：仅有效管理员，`{reason}` 全额冲正一次。两者均保留操作人、余额与原单分摊，非现金退款。
- 客户详情 `memberValue.canDebit` 仅对当前直接扣减授权为真。金额类范围本身不授予跟进写入。有效管理员另可用 `GET /api/commerce/member-value-audit` 和 `GET /api/commerce/member-value-audit/export` 核查、导出；两口共用 `customerId/actorId/kind/from/to`（上海业务日期，含首末两日）。查询使用 `cursor/limit`，导出 `format=xlsx|csv`，超过 2000 行须缩小条件，不静默截断。

`GET /api/commerce/member-value-audit/accounts` 为本公司在职、已改密管理员提供补全，`search` 必填 1–100 字，按姓名、手机、客户或会员编号检索已绑定或已建账的在用客户。默认 `cursor=0,limit=8`，每页最多 20；非法参数 400，失权 403。返回 `{items,total,nextCursor}`，保留 `total/used/balance`，增加 `quota/returned/remaining/exceeded/fullyReturned` 等。未建账 `hasLedger=false`，不得显示为零。`GET .../accounts/{customerId}/detail` 返回 `customer,ledger,activities,totalActivities,nextCursor`，默认 50 条，跨公司或不存在 404。

`POST /api/commerce/member-value-audit/accounts/{customerId}/activities` 必传 `Idempotency-Key`，正文 `{title,amount,businessAt,note?}`，无分类。正金额最多两位小数，非法输入 400；未建账或幂等冲突 409。允许超额，只分摊可用部分，201 返回最新台账与活动。移动端 `/debits` 仍禁止超余额。Web `/commerce` 仅有会员金额、文件导入；旧概览、会员、流水和二十列 API 保留，不作为新页面入口。

Web 管理后台的「商城经营」栏目对应 `/commerce`，也可用该地址直接进入，复用原有后台登录。商城管理接口要求已改初始密码的 ACTIVE ADMIN，公司取自会话。例外仅为`GET /api/commerce/orders`：ACTIVE且已改密的FOUNDER可指定本公司customerId回查关联订单，不得省略客户或使用externalMemberId；未绑定会员为空页。导入、概览、会员目录、批次和导出仍仅ADMIN。会话失效401，角色/待确认账号403，不可见客户或批次404。接口成功响应禁止缓存。关联 Issue #107 及 [OpenSpec](../openspec/changes/phase2-commerce-overview/specs/commerce-overview/spec.md)。

本地启动 Web 时将 `VITE_API_TARGET` 指向已运行并完成迁移的本地后端，并把实际 Vite 源加入后端 `CORS_ORIGINS`（如 `http://127.0.0.1:5173`）。登录后可在 `/commerce` 操作。

| 接口 | 参数 | 返回 |
| --- | --- | --- |
| `POST /api/commerce/imports` | multipart 字段 `file`，UTF-8 JSON | `id,sha256,importedAt,members,orders,replayed`；两类计数为 `applied,unchanged,stale` |
| `GET /api/commerce/imports/{id}` | 导入批次 ID | 同公司导入凭据，可比对原文件 SHA-256 |
| `GET /api/commerce/overview` | 订单共用筛选 | `orderCount,groups[]`，分组为 `status,currency,orderCount,amount` |
| `GET /api/commerce/orders` | 订单共用筛选及分页 | `items,total,nextCursor`；每条含 `externalOrderId,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt,importId,sourceRow` |
| `GET /api/commerce/orders/export` | 订单共用筛选及format=xlsx/csv，不分页 | 当前公司ACTIVE ADMIN且已改密；最多2000条，超限400 EXPORT_TOO_LARGE；文件no-store，无版本/幂等参数。原始订单金额按币种保留，不是退款/实收金额 |
| `GET /api/commerce/imports/template` | `format=xlsx`（默认）或 `csv` | 有效管理员；返回《商城订单导入模板》，XLSX 工作表名为“资料”。示例为 100.00 元已支付访客订单，会员编号和源更新时间留空。预检跳过访客行（`GUEST_ORDER`），不计入会员额度。 |
| `POST /api/commerce/imports/sheets/preview` | multipart `file`；XLSX/UTF-8 CSV，≤5 MiB、≤500 行 | 返回 `id,filename,rows,summary,skippedDetails,customerAccumulations`，不写正式订单 |
| `POST /api/commerce/imports/sheets/{id}/confirm` | `{skipInvalid}`；必填 `Idempotency-Key`，限上传人本人 | 预检 30 分钟有效；事务内重验，未允许跳过问题行或全部无效 400，过期 409、不可见 404；返回 `importId,applied,unchanged,skipped` 及报告 |
| `GET /api/commerce/imports/sheets/{id}/skipped-export` | `format=xlsx` 或 `csv` | 本人有效预检的问题行、原值、行号、列与原因 |
| `GET /api/commerce/members` | `customerId` 或 `externalMemberId` 以及分页 | `items,total,nextCursor`；每条含 `customerId,customerName`、外部会员 ID、等级、状态、加入和到期日期、源更新时间、导入批次与行号；仅统计已关联本公司客户的非占位会员 |

**导入格式。** 参见 [可下载示例](../web/public/commerce-import-example.json)。`members` 和 `orders` 可分别提供，合计 1–500 条，文件不超过 1 MiB。会员需要 `externalMemberId,status,sourceUpdatedAt`，可补充 `level,joinedAt,expiresAt`；状态为 `ACTIVE/EXPIRED/DISABLED`。订单需要 `externalOrderId,status,currency,amount,orderedAt,sourceUpdatedAt`；`externalMemberId` 为空表示访客，填写时会员须在同一公司已导入或随文件提交。订单状态为 `PENDING_PAYMENT/PAID/COMPLETED/CANCELLED/REFUNDED/PARTIALLY_REFUNDED`。时间用带时区偏移的 ISO 8601，最多微秒精度。金额用 0 或正十进制文本（最多 15 位整数和 4 位小数），币种用大写三位币种代码。

**重试及错误。** 同公司相同文件 SHA-256 返回原凭据和 `replayed=true`，无需 `Idempotency-Key`。外部 ID 在公司内唯一，快照版本使用 `sourceUpdatedAt`；相同版本同内容跳过，旧版本计入 `stale`，同版本冲突或订单归属、币种、下单时间冲突返回 409 `COMMERCE_SNAPSHOT_CONFLICT`。文件或记录无效返回 400 `INVALID_COMMERCE_FILE`，超过应用文件大小限制返回 413 `COMMERCE_FILE_TOO_LARGE`。导入错误附 `section,row,field`，其中 `row` 为对应数组内从 1 开始的序号；文件整体格式错误时可无行号。任何记录错误均整批回滚。

**统一查询和 CRM 接入。** 订单使用同一组可选筛选 `from,to,customerId,externalMemberId,externalOrderId,status,currency`。日期为上海下单自然日，包含首尾日期。金额以字符串返回，原始金额在同币种、同状态分组内汇总。明细按下单时间倒序及外部订单 ID 升序分页，`cursor` 为非负偏移量、`limit` 为 1–100，末页 `nextCursor=null`。钻取把原筛选与所选分组的 `status,currency` 一并用于订单列表，再以 `importId,sourceRow` 回查批次和原文件位置。

A 的 CRM 可按统一 `customerId` 调用会员和订单接口。该参数与 `externalMemberId` 互斥，服务端通过客户服务的显式商城会员绑定查找当前记录，未绑定客户返回空结果。单笔钻取可同时传 `customerId,externalOrderId`，服务端同时校验角色和公司。客户绑定继续由客户版本接口维护。

## 认证 `/auth`

| 方法 | 路径 | 用途与权限 | 请求 | 返回/错误 |
| --- | --- | --- | --- | --- |
| GET | `/auth/departments` | 注册前读取公司部门；公开 | 无 | 部门数组；服务不可用 |
| POST | `/auth/register` | 创建待确认员工；公开；禁止 role 字段 | `account,password,phone,name,departmentId` | 员工和 membership review；400 字段/密码/手机号错误，409 重复 |
| POST | `/auth/login` | 创建会话；公开 | `account,password` | token、过期时间和用户；401 凭据错误，429 限流 |
| GET | `/auth/me` | 当前用户；已登录 | 无 | 用户公开资料；401 会话失效 |
| POST | `/auth/password` | 首次或主动改密；本人 | `oldPassword,newPassword` | `reloginRequired`；401 原密码错误，400 密码策略 |
| POST | `/auth/logout` | 撤销当前会话；本人 | 无 | `{ok:true}`；401 会话失效 |

## 组织 `/organization`

2026-10-30（Issue #49，源码实现，未运行验收）：`GET /organization/people` 每项新增 `participatingTaskCount`、`activeTaskCount`、`todayLogStatus`、`summaryDate`。任务计数同时限制在当前请求人任务权限和该成员参与关系内，未结束任务排除 ACCEPTED/ARCHIVED/WITHDRAWN；日志状态为 SUBMITTED/MISSING/UNKNOWN，以服务端上海业务日及已提交记录计算，待确认账号 UNKNOWN，不返回他人草稿信息。前端字段缺失显示未知，不伪造0或缺交。

任务事件 `actor_name`、审核步骤 `reviewer_name`、审计 `actor_name` 为同公司 `users.name`。姓名缺失显示未知成员，不回退登录账号/内部ID。日志保留业务日期，但列表/卡片标题从work首个非空行生成最多48字符摘要，无正文显示工作日志，无新增存储字段。运行时OpenAPI模式已同步；`docs/openapi.json`快照留待统一验收时重新导出。

组织树和 `/people` 返回范围内数据。人员目录项增加可空 `employmentStartDate`（真实入职日期，YYYY-MM-DD），沿用原组织查询权限，无新增表或接口。移动端点击授权员工可展示入职日期及按上海业务日计算的工龄；缺失/未来日期不从注册时间推测。管理员策略、人员和组织单元的关键变更使用 `version`、`reason`，通过审核后生效。主要接口：`GET /organization`、`GET /organization/departments`、`GET /organization/people`、`POST /organization/membership-application`、`GET/POST /organization/review-policy`、`POST /organization/reviewer-application`、`POST /organization/users/{id}/revisions`、`POST /organization/{departments|teams}/revisions`、`GET /organization/audit`。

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

## 日志 `/logs`

`GET /logs` 只返回本人草稿或授权范围内已提交日志；下属列表、月状态与详情共享组织范围和真实祖先关系。`PUT /logs/draft` 保存每日唯一草稿，首次提交仅允许上海今天和此前两日。已提交正文由本人在原始24小时内 `PUT /logs/{id}/content` 直改。已删除日志修订、撤回和阅读登记三条旧 HTTP 路由（请求返回404 `NOT_FOUND`），历史待审LOG候选迁移为 `SUPERSEDED`，不能延迟覆盖正文；旧历史字段和版本保留。阅读登记不再提供写入口，统计不再使用待阅指标。

移动端日期范围列表同时支持 `from/to`；成员月状态使用 `GET /logs/subordinates/calendar?ownerId=<id>&month=YYYY-MM`，返回 `employmentStartDate` 和逐日 `SUBMITTED/MISSING/FUTURE/UNKNOWN`。首次提交后的直接正文修改使用 `PUT /logs/{id}/content`，请求 `{work,version,taskIds?}`，只能由本人在 `submitted_at + 24h` 前执行，必须保留首次提交时间并递增版本。

Issue #94：“今日任务”候选来自完整的本人参与任务，仅 `RECEIVED` 可新增勾选，不按日志日期筛选；服务端同样检查参与关系和生命周期，并锁定新增任务避免并发完成。已有且仍可读取的关联在完成后可以保留。草稿保存及正文修改将 `taskIds` 与正文、`log_tasks` 和版本历史同事务写入；修改时省略 `taskIds` 保留旧值，传空数组清空，非数组400，新关联不是未完成任务400、非参与人403、不可读取对象404。移动端正文下方使用主题奶油黄下拉框多选，展开显示同标签色胶囊，查看和历史版本显示关联；日志页右上角取消下属日志入口，既有成员日志读取接口和权限不变。复用已有表，无新增Flyway迁移。

本人及下属日志列表在指定起止时间时均发送成对的`from/to`，移除互斥的`date/period`。近三天为上海前天零点至明天零点的左闭右开区间；例如2026年11月6日发送`2026-11-03T16:00:00Z`至`2026-11-06T16:00:00Z`，不得将三天区间转换成前天的单日查询。提交后沿用既有日志列表失效刷新，不需要修改后端或重新提交已保存日志。

## 审核 `/reviews`

`PUT /tasks/{id}/pin`、`DELETE /tasks/{id}/pin` 为个人置顶：调用者须能读取该任务（范围外404），只影响本人 `GET /tasks` 排序（置顶优先、最近置顶在前，其后按截止时间），列表项增加 `pinned`/`pinnedAt`；不改变任务 version、不走审核、不写通知。每人最多10项（仅计仍可见任务），超出409 `PIN_LIMIT`；重复置顶返回原 `pinnedAt`，取消未置顶任务也返回成功。日历、导图公司任务卡和已接收任务卡不受置顶影响。

`GET /reviews`、`GET /reviews/{id}` 返回申请人或当前仍有权的分配审核人可见内容，包含尚有当前权限的已决历史，SUPERSEDED步骤不提供读取权限。`POST /reviews/{id}/decision` 请求 `{approve,reason,expectedVersion}`，驳回须理由，禁止自审并复核目标版本及当前直属关系。除 `MEMBERSHIP` 管理员确认外，使用 `DIRECT_MANAGER` 单级审核；创始人发起时，若同公司另有在职创始人则使用 `FOUNDER_PEER`：默认分配直属上级（若为在职创始人）或 id 最小的其他在职创始人，决定时复核审核人仍为在职创始人，成功记录 `decision_source=FOUNDER_PEER`；公司仅一位在职创始人时，其权限内新操作自动批准并记录 `FOUNDER_EXEMPT`。管理员不免审，也不因任何兜底获得审批权。无审核人保持待审，并向申请人和在职管理员发送去重的 `REVIEW_UNASSIGNED`。决定与改派均锁定申请行并以 `PENDING` 条件更新，重复或并发决定只生效一次，其余返回409。详情增加 `reviewer_selectable`（仅本人 PENDING 的 FOUNDER_PEER 为 true）。`GET /reviews/{id}/reviewer-candidates` 仅申请人可读，返回 `{items:[{id,name,current}]}`；`POST /reviews/{id}/reviewer` 请求 `{reviewerId,expectedVersion}`，非在职其他创始人400 `INVALID_REVIEWER`，非申请人403，已决/版本不符409，非 FOUNDER_PEER 409 `REVIEWER_SELECTION_UNSUPPORTED`，重复选择当前审核人返回原详情；原步骤SUPERSEDED并记录 `REVIEW_REVIEWER_CHANGED`。组织 `USER`（停用、改角色、改直属上级）或 `REVIEWER` 变更生效时，同一事务内复核本公司其他待审申请：审核人失效则作废并按当前规则重新分配，记录 `REVIEW_AUTO_REROUTED`；正被其他事务锁定的申请跳过，由该事务按最新关系校验。仅剩一位创始人时不自动免审，需申请人显式 reroute。`POST /reviews/{id}/reroute` 仅申请人继续PENDING申请，保留已决历史、替代待审步骤；有效创始人明确继续本人非MEMBERSHIP申请时，才按当前业务权限和目标版本免审应用，重复已免审请求返回原结果。迁移不会自动应用任何历史候选。

## 仪表盘、通知、分析和附件

仪表盘提供 `/dashboard`、`/dashboard/company`、`/dashboard/personal`、`/profiles/{id}` 和 `/private-notes`；私人备注始终仅本人可见。`PUT /profiles/me` 的移动端协议字段为 `introduction/phone/email/gender/age/avatarAttachmentId/version`，姓名、部门、职位、角色和状态只读。`gender` 选填，仅接受男/女，空文本或 null 清空，缺席保留；其他值返回 400 `INVALID_GENDER`（类型错误为 `INVALID_FIELD`）。历史非标准值通过资料接口显示为 null，数据库原值保留至本人修改，无数据库迁移。通知提供 `GET /notifications`、`POST /notifications/read-all`、`POST /notifications/{id}/read` 和支持 `Last-Event-ID` 的 `/notifications/stream`。分析提供 `/analytics`、`/analytics/details`、`/timeline` 和 `/analytics/export`；汇总、钻取与 CSV 必须共用 `groupBy/departmentId/teamId/ownerId`、日期窗口和权限范围。附件 `POST /attachments` 使用 multipart，单文件最大 10MB；`GET /attachments/{id}` 每次重新鉴权，不提供公开 URL。

通知读取沿用`cursor/limit/type`，新增可选`category`（任务/审批/评论/待阅提醒/截止提醒/审核结果）、`unreadOnly`（默认false）、`search`（最多200字，按中文通知标题及当前可读目标摘要搜索）。过滤在分页与计数之前执行，响应保留`items/total/nextCursor/unread`；末页`nextCursor=null`，`unread`为本人全量未读数，不受分类、搜索及已加载页数影响。每项新增`message_title/summary`：任务标题复用TaskAccess，日志摘要复用本人或已提交日志的组织/直属范围，审核摘要复用当前申请人/有效审核人范围；不可读目标仅显示通用不可用提示，不能因为收到消息而读取目标标题。客户端首屏30条，显式加载更多，移除逐消息详情HTTP补读；首页和个人页共用首屏及全量未读数。旧客户端仍可读取原字段；新客户端的历史筛选和摘要须先部署新版服务端。

业务安全限额（Redis 固定窗口，超限 `429 RATE_LIMITED` + `Retry-After` ≥1s，Redis 不可用 `503 LIMITER_UNAVAILABLE`）：注册 `/auth/register` 50 次/3600 秒（按 IP）、登录 `/auth/login` 150 次/60 秒（按 IP，另加同账号 5 次失败锁 10 分钟）、已认证通用接口 600 次/60 秒（按用户 ID）、AI 作业创建/重试 25 次/60 秒（按用户 ID）、长期记忆模型调用 25 次/60 秒（按用户 ID），详见 [产品需求文档 3.4 节](../方案.md#34-全局接口安全与频率限流规范)。客户端不再合成本地429拒绝其他业务操作；仅后台同步调度遵循真实429的Retry-After或默认60秒延后，不重放写入。消息页按会话和筛选条件缓存已加载分页，离页保留5分钟、重新进入先显示缓存；有订阅且在前台时每30秒静默核对，无订阅或后台暂停，相同请求合并。GET /notifications支持If-None-Match，实时授权及查询后按当前分页/摘要/未读数生成用户隔离的弱ETag；匹配304无响应体，Cache-Control: private, no-cache，Vary: Authorization。CORS允许If-None-Match并暴露ETag。客户端304复用缓存对象，普通失败不覆盖已有列表；显式重试失败显示操作错误，401/403丢弃旧内容。SSE只负责其他业务定向事件，首次连接先获取本人最新sequence跳过历史重放，后续按序号断线恢复，不驱动消息页重复失效。前台常规身份校验静默进行，身份/权限未变不替换会话，退出/切号/权限变化销毁缓存；缓存仅在内存，最末已加载历史页亦按条件GET重新验证。

## AI `/ai`

`POST /ai/jobs` 创建异步草稿，`GET/DELETE /ai/jobs/{id}` 查询或取消，`POST /ai/jobs/{id}/retry` 重试，`PUT /ai/jobs/{id}/draft` 按版本编辑，`GET /ai/jobs/{id}/stream` 读取 SSE，`GET /ai/usage` 查看用量。`GET /ai-maps` 和 `POST /ai-maps/edges` 管理本人范围内地图。`POST /ai/jobs/{id}/confirm-task` 必须带幂等键，确认后重新走任务派发权限和事务；AI 失败返回 job 状态，不影响普通任务和日志。

## Flutter 接口缺口（待完成）

2026-10-29剩余接口实现状态见 [统一接入状态](backend-interface-gaps.md)。任务评论/日志回复和RETURNED后端已存在，本批接通客户端退回及通知映射；成果反馈增加最多5个attachments（仅本人上传同公司可用材料，复用任务读取授权）。`GET /organization/teams`返回当前组织树范围内团队目录。意见反馈已由用户取消，移动端入口/表单/Mock资源移除，旧深链返回帮助页；不新增feedback接口。阅读登记已停用，不新增阅读人员清单。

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

## week6 成员 B 增量（Issue #22）

- 日志首次提交时间为不可重置窗口起点：不足24小时可申请修订，恰好及超过24小时返回 `409 LOG_EDIT_WINDOW_EXPIRED`。管理员没有窗口例外；窗口内申请可窗口外完成审核，仍校验版本与独立审核。
- `POST /api/logs/{id}/withdraw`：仅本人，body `{version,reason}`。窗口内将已提交日志撤回为私有草稿，保留首次 `submitted_at`，递增版本。重复或旧版本409，非本人403，范围外404。重提沿用首次时间，撤回后的草稿超过窗口也不可写入。
- 日志列表/详情增量返回 `submittedAt`、`editableUntil`（ISO-8601 UTC或null）、`canEdit`、`canWithdraw`；字段只辅助展示，每次写请求仍服务端检查。旧 snake_case 字段保留兼容。
- `GET /api/logs/subordinates` 增加 `departmentId`、`search`，可与原 `ownerId/date/period/cursor/limit` 组合。search为最多100字的字面子串，匹配日志JSON内容、人员姓名或账号。原日志结构没有独立标题字段；不虚构标题搜索字段。部门取人员当前归属。
- 下属返回 `items/total/nextCursor` 并新增 `groups:[{department:{id,name},items:[...]}]`；groups只分组当前日志页，同一部门可能跨页。条目新增 `author:{id,name}`、`department:{id,name}`。total在权限与筛选之后计算。未知/越权部门均空结果；员工入口403；不返回他人草稿。
- 独立 `web/` 工作台非认证业务调用 `/api/admin/workspace` + 原业务路径。服务端重新读取当前身份，必须ADMIN后才委托原AI工作台及组织审计接口。例如 `GET /api/admin/workspace/organization/audit`。不支持任意代理路径。认证仍用原 `/api/auth/*`，只有ADMIN进入工作台；403/401清理页面会话。
- 该管理入口不改变Android/Flutter Web原公共业务接口的范围。FOUNDER不能仅凭创始人角色进入独立Web。不能用User-Agent、Origin或客户端自报角色替代服务端授权。
- V14 `log_first_submission_window` 允许撤回保留首次时间，已提交日志仍要求非空时间。不改V1–V13。C的新迁移需合并前确认编号；回滚不能直接恢复旧约束（撤回记录可能已有时间），不得清空首次时间来强行回滚。
- 日志评论 `POST /api/logs/{id}/comments`：text为1至2000字，可选parentId回复同一日志评论；返回id/actor_id/author_name/text/parent_id/created_at。所有已有日志可见权限的人可评论，24小时后仍可追加，禁止编辑删除。重复POST产生新评论（无幂等键），客户端避免自动重试。草稿403、不可见404、非法文本或回复目标400。GET返回同样字段，旧字段保留；不扩大同级或跨公司日志可见范围。通知日志作者及仍有权限的被回复人，同人去重，事务outbox不带正文。

## week6 Flutter 联调边界（2026-10-22）

本节为dc00e2b旧基线记录。2026-10-23 PR #33整合main 808d9d6后，新任务后端已提供participants、labelId、startAt与任务评论；客户端将HCJ别名映射为实际请求字段，任务评论需要幂等键，日志评论不需要。当前整合证据和未完成页面链路见docs/zhw-week6-main-integration.md。

- Flutter 下属日志查询可将 `departmentId`、`search`、`date`、`period` 与分页参数交给 `GET /logs/subordinates`；服务端仍负责部门和人员范围授权。`date` 是上海业务日期，客户端筛选控件不代表服务端权限。
- Flutter 将 `LOG_EDIT_WINDOW_EXPIRED` 映射为明确的不可修改/不可撤回提示。`submittedAt`、`editableUntil`、`canEdit`、`canWithdraw` 是展示提示；写操作仍以服务端响应为准。客户端当前修订使用审核申请流程，不宣称为 HCJ 所需的直接编辑。
- 当前后端任务契约仍接受 `ownerId`、`deadline`、`group`、`content`、`urgency`、`progressNote`、`collaborators`、`attachments`；详情以 `fields` 保存扩展内容。它没有 `startAt`、`participantIds`、`tagId`、标签分类/颜色权限和任务说明追加版本契约。因此移动端不能将这些 HCJ 字段伪装成已接入，也不能把静态标签映射视为服务端标签。真实任务新字段联调待后端提供契约后完成。
- 日志评论回复使用 `parentId`，客户端接受 HCJ 的 `parentCommentId` 并转换；读取保留 `id`、`authorName`、`parentCommentId`、`time` 和原始响应字段。日志评论发布没有幂等键，网络超时后客户端不得自动重放 POST；跨日志回复由服务端拒绝。任务评论接口仍未提供。
- `docs/openapi.json` 保持与当前 Spring 后端一致，不能用 HCJ 预期覆盖现有运行时契约。API 改变后应从后端 OpenAPI 重新生成并核对。
- 当前验证结果见 [历史文件](https://github.com/Ash123-star/Grade3_Work/blob/05d6c25b24d7b4304d8e4b1414adebee1f85fc38/docs/zhw-week6-validation.md)。新增 `withdraw` 操作使用 version/reason 调用独立撤回接口；未知直接编辑语义不转换成审核成功。任务新字段和任务评论调用在 HTTP 写入前明确失败。
- `GET /api/admin/workspace/organization/task-audit`（公共同权限入口`/api/organization/task-audit`）：仅ADMIN，taskId可选（最多100字）、cursor>=0、limit为1至100。返回items/total/nextCursor；条目包含审计原字段及actor_name/task_id。过滤任务直接事件、任务审核申请/决定及最终生效；数据库按公司过滤后计数分页。无权/未知taskId均空，非法分页400、非ADMIN403。无版本及幂等键，只读；Web任务审计入口支持翻页与前后值展示。
- 新增V15 `log_comment_replies`，旧评论parent_id为null，通过复合外键禁止跨日志回复。不修改旧迁移，不回删历史评论。
- 用户确认：标签模型与权限实际接入、C的新任务增删改审核联调等待C提供分支或契约。现有任务审计展示不代表新任务增删改闭环已经完成。

### 审核与通知业务展示（Issue #51）

GET /api/reviews/{id} 在现有审核读取权限校验之后追加 `display_references`：people、labels、departments、teams 分类下的 `{引用ID: 当前名称}`。只解析 before_value/candidate 内已有引用，查询必须限定 review_requests.company_id；缺失、已删除或跨公司引用不返回名称。该字段只供展示，不能提交为审核输入；原始快照、expected_version 及所有写入接口保持不变，无数据库迁移。名称反映读取时的当前名称，不能当作历史名称证据。

移动端将审核快照显示为中文业务字段；时间按 Asia/Shanghai 展示，附件显示数量；缺失引用显示“名称暂不可用”，不回退内部ID。创建申请无“当前生效v0”，通过/驳回/失效记录无待审生效提示。GET /notifications 的 type/object_id 保持现有契约：历史 TASK_DISPATCHED 与 TASK_ASSIGNED 均显示收到新任务并指向 tasks；TASK_EVENT/REVISED/REASSIGNED/RESCHEDULED/COMMENT、DEADLINE、DELIVERY_CHECKED 指向 tasks；LOG_SUBMITTED/UPDATED/COMMENT 指向 logs；REVIEW_PENDING/APPROVED/REJECTED 指向 reviews；AI_READY 指向既有作业结果页，AI_WORK_UPDATED 指向工作详情页。未知类型显示“工作通知”，缺失或不支持目标明确提示；目标详情仍执行既有服务端权限校验，不新增旧接口或绕过鉴权。标记已读的网络失败保留错误提示并允许打开合法详情，401/403仍阻断。

### 组织团队名称与操作反馈（Issue #52）
GET /organization/people沿用原组织数据范围，追加可空team_name，按teams.id及company_id联合关联；无团队或名称不存在时返回null。客户端将team_name/嵌套team.name归一化为teamName；统计筛选优先取当前授权组织树teams名称，不将team_id当显示名称。无需数据库迁移，旧客户端可忽略新增字段。任务和组织查询权限保持现有规则。



## 管理员简易后台（2026-11-11）

新增 `/api/admin/console`，每次重新验证 ACTIVE ADMIN、公司和首次改密状态；其他角色403、无效会话401。公开注册角色规则保持不变。本轮新增业务职位字段及V36迁移，见下方维护补充。

| 方法与路径（前缀省略） | 契约 |
| --- | --- |
| GET /employees | search最多100字，支持departmentId，cursor>=0、limit 1..100；按公司/部门分页；增加组、直属上级、业务职位、性别及证件录入标记/派生年龄，不含完整证件号和哈希 |
| POST /employees | account/password/phone/name/departmentId/teamId/managerId/gender/idCardNumber必填，businessPosition可选；固定ACTIVE/EMPLOYEE/首次改密；姓名2–50个Unicode字符，密码至少12字符且UTF-8最多72字节；未知字段400、外公司部门404、账号/手机/身份证任一重复409，fieldErrors区分字段；无幂等键，不自动重试，唯一约束防重复；响应不含密码或哈希，同事务写角色和脱敏审计 |
| GET /departments | 本公司id/name目录，只读幂等 |
| POST /employees/{id}/revisions | name/departmentId/teamId/managerId/gender/idCardNumber/businessPosition/status可选，version/reason必填；status仅ACTIVE/DISABLED；管理员直接生效并留审计，返回APPLIED和新版本，不能改系统角色；无幂等键，外公司404、最终版本冲突409 |
| GET /priorities | 含撤下的本公司事项，cursor/limit分页，items/total/nextCursor，只读幂等 |
| POST /priorities/revisions | id更新时必填、version新建为0、title/text/pinned/archived/position/reason；标题最多200字，正文最多20000字，position为0..10000整数；管理员直接生效并审计，返回APPLIED和新版本；无幂等键，保留最多十条置顶/版本校验 |
| GET /reviews | cursor/limit分页，items/total/nextCursor；仅当前有效待审申请，沿用原review数据范围；已决/过期成员申请不占待办 |
| GET /reviews/{id} | 候选、步骤、原因和版本；本人或有权审核人，只读幂等；越权403/未知404 |
| POST /reviews/{id}/decision | approve/reason/expectedVersion；驳回原因必填，自审403、已决或版本冲突409；无幂等键，不自动重放 |

以上契约v1，错误沿用code/message/traceId。首次改密复用 `/api/auth/password`，失权前端清空页面和会话。Web管理员修改员工和公司事项直接生效并审计；其他入口沿用原有审核规则。产品与输入校验规则见 [产品需求文档 7.10 节](../方案.md#710-web-管理端员工目录与账号公司重要事项人事档案与劳动合同)，Web 启动与部署见 [Web 连接与部署配置](remote-backend-connection.md)。

### 本人身份证与年龄（2026-11-18）
PUT /api/profiles/me 不接受 idCardNumber（400 ID_CARD_READ_ONLY）或 age（400 AGE_READ_ONLY）。证件号仅由管理员维护；年龄按北京时间从证件出生日期计算，无证件为 null。本人读取仅返回 hasIdCard/idCardMasked，其他人不返回证件信息，完整号码不进入响应或审计。

### Web 员工维护补充（Issue #101）

仅ACTIVE ADMIN且已修改初始密码可调用。POST /api/admin/console/employees 仍固定创建EMPLOYEE/ACTIVE，新增可选businessPosition，值为NONE（默认）、GENERAL_MANAGER、DEPUTY_GENERAL_MANAGER；创建任职不授予管理员权限。姓名/手机号/身份证校验规则见 [产品需求文档 7.10.1 节](../方案.md#7101-员工目录直接开通与严密录入校验-仅-admin)。POST /employees/{id}/revisions允许businessPosition，仍必填version/reason并原子写入组织、身份、任职和审计。只修改姓名时不强制补录旧证件。已有手机号仍只读。

GET /employees与GET /managers增加business_position；目录增加manager_role/manager_business_position，已有manager_id/manager_name保持。部门经理或具有公司级任职的员工，可跨部门选择本公司在职创始人或总经理/分管副总；普通岗位仅同部门业务管理人员。候选列表不授予写入权限，服务端在保存时再次校验及检查循环。

重复返回409 ACCOUNT_EXISTS、PHONE_EXISTS、ID_CARD_EXISTS，多个预检查冲突为EMPLOYEE_FIELDS_EXIST；均保留code/message/traceId并增加fieldErrors（account/phone/idCardNumber到中文提示的映射），不得返回冲突人员信息或证件原文。并发唯一约束冲突同样映射字段。非法格式400 INVALID_NAME/INVALID_ACCOUNT/INVALID_PHONE/INVALID_PHONE_PREFIX/INVALID_ID_CARD/INVALID_ID_ADDRESS/IDENTITY_GENDER_MISMATCH/INVALID_BUSINESS_POSITION；非法上级400 INVALID_MANAGER。无幂等键，写请求不自动重试；重复与旧版本都不会产生成功审计。

## 二期客户、会员、权益与逐条目授权 `/api/customers`

产品与权限规则统一见 [方案](../方案.md#7-二期核心业务需求专属-crm商城订单导入导出线下交付与人事合同)。以下为 V37/V38/V45–V50 接口：

| 方法 | 路径 | 权限与调用规则 |
| --- | --- | --- |
| `GET` | `/api/customers` | 分页搜索客户（`search/kind/tier/lifecycleStage/source/tag/status/silentDays/sort/cursor/limit`，创始人和管理员可加 `ownerId` 匹配任一负责人）；SQL 分页前按公司和资源授权过滤，搜索只匹配可见字段 |
| `POST` | `/api/customers` | 仅在职已改密 `FOUNDER`；新建个人/企业客户，提交 `Idempotency-Key`，疑似重复确认时同键提交 `confirmDuplicate=true` |
| `GET` | `/api/customers/external/{externalId}` | 仅 `FOUNDER`；商城外部 ID 反查统一客户 |
| `GET` | `/api/customers/{id}` | 按范围返回 `customer/entries/membership/benefits/progress/expectedVersion/editableFields`；`progress` 含 `actorName/actorPosition/approvedByName`，`pendingProgress` 仅本人或创始人可见待审及近 30 天驳回。无范围 `404` |
| `PUT` | `/api/customers/{id}` | 仅 `FOUNDER`；带 `version` 更新档案，省略负责人/联系人保留旧值，显式清空传 `ownerIds: []` 或 `contacts: []` |
| `POST` | `/api/customers/{id}/sharing` | 创始人带版本、接收人、范围、有效期、原因和 `Idempotency-Key` 新增共享窗口；`delegable:true` 返回 `400 DELEGATION_DISABLED`，禁止转授权 |
| `POST` / `PUT` | `/api/customers/{id}/entries` / `/{entryId}` | 仅 `FOUNDER`；维护私有扩展资料条目（`title` 1–100 字、`content` 1–4000 字、`version`、`Idempotency-Key`），不自动分享 |
| `GET` / `PUT` | `/api/customers/{id}/grants` / `/{recipientId}` | 仅 `FOUNDER`；带客户 `version` 替换指定接收人的资源键集合（`field:<字段>`、`contact:<id>`、`entry:<id>`、`progress:<id>`），空数组撤销全部授权 |
| `PUT` | `/api/customers/{id}/membership` | `ADMIN/FOUNDER`；绑定或更新商城会员（首次 `version=0`） |
| `GET` / `POST` | `/api/customers/{id}/benefits` | `ADMIN/FOUNDER`；查询或发放年卡/权益（有效期、可选次数上限） |
| `GET` / `POST` | `/api/customers/{id}/benefits/{benefitId}/redemptions` | `ADMIN/FOUNDER`；查询历史或幂等核销（必填 `Idempotency-Key`，同键永久返回首次回执与 `used/remaining`，客户归档/停用/过期/次数耗尽 `409`） |
| `GET` / `POST` | `/api/customers/{id}/progress` | GET 仅正式跟进；POST 必填 `stage` 和 `Idempotency-Key`，选填 `note/followUpType/nextFollowUpAt/attachmentIds`（最多 5 份 10MB）。创始人 `201 APPROVED`，其他有跟进权者 `202 PENDING_REVIEW` 带 `reviewId/reviewerId/reviewerName/reviewerConfigured`；仅正式落库更新最近跟进时间，不递增主档版本。归档或同键异参 409 |
| `POST` | `/api/customers/{id}/change-requests` | 非创始人仅能申请已授权字段/条目或提议新增条目；必填 `Idempotency-Key`、`changeType/expectedVersion/reason/changes`，修改条目另需 `entryId`；202 返回 `reviewId,customerId,kind,status,expectedVersion,reviewerConfigured` |
| `GET` | `/api/customers/{id}/change-requests` | 申请人查看本人历史、创始人查看本客户全部历史；无客户范围404 |
| `GET` / `POST` | `/api/reviews?customerQueue=all\|mine\|assigned`、`/api/reviews/{id}`、`/api/reviews/{id}/withdraw-customer` | 使用统一审批；仅原申请人可撤回待审客户申请。直属上级仅见本次差异及按当前授权计算的客户显示名；不能自审，版本或待审冲突409 |
| `GET` | `/api/customers/imports/template` | 仅 `FOUNDER`；下载含企业规模的 15 列模板与示例行，旧 6 列仍可上传；来源、等级、生命周期、企业规模支持中文枚举 |
| `POST` | `/api/customers/imports/preview` | 仅 `FOUNDER`；multipart `file`（`.xlsx`/CSV，≤1MiB、≤500 条），返回逐行 `READY/DUPLICATE/INVALID`，1 小时有效不落库 |
| `POST` | `/api/customers/imports/{id}/confirm` | 上传人本人；必填 `Idempotency-Key` 与 `skipInvalid`，公司锁内二次查重跳过重复项并原子建档 |
| `GET` | `/api/customers/export` | 当前有效用户；沿用目录筛选，`format=xlsx`（默认）或 `csv`，最多 2,000 条，仅输出可见字段，响应 `no-store` |

客户建档、修改、筛选及表格仅接受 `NORMAL`（默认普通客户）和 `VIP`（VIP客户）。`ownerIds` 按序去重、最多 20 名本公司在职员工，优先于旧 `ownerId`。按字段授权返回 `ownerIds`、`owners[{id,name,positionLabel}]`、首位 `ownerId` 和姓名合并的 `ownerName`。在职且已改密负责人只派生名称、类型、状态、负责人、最近跟进时间、正式跟进与提交跟进权；移除即撤回派生范围，显式授权独立。电话、联系人、补充资料、会员、参与及任务不随派发开放。

`CUSTOMER_FOLLOWUP` 走直属上级、组织兜底或待分派，不走客户资料审核团队。`POST /api/reviews/{id}/decision` 复核审核人、禁止自审，带 `expectedVersion`，驳回必须写原因。通过时复核申请人权限和归档状态，按原作者原子追加并转移附件；驳回或本人撤回释放附件。跟进撤回 `POST /api/reviews/{id}/withdraw-customer` 必须携带 `Idempotency-Key`。

管理员开通员工 `POST /api/admin/console/employees` 及修改 `POST /api/admin/console/employees/{id}/revisions` 支持 `jobTitle`（单行最多 64 字，空值清除，修改时省略保留，需版本和原因）。管理员列表返回 `job_title`；`GET /api/organization/people`、`GET /api/offline-deliveries/employees` 返回 `jobTitle`，`positionLabel` 依次回退至业务职位和角色，不改变权限。

### Web 页面接口对齐（前端修改建议）

Web 展示客户经营、公司重要事项、商城经营、申请与审核、员工管理、线下活动管理，`/crm*` 回到 `/items`。以下客户详情交互仅适用于保留的 API 和移动端。七列表格保留 `/imports/orders/` 下的 template、preview、confirm 别名。B 列依次按本公司 ACTIVE 客户的 `mall_member_id`、客户 ID、唯一 11 位手机号、唯一姓名匹配；访客、未匹配、同优先级歧义均跳过，不改变客户绑定。仅正额 CNY 已支付或已完成订单按单号入账；重复内容不累加，归属或金额冲突须核对。

- 活动名单沿用 `GET /api/offline-activities/{id}/participation`；点击客户/员工后组合 `activityId` 与 `customerId` / `employeeId` 请求线下业务列表，再用 `GET /api/offline-deliveries/{id}` 校验并读取正式详情。名单数量不代表正文读取授权；待审变更不提前展示为生效数据。
- 客户 `source` 仍为获客渠道，Web 标签改为“获客渠道”，`externalId` 单列商城绑定信息；不改传输字段或枚举。
- `GET /api/customers/{id}` 的 `memberValue.total/used/balance` 使用服务端十进制字符串，分别展示“累计确认会员实付/累计已兑现权益金额/剩余可消费金额”。“返还”指权益兑现，不是现金退款；`memberValueEnabled` 不代表有摘要权限。没有授权或未建账不显示为零。
- 仅 `canReadMemberHistory=true` 时调用 `GET /api/commerce/member-value/{customer}/entries?cursor=0&limit=20`；返回流水数组，金额摘要和流水独立授权，只有流水权限时不显示余额。401/403/404 清空旧流水并重新核查客户权限。
- 员工目录依据 `GET /api/hr/me` 的人事管理能力提供“档案与合同”。沿用 `/api/hr/employees`、`/api/hr/contracts/{id}`、`/history`、员工 `/contract-draft` 读写及附件接口；仅合同列表新增可选 `employeeId`，不扩大为所有 ADMIN 可读。
- `POST /api/auth/register` 与管理员录入复用姓名及手机号规则：姓名 2–50 个字符，只允许字母、汉字和合法内部姓名分隔符；非法姓名 400 `INVALID_NAME`，非法手机号 400 `INVALID_PHONE/INVALID_PHONE_PREFIX`，校验失败不创建账号。既有异常姓名只在 Web 标为待核实，不自动更改或删除历史数据；该共享后端校验同时适用于手机请求。
- 抽屉及管理员客户审核导航只调整 Web。服务端审核权限保持不变，获分派的合法审核人仍可使用既有审核入口。本轮没有数据库迁移，两个新增筛选参数可省略以兼容旧客户端。

员工管理现以 `GET /api/admin/console/employees` 的 `manager_id` 建立汇报树，逐页完整读取后展示；原列表、员工编辑、组织关系和版本校验仍共用现有接口。Web 默认 `/items`；人员文件路由 `/employees/{employeeId}/files`，旧 `/employees/contracts` 与 `/hr` 入口保留。

组织树、列表和文件深链均打开统一档案。`GET /api/admin/console/employees/{employeeId}/archive` 返回脱敏 `employee`、`duties`、`dutiesVersion`、`files`，来源为 BASIC、ARCHIVE、INTAKE 或 DRAFT。原件经 `GET /api/attachments/{id}` 鉴权下载，草稿编辑继续 PUT 原 draft 接口并携带 version。仅已改密在职管理员可读，跨公司不可见。

合同录入基址 `/api/admin/console/contracts/intake`，限上述管理员本人，未登录 401、无权 403、不可见或过期 404。`POST` multipart `files[]` 非幂等，1–20 份、单份 10 MiB、整批 50 MiB；PNG/JPEG/WebP/PDF/DOCX 分别识别，旧 `.doc` 415，超限 413，危险文档 422。202 返回队列；`GET /{batchId}/events` 订阅进度，断线用 `GET /{batchId}` 回读 `files,validItems,ignoredItems,failedItems`。解析失败不写员工。`POST /{batchId}/commit` 必传 `Idempotency-Key` 和 `items[]`，每项含 `itemId,version,contractTitle,startsOn,endsOn,matchAction`，可选 `duties,dutiesVersion`。CREATE_NEW 传手工开户同结构的 `employee`；ATTACH_EXISTING 只接受已匹配的 `employeeId,employeeVersion`。整批原子归档，成功返回员工/合同 ID；字段无效 400，版本或唯一性冲突 409。批次 24 小时过期。

档案 Word 仅映射现有姓名、部门/团队、岗位、状态、性别、年龄、电话、邮箱、入职日期、职责；草稿仅映射现有 employer/employee/term/work/hours/pay/benefits/protection/termination/additional。档案未返回、未保存的值直接省略。合同保留通用模板基本条款与纸面签署区，用户批准工资/期限为空时在前端展示8,000元月工资、每月10日支付、2027-01-01至2029-12-31演示期限，预览/打印/Word均标注“演示数据，非实际约定”；已有服务端值优先，其余未填写具体约定标注待填写。模板仅作用于预览/打印/导出，不新增数据库字段、不写回固定条款、不虚构个人资料。Word 是浏览器按当前授权数据生成的快照/未签草稿，不等于已归档合同；下载、打印前重新授权及回读，401/403 清除旧内容。无数据库迁移。

合同录入 `GET /api/admin/console/contracts/intake` 只读幂等、无参数和版本，401/403 同上。按创建时间倒序返回本公司当前管理员本人最近 20 个未过期的排队、解析中或待审核批次摘要（批次 ID、状态、创建时间、首文件名及计数），禁止缓存。继续审核回读服务端结果，不保留未提交的修改及勾选。

## 二期线下业务与服务交付 `/api/offline-deliveries`

产品规则见 [产品需求文档 7.9 节](../方案.md#79-线下业务与服务交付管理赛演私宴企业参访沙龙)（V41/V52，支持 `PERFORMANCE` / `PRIVATE_BANQUET` / `COMPANY_VISIT` / `SALON`）。同公司在职已改密 `ADMIN/FOUNDER` 可建档、申请变更及查询全公司客户/员工双视角；其余在职已改密员工只能读取本人负责/参与记录。审批须由同公司在职已改密、非申请人的 `ADMIN/FOUNDER` 执行，优先有效直属上级，再按创始人优先及稳定 ID 选择独立审核人；没有合资格人员时保留待审。`OFFLINE_DELIVERY` 不适用创始人免审。此权限不扩大 CRM 客户主档访问范围。

| 方法 | 路径 | 契约说明 |
| --- | --- | --- |
| `GET` | `/api/offline-deliveries` | `?customerId=` 或 `?employeeId=` 互斥；可叠加 `activityId`（≤128字）限定同公司活动，先按活动及正文权限筛选再计数/分页；未知或跨公司活动404。支持 `pendingOnly=true`、`cursor`、`limit(1–100)`；非公司只读者仅可传 `employeeId=本人` |
| `GET` | `/api/offline-deliveries/employees` | `ADMIN/FOUNDER` 可读；`search` 按姓名、部门、团队查询，`activeOnly`（默认 true，false 含历史停用员工），返回 `id/name/status/department_id/department_name/team_id/team_name`，供组织树分页选择，不改变原权限范围 |
| `GET` | `/api/offline-deliveries/{id}` | 正式记录、版本、结束/交付时间及可选 `pendingReview`；非公司只读者须为负责人或参与人 |
| `POST` | `/api/offline-deliveries` | `ADMIN/FOUNDER`；`customerId/ownerId/participants` + `Idempotency-Key`；传 `activityId` 时必须为同公司活跃活动，类型/标题/日期取活动快照；兼容旧客户端不传 `activityId`、改传 `kind/title/businessDate`。初始 `SCHEDULED/PENDING` |
| `POST` | `/api/offline-deliveries/{id}/changes` | `ADMIN/FOUNDER`；`action(EDIT/END_ACTIVITY/CONFIRM_DELIVERY)/version/reason` + `Idempotency-Key`，202 返回待审单，复用 `/api/reviews/{id}/decision`；结束获批仍待交付，之后另行申请确认交付 |
| `POST` | `/api/reviews/{id}/withdraw-offline` | 原申请人或清理失权申请的同公司 `ADMIN` 撤回待审申请，置为 `SUPERSEDED` |

## 二期线下活动库接口

活动库由在职已改密 `ADMIN` 维护，`ADMIN/FOUNDER` 可查询。Android 新建线下业务必须选择 `ACTIVE` 活动；已登记记录保留快照，活动后续修改/归档不修改历史业务，存量空 `activity_id` 保持兼容。

| 方法 | 路径 | 契约说明 |
| --- | --- | --- |
| `GET` | `/api/offline-activities` | `status=ACTIVE` 默认，可为空或 `ARCHIVED`；`kind`、`search`（≤128 字）、`cursor`（默认0）、`limit`（默认20，1–100）；返回 `items/total/nextCursor`，无版本或幂等键 |
| `POST` | `/api/offline-activities` | 仅 `ADMIN`，必填 `kind/title/businessDate`；可选 `activityCode/location/description/status`，默认 ACTIVE。需 `Idempotency-Key`，返回201及档案，版本从1起 |
| `PUT` | `/api/offline-activities/{id}` | 仅 `ADMIN`，部分更新或以 `status=ARCHIVED` 归档；需当前 `version`、`reason`、`Idempotency-Key`；跨公司404、旧版本409、活跃重复活动409 |
| `GET` | `/api/customers/{id}/tasks` | 先校验客户当前可读，再按原任务范围与公司标签绑定分页，`cursor/limit`，返回 `items/total/nextCursor`；任务详情沿用原任务权限。 |
| `GET/PUT` | `/api/customers/{id}/task-labels`、`/api/customers/{id}/task-labels/{label}` | 仅同公司创始人列出未绑定及已绑定此客户的有效公司标签，或传 `{version,bound}` 绑定/解绑；不按名称匹配，版本或绑定已变化返回 409，无自动覆盖。 |
| `GET` | `/api/offline-activities/{id}/participation` | 同公司有效 ADMIN/FOUNDER 读去重客户或员工名单（`group=customers/employees`，员工含负责/协作）；仅 ADMIN 可查 `unlinked` 同类型未关联且非待审的候选。`search/cursor/limit` 分页，返回 `items/total/nextCursor`，不含客户档案。 |
| `POST` | `/api/offline-activities/{id}/participation` | ADMIN 对有效活动事后关联，必填 `Idempotency-Key`、活动 `version`、`reason` 和 `records`（1–50 个记录 ID 到当前整数版本的映射）。返回 `activityId/linked`；跨公司404，旧版本、已关联或待审409；任一失败整批回滚。只更新关联和版本，保留原日期、标题、交付状态，不触发消费。 |
| `GET` | `/api/offline-activities/imports/template?format=xlsx\|csv` | 仅 `ADMIN`，下载含示例的六列表格，无版本或幂等键，响应 no-store |
| `POST` | `/api/offline-activities/imports/preview` | 仅 `ADMIN`，multipart `file`，≤1MiB、≤500条；表头为活动编码/业务类型/活动名称/活动日期/地点/说明，支持中文类型；返回 `id/ready/duplicate/invalid/rows/replayed`，预检1小时有效，不写活动。相同公司和文件 SHA-256 已导入时另附原 `importId/applied/skipped`，Web 直接显示回执 |
| `POST` | `/api/offline-activities/imports/{id}/confirm` | 上传者 `ADMIN`，`{skipInvalid:boolean}` + `Idempotency-Key`；公司锁内二次查重，返回 `importId/applied/skipped/replayed`。问题行需明确跳过且至少写入1条；相同文件返回原批次，不同文件零写入则400并回滚空批次 |

活动字段约束：编码≤128字、标题1–120字、地点≤256字、说明≤2000字；日期为有效 `YYYY-MM-DD`。无会话401、角色/状态不符403、他人或跨公司预检404、过期409、字段/表头/零写入400、文件超限413；写接口幂等键异参复用409。预检的行统计描述当前校验结果，`replayed=true` 时原批次写入/跳过数量以 `applied/skipped` 为准。

## 二期人事接口
`/api/hr` 保留。GET `/me`、`/employees?cursor=0&limit=100`、`/contracts?cursor=0&limit=20&employeeId=`（employeeId 可选、≤128字，计数和列表同步按该员工过滤；不传保持全公司分页）、`/contracts/{id}`、`/contracts/{id}/history`、`/reminders`，以及合同、职责写入和 POST `/reminders/run` 均只限同公司、在职、已完成首次改密的 `ADMIN`。`ADMIN_ACCOUNT` 仅用于初始化，不参与运行时鉴权。`PUT /grants/{id}` 已停用，对有效请求返回 403，不写历史授权。
合同写入：employeeId/title/startsOn/endsOn/attachmentId/version；新建 version=0，更新须传当前版本。日期 YYYY-MM-DD；可省略 `recipients`，旧客户端只兼容单元素数组 `[当前管理账号ID]`，其他值 400。职责写入 duties/version。401 认证、403 无权、404 对象不可见/不存在、400 输入错误、409 版本冲突。附件沿用 `/api/attachments/{id}`，合同权限优先于原上传者权限。

初始未签草稿：员工目录额外返回可空 `contract_draft_version/contract_status`。有效管理员通过 `GET /api/hr/employees/{id}/contract-draft` 获取 `employee_id/status/version/template_version/fields` 及期限、签署日期、归档引用。`PUT` 传 `{version,fields}`，仅在DRAFT状态修改提供的字段（`employer/employee/term/work/hours/pay/benefits/protection/termination/additional`，每项最多4000字，拒绝非法控制字符）；同版同值不产生新版本，旧版409，待签须先退回草稿，已签不可覆盖。已有归档不因V58补建草稿。

`POST /api/hr/employees/{id}/contract-draft/status` 提交 `{version,status,reason,...}`，以版本防重，无独立幂等键：DRAFT→READY_TO_SIGN 要求除additional外的条款非空及 termType（FIXED/INDEFINITE/TASK）、startsOn，固定期限另填 endsOn；非固定期限不填结束日。READY_TO_SIGN→SIGNED 必须提供独立上传 attachmentId、非未来 signedOn 和 confirmSigned=true，才建立私有归档；生成PDF不改变签署状态。SIGNED→ENDED 保留归档版本历史并停止后续到期扫描；SIGNED/ENDED/VOID 新建DRAFT须显式 newAgreement=true，不覆盖旧版及签署附件。READY_TO_SIGN 可退回DRAFT，DRAFT/READY_TO_SIGN可VOID。非法输入400、越权403、非法转换/版本冲突409，所有操作限本公司有效管理员。

合同文件：`POST /api/hr/employees/{id}/contract-draft/generation` 传 `{version}`，将已保存的不可变版本入持久队列，同版本唯一，FAILED重试复用该任务；`GET .../generation?version=N` 返回 NOT_REQUESTED/QUEUED/RUNNING/READY/FAILED。后台10秒扫描，一批最多4项，运行租约15分钟后可恢复；DOCX/PDF同时成功才READY，失败不阻塞档案且不返回半成品。`GET .../generation/{version}/{docx|pdf}` 实时校验有效管理员并禁止缓存，未就绪409；两种格式使用同一模板与字段快照，半填文本明确标草稿，旧版可回读。生成文件保存在现有私有OSS，原上传者失权同样拒绝，不能作为任务或头像重用。

员工目录返回数组，cursor为偏移、limit为1至100；合同列表返回items/total。合同详情返回数据库snake_case字段及历史recipients数组，历史返回version/snapshot/changed_by/changed_at。每次修订保留不可修改快照；附件不可替换，续签附件须新建合同。提醒列表返回当前管理账号本人最新100条合同提醒，不按历史接收人分派。POST提醒扫描仅处理本公司当天30/7/0节点，重复调用去重，不补发错过的历史节点。写接口不自动重试。

## 员工合同生命周期（2026-12-11，Issue #130）

在既有未签草稿接口上增加状态推进；全部接口仅限同公司配置管理账号，401/403/404/409 语义沿用 `/api/hr`。

- `POST /api/hr/employees/{employee}/contract-draft/submit`：`{version}`。要求名称、起止日期及九项必填条款完整；锁定当前内容版本并生成同版 DOCX/PDF。成功返回 `status=PENDING_SIGNATURE`、`generated_version`、`docx_attachment_id`、`pdf_attachment_id` 和递增后的 `version`。同版本重放返回当前状态；旧版本 409；条款不完整 400 `CONTRACT_INCOMPLETE`；渲染/存储失败 502 `CONTRACT_GENERATION_FAILED`，状态保持 DRAFT 并记录 `generation_attempts`/`last_generation_error`，可用同版本重试。
- `POST .../contract-draft/sign`：`{version,signedOn?,attachmentId?}`。仅 PENDING_SIGNATURE；`signedOn` 省略为上海今天，`attachmentId` 省略时使用生成 PDF。成功以同一内容版本建立 `employee_contracts` 归档、写签署日与版本快照，返回 `status=SIGNED`、`contract_id` 和递增版本；状态/版本不符 409，附件已被占用 400。
- `POST .../contract-draft/terminate`：`{version,reason,effectiveOn?}`。仅 SIGNED；reason 必填≤500 字；更新归档为 TERMINATED 并停止后续到期提醒，历史归档与文件保留。
- `GET .../contract-draft` 增加 `status/title/starts_on/ends_on/generated_version/docx_attachment_id/pdf_attachment_id/contract_id/signed_at/terminated_at/termination_reason/termination_effective_on/generation_attempts/last_generation_error`；`PUT` 可同时更新 `fields/title/startsOn/endsOn`，已锁定返回 409 `CONTRACT_LOCKED`。
- 生成文件为私有合同附件，下载沿用 `/api/attachments/{id}` 并实时校验管理账号；不产生公开 URL。

## 非 CRM 后备审批（2026-12-11，Issue #130）

- `GET /api/reviews/fallback-reviewer`：仅 ADMIN，返回 `reviewerId/reviewerName/version/candidates`；`candidates` 为同公司在职、已改密且具备管理资格人员。
- `PUT /api/reviews/fallback-reviewer`：`{reviewerId,version,reason}`；`reviewerId` 空串清空；version/reason 必填，旧版本 409；直接生效并写 `REVIEW_FALLBACK_UPDATED` 审计，同事务重路由待分派申请。
- `GET /api/reviews/{id}/reviewer-candidates`：待分派 DIRECT_MANAGER 申请可由申请人或 ADMIN 读取候选，排除申请人本人。
- `POST /api/reviews/{id}/reviewer`：`{reviewerId,expectedVersion}`；申请人仅限尚未分配时指派，ADMIN 可替换；自审 403 `SELF_REVIEW`，无资格 400 `INVALID_REVIEWER`，非 DIRECT_MANAGER 409 `REVIEWER_SELECTION_UNSUPPORTED`；写入显式步骤、通知并审计。
- 路由优先级：有效直属上级优先；无直属时使用公司后备审核人；仍无合格人员则保持 PENDING 并在 `/api/reviews/routing-incidents` 记录配置异常。

### 管理员客户全量读取（#105 / #130）

当前有效且已改初始密码的 ADMIN 与 FOUNDER 默认读取本公司全部客户，不需逐项申请。`GET /api/customers` 的列表、总数、分页、关键词和字段筛选，及 `GET /api/customers/export` 共用此范围；`ownerId` 可筛选任一负责人。`GET /api/customers/{id}`、`/{id}/progress`、`/external/{externalId}` 和已绑定跟进附件读取采用同一公司隔离。其他公司目标返回 404；普通员工仅读取有效派发和显式授权范围，身份变更按服务端当前角色处理。

详情的 `canEditProfile/canAppendProgress/canProposeEntry` 及 `editableFields/editableEntryIds/editableContactIds` 按各自写权限返回；全量读取不自动赋予分配、授权、建档、直接修改或追加跟进权限。会员金额及流水仍按有效管理员/专项授权处理。Web 不开放 `/crm`，管理员经「申请与审核」处理分配给本人的跟进申请；列表、详情与决定沿用 `/api/admin/console/reviews` 系列接口。
