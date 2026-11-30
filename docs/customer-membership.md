# 二期客户、会员与权益（C）

本模块是二期 C 的客户主数据：客户档案、统一客户 ID、商城会员、年卡/权益、核销和服务进度。入口 `/api/customers`。最新客户档案规则为本公司 ACTIVE、已改密的 FOUNDER 建档维护和完整读取；其他有效人员（包括 ADMIN）必须获得条目授权才能发现和读取客户。会员/权益独立操作沿用 ADMIN，并允许 FOUNDER；普通员工不能使用这些操作获取未授权内容。Flutter 已接入当前权限及资料/分享/跟进页面，D 的线下业务和 E 的商城同步仍使用同一客户 ID；云端旧版本不会随本地代码自动更新，正式岗位联调仍待验收。

## 条目分享接口

- `POST /api/customers/{id}/entries`：创始人新增私有资料，`title`（1–100字）、`content`（1–4000字）、`version: 0`；201返回条目。可用于地址、家庭关系、喜好等。客户端提交 `Idempotency-Key`：同键同内容返回同一条目，异内容409，不重复增加客户版本；省略键时每次独立创建。不自动分享。
- `PUT /api/customers/{id}/entries/{entryId}`：同样字段，使用当前条目 version，冲突409；保存递增条目及客户版本。
- `GET /api/customers/{id}/grants`：仅创始人读取当前客户的全部显式授权，包含recipientId/recipientName/recipientStatus/resource/grantedBy/createdAt，前端显示成员姓名，不要求用户操作ID。
- `PUT /api/customers/{id}/grants/{recipientId}`：仅创始人，传当前客户 `version` 和 `resources` 数组，替换该接收人的全部授权；空数组撤销全部授权，成功返回递增后的客户版本。旧版本409；未知/跨客户资源、重复资源或无效接收人400。允许清理停用人员旧授权。
- 资源键为 `field:name` 等基础字段、`entry:<条目ID>`、`progress:<跟进ID>`。基础字段白名单：kind/name/phone/email/externalId/note/status/ownerId/ownerName/contacts；企业联系人集合当前视为一个字段，不能据此单独分享其中一个联系人。
- 非创始人的详情仅返回 `customer.id` 与获授权字段、获授权 `entries`、本人或获授权 `progress`；不默认返回客户姓名、会员及权益。列表搜索只匹配返回的可见字段。没有授权时列表无记录，详情404；外部ID反查仅创始人。
- `POST /api/customers/{id}/progress`：创始人或获授权人员追加跟进，`stage`必填、`note`选填、`Idempotency-Key`必填。同键重试仍校验当前授权；同键异内容409；无授权404。本人跟进不向其他员工自动开放。
- 跟进可传 `attachmentIds`，最多5份、每份沿用10MB上传限制，先使用 `POST /api/attachments` 上传本人文件，再随跟进原子提交关联。拒绝他人/他司、过期、重复ID和已占用文件；跟进及附件集合只追加，不提供事后改写。返回的 `attachments` 仅含 `id/filename/size`，通过 `GET /api/attachments/{id}` 下载，不返回OSS对象地址。创始人或当前有该跟进权限的人可读；上传者的客户授权撤销后，旧下载链接同样404。V47跟进文件受自动清理保护，不能再复用为任务/合同/头像/AI材料。Flutter已接入分享管理与跟进附件交互；真实OSS和共享环境待验收。
- V46 新增独立条目与授权表，旧客户及其会员、权益、交付记录保留，历史数据不自动授权给员工。授权/资料/跟进写入持有同一客户锁，记录审计；读取使用一致性快照。撤权在已提交后发起的新请求生效。

## 数据

### 基础资料导入导出

Flutter「公司 → 客户目录 → 导入 / 导出客户」供创始人选文件、预览和确认；其他员工只有「导出可见客户」。沿用现有CRM组件，其他页面布局和全局主题不变。支持Excel（.xlsx）和UTF-8 CSV，最多1MiB、500条；模板六列为客户类型、客户名称、联系电话、联系邮箱、商城外部编号、备注。仅名称必填，类型留空为个人；不需要内部客户或员工ID，不导入授权、权益和跟进附件。

| 方法 | 路径 | 调用规则 |
|---|---|---|
| GET | `/api/customers/imports/template` | 创始人下载Excel模板；只读 |
| POST | `/api/customers/imports/preview` | 创始人multipart字段file；返回id/filename/rows/ready/duplicate/invalid；预览不建档 |
| POST | `/api/customers/imports/{id}/confirm` | 上传人本人；必填Idempotency-Key，body为skipInvalid；含错误行时必须明确为true |
| GET | `/api/customers/export` | 当前有效用户；search/kind同目录，format=xlsx（默认）或csv；最多2000条匹配资料 |

预览按行给出READY/DUPLICATE/INVALID及原因，1小时有效；V48新增`customer_import_batches`保存公司、上传人、行内容、有效期和回执。未完成旧批次在下一次预览时清理7天前的数据；完成后清空原始行，只留计数回执。确认在公司写入锁内重新查重，名称（同类型）、非空电话/邮箱、外部编号任一重复则跳过，不覆盖；创建、审计和回执原子提交，并发或换键确认不重复建档。400为文件/字段/未确认问题行，403为当前角色无权限，404为他人/他司批次，409为预览过期，超1MiB为413。

导出覆盖当前筛选全部匹配资料而非当前页，只输出六列可见基础字段，未授权字段为空；不是完整档案备份。Excel用文本保留电话前导零，CSV包含中文BOM、引用和公式注入保护；响应no-store，无公开下载链接。商城原JSON导入仍在电脑端「商城经营 → 文件导入」，新增订单导出位于「经营概览 → 订单明细」，沿用ADMIN权限与已应用筛选；原始订单金额不代表退款/实收。供应商实际文件及退款金额规则仍待确认。

- `customers`：个人/企业客户，`cus_` 统一 ID；`external_id` 为公司内唯一商城外部 ID，可空。支持同公司在职负责人、企业联系人及版本控制；个人客户不保留企业联系人。
- `customer_memberships`：每客户一条商城会员绑定（商城会员 ID、等级、加入/到期、状态）。
- `customer_benefits`：每客户多条年卡/权益，带有效期和可选次数上限。
- `customer_benefit_redemptions`：核销记录，`(company, benefit, event_key)` 唯一，与权益使用同一公司和客户；保留首次核销的 `used/remaining`。
- `customer_progress`：会员服务阶段和说明。
- 仓库 Flyway：`V37__customer_membership.sql`、`V38__customer_redemption_receipts.sql`、`V45__customer_profile_contacts.sql`。V45 保留已有客户及关联资料。若部署环境使用外部迁移目录，以该库历史为准，只能追加迁移，不重排已应用版本。如某环境已单独应用 V37 且写入核销记录，V38 会停止并保留数据；需先确认历史回执处理方案，不要清空核销表。

## 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/customers` | 分页搜索客户；search/kind/cursor/limit |
| POST | `/api/customers` | 新建个人/企业客户；正式客户端提交 `Idempotency-Key`，疑似重复由操作人确认后以同键重新提交 `confirmDuplicate=true` |
| GET | `/api/customers/external/{externalId}` | 商城外部 ID 反查统一客户 |
| GET | `/api/customers/{id}` | 详情：customer/membership/benefits/progress |
| PUT | `/api/customers/{id}` | 更新档案，带 version；省略负责人/联系人字段保留旧值，显式清空时传 `ownerId: null` 或 `contacts: []` |
| PUT | `/api/customers/{id}/membership` | 绑定/更新商城会员；首次 version=0 |
| GET | `/api/customers/{id}/benefits` | 权益列表 |
| GET | `/api/customers/{id}/benefits/{benefitId}/redemptions` | 权益核销历史 |
| POST | `/api/customers/{id}/benefits` | 发放权益 |
| POST | `/api/customers/{id}/benefits/{benefitId}/redemptions` | 核销，必须 `Idempotency-Key` |
| GET | `/api/customers/{id}/progress` | 服务进度列表 |
| POST | `/api/customers/{id}/progress` | 追加服务进度 |

核销规则：校验公司、客户与权益的归属后，同权益同 key 只记一次并返回首次记录和次数，即使客户后来归档或权益停用、过期；不限次数时 `remaining` 为 `null`。新核销在客户归档、权益停用、上海当天不在有效期或次数用完时返回 409；客户/权益不匹配或跨公司返回 404。外部 ID 冲突 409，不自动合并客户。

E 按当前客户的 `membership.mallMemberId` 匹配公司内商城快照。A 可使用统一客户 ID 调用 [商城会员与订单查询](backend-interface.md#二期商城-apicommerce)，由服务端执行绑定和权限校验。

## 权限与边界

- 首版 `CustomerService.admin()` 刷新 ACTIVE ADMIN 并拒绝首次改密；普通员工、创始人等角色待 B 确认后放开。
- C 不实现商城拉取、订单金额、经营概览（E），不实现下文的线下业务（D），不实现 CRM 页面（A），不含合同/员工档案（B）。

## 二期 D：线下业务与服务交付

使用本模块的 `customerId` 和现有组织用户 ID 关联 `V41` 的独立线下记录，不写 `customer_progress` 或权益核销。正式 Flutter 从「公司 → 客户目录」进入，可切换客户目录和员工视角，均以同一个业务 ID 打开详情。客户档案、会员、权益核销、进度和商城订单也在同一入口，分别由原业务服务处理。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/offline-deliveries?customerId=…` 或 `?employeeId=…` | 两种筛选互斥，员工匹配负责人或参与人员；`pendingOnly=true` 只查待交付，含活动未结束和已结束两类 |
| GET | `/api/offline-deliveries/employees` | `search` 按姓名，`activeOnly` 默认 true；false 还包含已停用人员，用于查询历史；仅返回 `id/name/status` |
| GET | `/api/offline-deliveries/{id}` | 正式记录、版本、结束/交付时间及可选 `pendingReview`；摘要仅返回操作与查看/撤回能力，不返回候选 |
| POST | `/api/offline-deliveries` | `customerId/kind/title/businessDate/ownerId/participants`；201 返回 `id/version` |
| POST | `/api/offline-deliveries/{id}/changes` | `action/version/reason` 必填；`EDIT` 还须完整提供 `kind/title/businessDate/ownerId/participants`；202 返回 `id/reviewId/version/status` |
| POST | `/api/reviews/{id}/withdraw-offline` | 无请求体、版本或幂等键；原申请人或清理失权申请的同公司管理员可撤回，重放返回 `SUPERSEDED` |

分页接受非负偏移 `cursor` 和 `limit`（1–100），返回 `items/total/nextCursor`，末页为空游标。`kind` 为 `PERFORMANCE`（赛演）、`PRIVATE_BANQUET`（私宴）、`COMPANY_VISIT`（企业参访）或 `SALON`（沙龙）；业务日期为 `YYYY-MM-DD`。初始 `SCHEDULED/PENDING`；`END_ACTIVITY` 批准后为 `ENDED/PENDING`；该状态下才可申请 `CONFIRM_DELIVERY`，批准后为 `ENDED/DELIVERED`。申请不改正式版本或值，交付后仍可申请修改资料，不可修改类型或回退状态。

登记和变更必须携带 1–128 位 `Idempotency-Key`；公司和操作者内同键同规范化输入返回原回执，同键异输入返回 409。当前 ACTIVE、已改密的同公司 ADMIN 才能操作；新关联员工必须是本公司在职人员，归档客户仅可查看。跨公司对象 404，角色或当前审核资格不符 403，无效字段/员工 400，旧版本、重复待审或非法状态 409。复用 `/api/reviews/{id}/decision`（`expectedVersion/approve/reason`），仅当前独立直属管理员可决定，驳回须理由；无合格审核人时保持待审，申请人可在关系修复后重新分配或撤回。

## 验证

### 创始人商城订单与本地预览

创始人客户详情的「业务」分区已开放商城订单入口，线下业务仍仅管理员显示；不向员工开放订单。`GET /api/commerce/orders`对创始人强制本公司customerId并拒绝externalMemberId或省略客户；导入、概览、批次、会员目录和导出仍为ADMIN。复用既有会员绑定、列表分页和订单详情，无新增数据库结构。

2026-11-28，隔离PostgreSQL/Redis执行`CommerceIntegrationTest,CustomerIntegrationTest,DeliveryIntegrationTest`24项通过、0失败/错误/跳过（日志`output/customer-sharing-a7d81d931be5471c885ff7672ebd10fb/maven.log`）；含创始人限客户读取、跨公司404、普通员工/未改密拒绝及管理接口仍403。`flutter test test/crm_release_entry_test.dart test/crm_sharing_test.dart test/crm_transfer_test.dart --dart-define=USE_MOCK=false`10项通过，定向分析无问题，新独立包`output/crm-order-server-build/collaboration-server-crm-orders.jar`构建成功。

在本机现有数据库经客户API创建「【测试】林悦·商城会员」（外部ID `LOCAL-CRM-PREVIEW-001`），绑定金卡会员、6次年卡并核销1次，添加合成跟进；商城3笔合成订单通过固定本机事务加入，没有伪称供应商导入或真实业务数据。分别为1280元已支付、680元已完成、320元已退款（均为原始订单金额，不代表退款发生额）。不修改账号密码、不触及云端，不把演示数据写进正式Flyway迁移。

使用真实本地API登录boss，在Flutter实际页面执行目录搜索→档案→会员→权益剩余5次→业务订单列表→订单详情，1项通过；截图`output/crm-live/customer-profile.png`、`membership.png`、`benefit.png`、`orders.png`、`order-detail.png`，已检查会员与订单截图。该验证不是HTTP响应夹具，但不替代云端、实际供应商及Android设备验收。最新版本地服务已在8080启动，前端运行窗口按R热重启后即可查阅。

### 文件交换验证记录

2026-11-28：Windows/Java21，另建隔离PostgreSQL/Redis，`SpreadsheetFilesTest,CustomerIntegrationTest,CustomerMigrationUpgradeTest,CommerceIntegrationTest,DeliveryIntegrationTest`合计32项通过、0失败/错误/跳过。覆盖CSV引用与多行、Excel文本和公式拒绝、行/文件上限、预览不写客户、明确跳过问题、重复和并发回执、过期、确认前重新查重、V47→V48无损升级、员工导出不泄露电话/未分享客户、订单按币种过滤与越权拒绝。日志`output/customer-sharing-a69b88595c1a40738c3e2124a2ed7901/maven.log`；测试阶段成功，原JAR被运行进程占用导致原路径repackage失败；改用等价源码和配置在`output/crm-server-build/`独立打包，BUILD SUCCESS/退出0，未停止用户服务。

Flutter原有7项及新增3项文件测试通过，定向分析无问题，真实接口配置Web构建成功；使用HTTP契约夹具，后端另有真实HTTP/数据库测试，不能据此宣称共享环境端到端通过。新增3项覆盖预览不保存、取消选文件保留预览、确认重试复用键、返回刷新、员工无导入入口和授权导出，以及字节响应错误提示与重试。Web商城浏览器验证12项通过，2项需要真实环境的既有用例跳过；`npm run build`成功，另复验320像素订单工具栏和筛选下载2项通过。`openspec.cmd validate --all --strict`54项通过。截图位于`output/crm-transfer/`，已查看390宽预览和320宽/1.5倍字体导出，安全隔离、可靠性及小屏易用性均有定向证据。未部署云端、未验证真实商城文件及Android设备。

本地试用需在原后端终端停止旧进程后，沿用该窗口的环境变量运行`& 'D:\Android studio\jbr\bin\java.exe' -jar 'D:\project\Grade3_Work\output\crm-order-server-build\collaboration-server-crm-orders.jar'`；同一数据库会应用V48，不重置账号。Flutter保持`USE_MOCK=false`、`API_BASE_URL=http://localhost:8080/api`，在运行窗口按R热重启。正常交付仍使用仓库原构建流程，独立output包用于规避本机运行文件占用，不提交产物。

### 客户授权后端验证

2026-11-28，Windows、Java 21、Maven 3.9.11，使用已有本地 PostgreSQL/Redis 程序另建隔离库（仅绑定127.0.0.1，未连接线上库）。Docker daemon 未启动，因此本批未执行 Docker 脚本，等效调用 `mvn.cmd -B -f server/pom.xml -Dtest=CustomerSharingTest,CustomerDraftTest,CustomerIntegrationTest,CustomerMigrationUpgradeTest,CommerceIntegrationTest,DeliveryIntegrationTest,OssStorageIntegrationTest,StoragePolicyTest,HrContractIntegrationTest,TaskComponentsTest,TaskDispatchIntegrationTest verify`，116项通过，0失败、0错误、0跳过，退出0，JAR构建成功。覆盖客户字段投影、隐藏字段搜索及跨公司隔离（安全/隐私）、多创始人并发授权、跟进幂等和失败回滚（可靠性）、V45→V46及V46→V47无损升级；HTTP上传→附件关联→跟进分享下载→撤权后上传者及旧链接拒绝，清理保护及任务/合同/存储回归。上传下载使用真实HTTP、数据库和业务权限，对象存储供应商为显式MemoryStorage替身，不代表云端OSS验收。过程脚本及最终日志在 `output/test-customer-sharing.ps1`、`output/customer-sharing-f5f32e9b22544aaab98e7b634dc683c8/maven.log`，测试服务已停止。由本次运行时契约刷新客户及附件的13个路径到 `docs/openapi.json`，保留其余路径快照并检查schema引用完整。OpenSpec严格校验54项通过。

客户端入口仍为“公司→客户目录”，沿用原页面主题和导航。有效员工进入后只见获授权客户，创始人显示建档、编辑及分享。档案分区新增补充资料和分享；分享支持多选条目、多选同事及搜索分页，新增分享与旧授权合并，管理已有分享可调整或撤销。独立跟进分区支持阶段快捷填写、文字、附件上传重试/移除及点击文件直接下载保存。未保存退出确认，冲突回读核对，失败保留输入，账号切换/失权清理；新增资料及跟进均使用稳定幂等键。创始人选择客户负责人使用组织目录，线下业务的原管理员选人接口保持不变。

本次客户端验收：`cd mobile` 后执行 `flutter test --no-pub --dart-define=USE_MOCK=false --dart-define=CRM_SCREENSHOTS=D:/project/Grade3_Work/output/crm-permissions test/crm_sharing_test.dart test/crm_release_entry_test.dart --reporter expanded`，7项通过；`dart analyze lib/features/crm test/crm_sharing_test.dart test/crm_release_entry_test.dart` 无问题；`flutter build web --no-pub --dart-define=USE_MOCK=false` 退出0。已查看390宽档案/分享及320宽、1.5倍字体跟进截图，证据位于 `output/crm-permissions/`。Web构建保留现有CupertinoIcons字体提示，本次新控件使用MaterialIcons。客户端响应为HTTP契约夹具，不等于云端真实账号联调。新增条目幂等及接收人姓名查询另在隔离真实HTTP/PostgreSQL运行 `CustomerIntegrationTest,CustomerSharingTest,DeliveryIntegrationTest`，19项通过，JAR构建成功，日志 `output/customer-sharing-448204ca7411450997077351ec6fa59e/maven.log`；客户和附件13个运行时契约路径已刷新。

本批未进行全仓回归、云端部署、真机、真实OSS和正式岗位账号/共享环境联调。员工目录目前先读取该员工获授权的客户再过滤分页，尚未进行大数据量性能验收。企业联系人目前整组授权；更细粒度联系人字段分享尚未实现。浏览器试用新功能需连接已应用V46/V47迁移的本批后端，既有云端服务不会因本地修改自动更新。

2026-11-26 在 Windows、Java 21 和隔离 PostgreSQL 16.15 上执行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests CustomerDraftTest,CustomerIntegrationTest,CustomerMigrationUpgradeTest
```

12 项通过，0 失败，BUILD SUCCESS。覆盖客户与会员基础接口、隔离空库及有数据的 V36 库升级至 V38、同键并发仅扣一次、后续核销和状态变化不改写首次回执、跨客户与跨公司核销拒绝，以及 V37 已有核销时安全停止升级。

2026-11-27 整合候选：隔离 PostgreSQL 覆盖 V41 旧数据升级至 V45、档案与企业联系人、权益核销、线下交付及商城关联。Flutter 正式配置 3 项通过，为客户端契约夹具。390px Flutter Web 连接真实隔离 API，验证公司入口、建档及回读、同名重复提示与明确确认、会员绑定、发放后核销、服务进度；同键重放返回原回执、次数耗尽拒绝再扣、跨客户核销拒绝。Web 使用合成 JSON 导入同一会员的商城订单，重放后批次不重复，概览可钻取批次；Flutter 回读同一订单及来源，无关客户不显示该订单。证据在 `output/phase2-screenshots/`。供应商实际文件、正式金额口径、岗位字段授权、共享环境和 Android 真机仍待验收。D 的验收范围见 [CRM 任务](../openspec/changes/crm-customer-workspace/tasks.md)。
