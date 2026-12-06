# 二期全链路闭环与管理端重构详细开发方案

> - **文档定位**：对齐 [统一产品需求规格说明书（方案.md）](../方案.md) 与 [仓库开发规范（AGENTS.md）](../AGENTS.md)，针对 Web 管理端统一导航与认证、删减 JSON 导入、商城订单表格闭环、管理员活动库导入、Android 端全面选择器化、全端 UI 瘦身及六大业务链路排查出的真实闭环断点，提供可直接落地的分批开发与验收方案。
> - **对齐日期**：2026-12-04（Asia/Shanghai）
> - **适用范围**：Web 管理端（`web/`）、Android 移动端（`mobile/`）、Spring Boot 后端与 Flyway 迁移（`server/`）、OpenSpec 活动变更同步。

---

## 当前还差什么（2026-12-04）

**结论：二期已有实现，尚不能签收六条全链路。** 对照基线 `ceb39b2` 与 [PR #131](https://github.com/Ash123-star/Grade3_Work/pull/131) 的 `dae2c81`；该 PR 尚未合并。统一 Web 登录、商城表格导入及会员引用、活动库、线下交付独立审批、Android 活动选择器均已有代码，不应重新当作待开发功能。下文第 2 节列的是**改造前**的问题，第 5 节列的是**验收目标**，两者都不是当前缺陷或通过记录。

### 确认要改的地方

| 优先级 | 还差什么 | 改到什么程度才算完成 |
| --- | --- | --- |
| P0 · Android 回归 | [两条 Flutter 用例](../mobile/test/crm_release_entry_test.dart) 在 CI 报 `Bad state: No element`。第 163 行：客户业务页切到商城订单后，旧用例先退一页，再找不到「档案」；后续失权断言并未执行。第 271 行：登记线下业务仍找旧的「业务标题」文本框，并准备手填日期。 | 按实际标签页导航返回档案；从活跃活动库选择活动并断言标题、类型、日期受锁定。保留失权不泄露旧数据、审批及员工同记录回看的断言；定向用例与完整移动端 CI 均通过。不能用删除断言代替修复。 |
| P0 · Web 回归 | [后台登录](../web/tests/admin/console.spec.ts)、[商城](../web/tests/admin/commerce.spec.ts)、[HR](../web/tests/admin/hr.spec.ts)、[CRM](../web/tests/crm/customer-workspace.spec.ts) 仍使用旧登录控件、独立会话、已删除的 JSON 按钮或「更多筛选」。 | 改为统一登录、跨页免重登、按模块拒绝访问；用 CSV/XLSX 跑真实 HTTP 导入与重放，旧 JSON 留在后端兼容测试。管理端、CRM、legacy 三组分别取得通过结果。 |
| P1 · 活动重复导入 | [活动页](../web/src/shell/Activities.vue) 在 `ready=0` 时禁用确认；[活动服务](../server/src/main/java/cn/workpanel/module/delivery/application/ActivityService.java) 在确认阶段才查询相同文件的既有批次。因此成功导入后重传原文件，预检全为重复，网页拿不到原批次回执。这是**活动库**的代码路径，不是商城订单重放失败。 | 区分「同一文件已导入」与「不同文件但行全重复」：前者显示原批次且不新增，后者不得创建空批次。补两种文件的 Web 回归，并核对活动条数。 |
| P1 · 产品与接口文档 | [产品方案](../方案.md) 的角色矩阵、§7.8/7.9、US-25 等仍写创始人只读、Web 支持 JSON 或会员必须先存在；[CRM 规格](../openspec/changes/crm-customer-workspace/specs/crm-customer-workspace/spec.md) 和[商城规格](../openspec/changes/phase2-commerce-overview/specs/commerce-overview/spec.md) 仍有旧口径。[接口说明](backend-interface.md) 和[数据库说明](database-schema.md) 未同步活动库及 V52/V53 的变更。 | 按 DEC-01/02/03 同步角色、用户故事、验收条件及接口/表说明：允许同公司合资格创始人发起但不可自审；只删 Web JSON 入口；Android 新建强选活跃活动，不把历史空 `activity_id` 变为必填。 |

**合并门槛：** [该提交的 CI](https://github.com/Ash123-star/Grade3_Work/actions/runs/47262560553) 中，后端测试与打包、OpenSpec 与 Terraform 均通过；Flutter 静态分析通过，但 HTTP/Mock 回归失败；Web Build & E2E **被取消**，无完整结论；总门禁失败。规范校验通过不代表产品口径已同步。修复后须在新提交上重跑，并更新 [Issue #130](https://github.com/Ash123-star/Grade3_Work/issues/130) 和 PR 自审结论。

### 六条业务链还差哪一步

下表的「已验证」限于隔离环境、合成账号和数据，通过网页连接实际后端取得的结果；**不是生产验收，也不是 Android 实测**。「待验」表示缺证据，不等于功能没写或已经坏了。

| 链路 | 已验证的部分 | 待验的最后几步 |
| --- | --- | --- |
| 1. 商城导入 → CRM 回查 | 管理员下载模板；正常行与负金额行混传时先拦截，勾选跳过后写入 1 行；重传识别重放。创始人绑定后查到订单号、金额及批次；CSV 中文和前导零已核对。 | 打开已导出的 XLSX，核对长订单号、前导零的单元格类型和显示值，并与筛选后的列表逐笔比对。 |
| 2. CRM 客户建档 | 创始人录入非法手机号被拦截并聚焦错误项；合法个人客户建档成功。 | 跑重复客户确认/取消、企业多联系人、组合筛选、模板导入与导出；同一客户用 Android 登录核对字段。 |
| 3. 授权 → 撤权 | 只分享名称和微信后，员工不能直改，也搜不到隐藏手机号；撤权后旧详情不可见。 | 用未获分享的管理员确认默认零可见；员工在 Android 下拉刷新后客户消失，并验证原上传者也无法再下载旧私有附件。 |
| 4. 跟进 → 修改申请 → 审批 | 员工新增跟进及下次时间，提审后正式微信仍是旧值；上级仅见本次变更，空理由驳回不生效；通过后读到新值。 | Android 相册选图、上传和私有预览；仅授权一个企业联系人时可提审该联系人、不可改其他联系人；审批后员工刷新见新值。 |
| 5. 权益核销 → 线下交付 | 网页活动导入拦截坏日期，跳过后成功；创始人发放 3 次年卡并核销 1 次，能看到历史。 | 回读剩余 2 次；Android 创始人选活动和多名员工后建档，本人自审被拒；另一名合资格审批人先批结束（仍待交付），再批交付；客户和员工入口回看同一业务 ID、员工只读。 |
| 6. HR 合同 → 系统推送 | 未获授权的员工被拒；管理员授权后员工可进入 HR、打开归档抽屉，返回 CRM 无需重登。 | 用测试附件完成归档、修订、历史下载及撤权；构造 30/7/0 天到期样本；实体手机在后台和锁屏接收任务与审批通过通知，点开到正确详情并验证返回栈。 |

**执行顺序：** 先修两组回归和活动重放，并行对齐文档；CI 通过后，在同一测试版本上按表补验。上次测试时 ADB 没有在线设备，模拟器未能启动可用系统镜像；私有附件和厂商推送也缺测试凭据。需先准备可登录的 Android 模拟器、测试对象存储和已配置推送的实体手机。模拟器可验业务操作，不能替代实体手机锁屏推送；APK 编译成功也不等于任一条设备链路已通过。

---

## 0. 已确认核心业务决策决议表

在保留既有系统架构与核心权限红线的前提下，以下 3 项涉及规则对齐的业务决策已最终拍板，后续前后端实现与验收统一按本表执行：

| 编号 | 决策主题 | 原口径 / 现状冲突 | 最终拍板决议（开发唯一口径） |
| --- | --- | --- | --- |
| **DEC-01** | **线下交付（`OFFLINE_DELIVERY`）建档与审批权限放开** | 现状代码与旧口径仅限 `ADMIN` 建档/提交/审批且 `FOUNDER` 只读；在单管理员且上级为 `boss` 的组织中会导致 `REVIEW_UNASSIGNED` 死锁，且与创始人 `boss` 在客户端登记并由 `boss2`/上级审批的业务链冲突。 | **放开建档与变更发起权至同公司在职已改密的 `ADMIN` 与 `FOUNDER`**；保持 `OFFLINE_DELIVERY` **不适用创始人免审**，双层强校验 **严禁申请人自审（`reviewerId != applicantId`）**；审批优先路由至有效直属上级（若其为 `ADMIN`/`FOUNDER`），无直属上级时路由至本公司另一名独立 `FOUNDER`（如 `boss2`）或有效 `ADMIN`。 |
| **DEC-02** | **商城订单表格导入遇未建档「外部会员号」自动建档** | 前端删去 JSON 导入后，`commerce_orders.external_member_id` 外键指向 `commerce_members`，而仅 JSON 导入会写 `commerce_members`，导致表格导入带会员号的订单报「当前公司未导入此会员」并阻塞 `/crm` 订单回查。 | **Web 前端彻底删除 JSON 导入入口**（后端暂保留 `POST /api/commerce/imports` 兼容既有测试）；**表格导入遇到任意符合格式的合法非空 `externalMemberId` 且 `commerce_members` 不存在时，在事务内自动幂等补建最小 `commerce_members` 记录**（不要求先绑定客户，后续在 CRM 绑定该 `mall_member_id` 即自动关联回查）。 |
| **DEC-03** | **Android 新建线下业务必须从活动库选取** | 现状线下业务登记要求手填活动标题与 `YYYY-MM-DD` 文本，易出错且无法与管理员统筹的活动目录对齐。 | 后端新增管理员维护与表格导入的**线下活动主数据（`V52`）**；**Android 端新建线下业务必须从管理员导入的活跃活动库中选取**（选中后自动填充并锁定类型、活动名称与日期）；历史无 `activity_id` 的存量线下记录保持兼容只读/兼容修改。 |

---

## 1. 业务边界对齐与兼容性红线

### 1.1 一期内部协作模块零扰动红线

本次所有改造严格隔离在管理端壳层、商城经营（`/commerce`）、专属 CRM（`/crm`）、线下活动与交付（`/activities` / `/offline-deliveries`）、人事合同（`/hr`）与通知推送规则内，**绝不改乱一期协作模块**：

- **Android 底部导航顺序固定**：从左至右保持 **首页｜公司｜日志｜AI 地图｜我的**，冷启动默认进入 **首页**。
- **首页布局边界**：保持「事件纪」（只读置顶 ≤ 2 条）、「任务看板」（本人正式参与 ≤ 3 条）与个人私有「每日事项」（独立选日、拖动直存），不恢复个人重点/个人日志卡，不增加派发浮钮。
- **任务与月历边界**：派发表单严禁出现「完成情况」字段或替代状态标签；任务管理列表保持 7 列与真实只读 `phase` 映射；月历维持五行折叠（`+N`）、万级聚合 `/calendar-summary` 与节假日离线兜底。
- **日志边界**：保持上海近三日提交窗口、首次提交 24 小时内作者直改、「今日任务」多选，不恢复右上角「下属日志」快捷按钮。
- **AI 能力边界**：AI 只能由服务端调用 DeepSeek，客户端与普通日志严禁保存或打印 API Key；长期记忆与 AI 办事工作台流程不受影响。

### 1.2 全局权限与安全红线

| 业务域 | 不可突破的安全红线 |
| --- | --- |
| **CRM 客户主档** | 新增客户、批量导入、全量查看、逐条目授权/撤权、主档直接编辑 **严格独占给同公司在职已改密 `FOUNDER`**；非创始人（含 `ADMIN`）默认零客户可见（未授权返回空列表 / `404`）。 |
| **逐条目隐私与防反推** | 非创始人列表/详情/导出严格投影至已授权字段与条目；关键字搜索仅匹配已授权可见字段；创始人撤权后即时生效，连带原上传者的跟进附件下载接口立即返回 `404`。 |
| **员工跟进与提审** | 员工跟进备注为 **Append-Only**（只追加不改客户主档）；禁止非创始人直调 `PUT /api/customers/{id}`（返回 `403`）；员工提交客户/联系人修改申请时，非创始人直属上级在审批详情中**仅见本次变更字段 Diff 与理由**，零越权透视隐藏字段（如未授权手机号）。 |
| **商城订单口径** | 明细与导出明确标注**「原始订单金额（非财务净收/实收）」**，跨币种分列汇总不混加；普通员工不可读取商城经营概览与导出；创始人仅可在客户 360° 按 `customerId` 回查关联订单。 |
| **线下交付边界** | 严格区分活动状态（`SCHEDULED → ENDED`）与服务交付状态（`PENDING → DELIVERED`），活动结束不自动等于交付完成；客户视角与员工视角双向只读统一指向同一业务 ID，**严禁自动计算绩效或奖金**。 |
| **人事合同隔离** | `/hr` 权限独立于所有系统角色（`NONE / READ / MANAGE`），仅 `ADMIN` 可授收权；未获授权的创始人、部门经理、员工与合同本人一律返回 `403`；撤权立即失效并清理合同提醒。 |

### 1.3 数据库、接口与路由向后兼容策略

- **Flyway 增量规则**：严禁修改已发布迁移（当前最新为 [V51__commerce_spreadsheet_import_batches.sql](../server/src/main/resources/db/migration/V51__commerce_spreadsheet_import_batches.sql)），严禁补填历史跳号；本次新表新列仅从 **`V52__offline_activities.sql`** 开始追加。
- **API 兼容性**：
  - 后端保留 `POST /api/commerce/imports`（既有 JSON 快照接口）与 `POST /api/offline-deliveries` 旧字段入参（`activityId` 为可选扩展列），确保既有自动化测试与存量数据零破坏。
  - Web 保留 `/`, `/commerce`, `/crm`, `/crm/reviews`, `/crm/import`, `/hr`, `/admin/*`, `/legacy` 以及 `/?section=items|audit|reviews` 深链路由不失效。
- **OpenSpec 与文档复用原则**：遵循 [AGENTS.md](../AGENTS.md)，不新建多余交接/日报文档；优先在现有活动 change（`phase2-commerce-overview`、`crm-customer-workspace`、`phase2-customer-membership`、`phase2-employee-contracts`、`android-essential-push`）中更新任务与规格增量。

---

## 2. 全链路排查出的真实闭环断点与 Bug 清单

通过逐行排查 Web、Android 与 Spring Boot 后端代码，定位出以下导致业务链路无法闭环或体验严重割裂的真实缺陷：

| 级别 | 所属模块 / 链路 | 现象与根因（精确代码位置） |
| --- | --- | --- |
| **阻断** | **需求 1：Web 导航与登录** | [web/src/main.ts](../web/src/main.ts) 将前端硬拆为 4 个独立 Vue 应用，使用 3 个隔离 `sessionStorage` Key（`workpanel-token` / `hr-token` / `workpanel-crm-token`）。[AdminConsole.vue](../web/src/console/AdminConsole.vue#L168-L194) 仅允许 `ADMIN` 登录；[HrConsole.vue](../web/src/hr/HrConsole.vue#L129-L143) 与 [CrmWorkspace.vue](../web/src/crm/CrmWorkspace.vue#L14-L18) 无左侧导航且各自内嵌独立登录框，跨页跳转强制重新登录。 |
| **阻断** | **需求 1 + 功能一：商城表格导入** | 1. [OrderSheet.vue](../web/src/commerce/OrderSheet.vue#L28-L38) 中「确认导入」按钮包在 `v-if="preview"` 内部，上传前看不到保存按钮；`<input type="file">` 选完不清空 `.value`（[OrderSheet.vue#L15-L20](../web/src/commerce/OrderSheet.vue#L15-L20)），修改同一文件重选或二次提交后无法再触发 `@change`。<br>2. [console.css](../web/src/console/console.css#L1) 全局规则 `input { width: 100%; min-height: 46px; display: block; }` 将「跳过问题行」复选框拉伸为整行高度。<br>3. **删除 JSON 导入后会员订单外键断链**：`commerce_orders.external_member_id` 外键依赖 `commerce_members`，而仅 JSON 接口写 `commerce_members`；表格导入带会员号订单必报「当前公司未导入此会员」。<br>4. [CommerceSpreadsheetService.java](../server/src/main/java/cn/workpanel/module/commerce/application/CommerceSpreadsheetService.java#L43-L91) 省略 `sourceUpdatedAt` 时用 `Instant.now()` 填充，导致复传同一文件预检错判为 `READY`；`confirm` 命中 `repo.replay` 时未返回 `replayed: true`；全问题行跳过导致 0 写入时仍占用 `file_sha256` 阻止后续修正重试。 |
| **阻断** | **功能五：线下业务双态审批** | [DeliveryPolicy.java](../server/src/main/java/cn/workpanel/module/delivery/domain/DeliveryPolicy.java#L15-L21)、[ReviewPolicy.java](../server/src/main/java/cn/workpanel/module/review/domain/ReviewPolicy.java#L14-L16)、[ReviewApplicationService.java](../server/src/main/java/cn/workpanel/module/review/application/ReviewApplicationService.java#L129-L130)、[ReviewRepository.java](../server/src/main/java/cn/workpanel/module/review/infrastructure/ReviewRepository.java#L89) 与 [DeliveryReviewedRevision.java](../server/src/main/java/cn/workpanel/module/delivery/application/DeliveryReviewedRevision.java) 全部硬编码仅允许 `ADMIN`。在仅 1 位管理员且其直属上级为 `boss`（`FOUNDER`）时，`admin` 发起申请会因上级非 `ADMIN` 被置空成永久 `REVIEW_UNASSIGNED`，而 `boss` / `boss2` 连发起或审批都报 `403`。 |
| **高** | **需求 2 + 需求 3：活动库与手机端选择器** | 后端尚无活动主数据表与管理员导入接口；Android 端 [crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart)、[crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart)、[crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart) 中 `birthDate`、`joinedAt`、`expiresAt`、`validFrom`、`validTo`、`businessDate`、`title`、`tags`、`silentDays` 等仍需手填字符；[crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L519-L543) 跟进时间用两次原生弹出框且展示裸 `.000` 时间字符串；参与员工一次只能选一人。 |
| **高** | **功能三 / 功能四：Android 刷新、预览与 403 锁死** | 1. `mobile/lib/` 全仓无任何 `RefreshIndicator`，撤权或审批通过后客户目录/详情/审批列表无法下拉刷新。<br>2. [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L473-L496) 跟进附件无缩略图与图片预览（点击直接走文件另存为）。<br>3. [crm_live_api.dart](../mobile/lib/features/crm/crm_live_api.dart#L38-L47) 中任意接口出现 403 即置全局 `liveCrmDeniedProvider` 为 `true`，导致单操作无权时锁死整个 CRM 会话。 |
| **中** | **功能二 / 功能三 / 功能四 / 功能六** | 1. [CustomerService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerService.java#L51) 若未传 `Idempotency-Key` 会跳过重复客户检测；[ProfileEditor.vue](../web/src/crm/ProfileEditor.vue#L59-L69) 疑似重复仅底部小字提示，且改写输入后不重置 `duplicate` 态。<br>2. [CustomerTransferService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerTransferService.java#L45) 客户表格导入模板缺示例行且不支持中文枚举值（如「金卡」「线上商城」）。<br>3. [CustomerReviewedRevision.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerReviewedRevision.java#L42-L43) 仅校验 `field:contacts`，员工仅获 `contact:<id>` 授权时无法提审联系人修改；[crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart#L259) 提交联系人修改后缺少「申请已提交，正式档案尚未改变。」Toast；权益核销返回未刷新外层详情；会员写按钮缺角色显式拦截。<br>4. [Detail.vue](../web/src/crm/Detail.vue#L24-L30) 查看客户商城订单会重复请求详情接口且订单/交付状态渲染裸英文枚举与裸 ISO 时间；[Grants.vue](../web/src/crm/Grants.vue#L4) 保存后重置选中人员且无成功提示。<br>5. [PushRules.java](../server/src/main/java/cn/workpanel/module/push/domain/PushRules.java#L23) 对非入职类 `REVIEW_APPROVED` 返回 `null`（不发手机推送）；[app_router.dart](../mobile/lib/routing/app_router.dart#L395-L397) 与 [push_controller.dart](../mobile/lib/core/push/push_controller.dart#L342-L357) 使用 `router.go` 导致点击通知后丢失底部导航栏与返回栈。<br>6. [HrConsole.vue](../web/src/hr/HrConsole.vue#L145) 到期提醒缺 `30天/7天/今日` 剩余天数标识，且缺 `ADMIN` 手动触发扫描按钮。 |

---

## 3. 六大核心改造模块详细设计

### 3.1 模块一：Web 管理端统一认证壳与左侧并排导航（对应需求 1）

#### 3.1.1 整体导航与认证流向

```mermaid
flowchart TD
    Entry["访问任意 Web 地址（/、/commerce、/activities、/crm、/hr）"] --> Guard{"是否存在有效 workpanel-token"}
    Guard -->|"否"| Login["独立登录页 /login?redirect=目标路径"]
    Login -->|"登录成功写入 workpanel-token"| MustChange{"mustChangePassword?"}
    MustChange -->|"是"| ChangePwd["独立首次改密页 /change-password"]
    ChangePwd -->|"改密成功清会话重登"| Login
    Guard -->|"是"| MustChange
    MustChange -->|"否"| Shell["统一外壳 AppShell.vue（左侧并排导航 + 右侧业务内容区）"]
    Shell -->|"ADMIN"| NavAdmin["侧栏全显：员工与账号、公司重要事项、修改记录、申请与审核、商城经营、线下活动管理、客户管理、客户修改审核、人事与合同"]
    Shell -->|"FOUNDER"| NavFounder["侧栏显：客户管理、客户修改审核（若获HR授再显人事与合同）"]
    Shell -->|"其他员工"| NavStaff["侧栏显：客户管理、客户修改审核（仅待办/已提交）、人事与合同（仅获HR授显入口）"]
```

#### 3.1.2 具体实现规范

1. **统一会话中心 `web/src/shared/auth.ts`**：
   - 全局唯一存储键为 `sessionStorage['workpanel-token']`；启动时自动清除历史遗留的 `hr-token` 与 `workpanel-crm-token`。
   - 登录后拉取一次基础身份（`/api/auth/me` 或既有 `/me` 契约）及 `/api/hr/me` 探测 HR 授权状态；任意接口返回 `401` 统一清会话并跳 `/login`；`mustChangePassword = true` 强制锁在 `/change-password`。
   - 保留 `/admin/*` 与 `/legacy` 在 [web/src/main.ts](../web/src/main.ts) 中的独立分流，保证既有 Legacy E2E 零回归。
2. **统一路由与左侧并排导航栏 `web/src/shell/AppShell.vue`**：
   - 彻底移除 [AdminConsole.vue](../web/src/console/AdminConsole.vue)、[HrConsole.vue](../web/src/hr/HrConsole.vue)、[CrmWorkspace.vue](../web/src/crm/CrmWorkspace.vue) 内部的内嵌登录卡片和改密表单，并移除 [CrmPages.vue](../web/src/crm/CrmPages.vue#L6) 的横向二级导航条与 [HrConsole.vue](../web/src/hr/HrConsole.vue#L129) 的顶栏外链按钮。
   - **左侧并排导航菜单清单**（全部分类平级并排，当前激活项高亮）：

| 菜单名称 | 路由路径 | 兼容旧路由 | 侧栏显示条件与权限说明 |
| --- | --- | --- | --- |
| `员工与账号` | `/` | `/?section=people` | 仅 `ADMIN` 可见；非 `ADMIN` 访问时重定向到默认业务页 |
| `公司重要事项` | `/items` | `/?section=items` | 仅 `ADMIN` |
| `修改记录` | `/audit` | `/?section=audit` | 仅 `ADMIN` |
| `申请与审核` | `/reviews` | `/?section=reviews` | 仅 `ADMIN` |
| `商城经营` | `/commerce` | `/commerce/` | 仅 `ADMIN` |
| `线下活动管理` | `/activities` | — | 仅 `ADMIN`（需求 3 新增） |
| `客户管理` | `/crm` | `/crm/customers/:id`、`/crm/import` | 全员可见入口；`FOUNDER` 全功能，非创始人仅见获授权客户 |
| `客户修改审核` | `/crm/reviews` | — | `FOUNDER` 及具备客户/审批范围的用户可见 |
| `人事与合同` | `/hr` | `/hr/*` | `ADMIN` 与已获 `READ`/`MANAGE` 授权者在侧栏显示；未获授权员工若直接访问 URL `/hr`，外壳保留且内容区直接渲染后端返回的 `403` 明确拒绝提示（不泄露任何合同数据） |

---

### 3.2 模块二：Web 商城订单表格导入闭环修复与删去 JSON（对应需求 1 + 功能一）

1. **前端彻底移除 JSON 导入**：
   - 删除静态样例文件 [web/public/commerce-import-example.json](../web/public/commerce-import-example.json)。
   - 修改 [CommerceView.vue](../web/src/commerce/CommerceView.vue)：移除 `mode`（`sheet`/`json` 切换栏）、`chooseFile`、`importFile`、`importFields` 及整块 JSON 上传模板，进入「文件导入」直接展示 [OrderSheet.vue](../web/src/commerce/OrderSheet.vue)。
2. **修复表格导入操作闭环与样式缺陷**：
   - **常驻「确认导入」保存按钮（[OrderSheet.vue](../web/src/commerce/OrderSheet.vue)）**：不再藏在 `v-if="preview"` 中；未选择文件、正在请求、存在无效/冲突行且未勾选「跳过问题行」、或可导入有效条数为 `0` 时保持 `disabled` 禁用态，并在按钮旁给出简洁提示。
   - **修复重复选择文件无反应**：`choose()` 结尾重置 `(e.target as HTMLInputElement).value = ''`，确保修复本地 Excel 后重选同一文件或二次测试重放时能稳定触发预览。
   - **修复复选框撑满全屏宽度**：在 [console.css](../web/src/console/console.css) 补充 `input[type="checkbox"], input[type="radio"] { width: auto; min-height: auto; display: inline-block; }`。
   - **完善预检与重放展示**：预览顶部直接显示 `可写入 / 未变 / 旧版本 / 冲突 / 无效` 5 项计数；导入结果若 `replayed === true`，明确提示「检测到相同文件重放，未重复写入订单」+ 批次号 + 「查看本批订单」按钮。
   - **概览筛选增强**：在 [CommerceView.vue](../web/src/commerce/CommerceView.vue) 增加「重置筛选」按钮（方便从「查看本批订单」`importId` 返回全量视图），为 `exportError` 补齐 `class="alert error"`。
3. **后端表格导入闭环修复**（[CommerceSpreadsheetService.java](../server/src/main/java/cn/workpanel/module/commerce/application/CommerceSpreadsheetService.java)、[CommerceService.java](../server/src/main/java/cn/workpanel/module/commerce/application/CommerceService.java)、[CommerceExportService.java](../server/src/main/java/cn/workpanel/module/commerce/application/CommerceExportService.java)、[SpreadsheetFiles.java](../server/src/main/java/cn/workpanel/shared/application/SpreadsheetFiles.java)）：
   - **会员外键自动补建（落实 DEC-02）**：当表格中 `externalMemberId` 非空且本公司 `commerce_members` 尚无该记录时，校验格式合规（≤128 字符）后在事务内自动写入最小 `commerce_members` 档案，再写 `commerce_orders`，确保后续在 `/crm` 绑定客户后即可直接回查订单与批次来源。
   - **精确重放识别（SHA-256 优先）**：
     - `preview()` 首先按 `(company_id, file_sha256)` 检查 `repo.replay()`：若该文件已成功入库，直接将已导入行标记为 `UNCHANGED` 并附带 `replayed: true`，消除因缺省 `sourceUpdatedAt` 取 `Instant.now()` 导致误报 `READY` 的 Bug；
     - `confirm()` 命中 `repo.replay()` 时返回体显式包含 `"replayed": true`；
     - 若勾选 `skipInvalid` 后实际 `applied == 0 && unchanged == 0 && stale == 0`，拒绝生成无效空批次占位或抛出明确提示，避免同文件哈希锁死后续修正导入。
   - **表头容错与导出格式化**：解析表头时 trim 并忽略尾部空单元格；`.xlsx` 导出对文本单元格显式绑定 `@` 文本样式并清理公式前缀（避免长订单号科学计数法）；导出状态列使用中文映射，时间列使用 `Asia/Shanghai` 格式化。

---

### 3.3 模块三：管理员活动库导入与线下交付双态闭环（对应需求 3 + 功能五）

#### 3.3.1 增量数据库设计 `V52__offline_activities.sql`

```sql
-- 1. 线下活动主数据表（由 ADMIN 导入或维护）
CREATE TABLE offline_activities (
    id              text PRIMARY KEY,
    company_id      text NOT NULL REFERENCES companies(id),
    activity_code   text, -- 选填活动编码
    kind            text NOT NULL CHECK (kind IN ('PERFORMANCE', 'PRIVATE_BANQUET', 'COMPANY_VISIT', 'SALON')),
    title           text NOT NULL,
    business_date   date NOT NULL,
    location        text,
    description     text,
    status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    import_id       text,
    version         integer NOT NULL DEFAULT 0,
    created_by      text NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (company_id, id)
);
CREATE UNIQUE INDEX offline_activities_code_uidx
    ON offline_activities (company_id, activity_code)
    WHERE activity_code IS NOT NULL AND status = 'ACTIVE';
CREATE INDEX offline_activities_lookup_idx
    ON offline_activities (company_id, status, business_date DESC);

-- 2. 活动表格导入批次与预检（1 小时有效）
CREATE TABLE offline_activity_imports (
    id          text PRIMARY KEY,
    company_id  text NOT NULL REFERENCES companies(id),
    actor_id    text NOT NULL,
    file_sha256 text NOT NULL,
    applied     integer NOT NULL DEFAULT 0,
    skipped     integer NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (company_id, file_sha256)
);
CREATE TABLE offline_activity_import_previews (
    id          text PRIMARY KEY,
    company_id  text NOT NULL REFERENCES companies(id),
    actor_id    text NOT NULL,
    filename    text NOT NULL,
    file_sha256 text NOT NULL,
    rows        jsonb NOT NULL DEFAULT '[]'::jsonb,
    result      jsonb,
    expires_at  timestamptz NOT NULL DEFAULT (now() + interval '1 hour'),
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- 3. 线下业务交付关联活动库（可空以向后兼容存量记录）
ALTER TABLE offline_deliveries
    ADD COLUMN IF NOT EXISTS activity_id text;
ALTER TABLE offline_deliveries
    ADD CONSTRAINT offline_deliveries_activity_fk
    FOREIGN KEY (company_id, activity_id) REFERENCES offline_activities (company_id, id);
```

#### 3.3.2 活动导入与查询契约

| 接口路径 | 权限 | 说明 |
| --- | --- | --- |
| `GET /api/offline-activities/imports/template?format=xlsx\|csv` | `ADMIN` | 下载活动导入模板（含示例行；字段：活动编码选填、业务类型必填[赛演/私宴/企业参访/沙龙]、活动名称必填、活动日期必填 `YYYY-MM-DD`、地点选填、说明选填）。 |
| `POST /api/offline-activities/imports/preview` | `ADMIN` | 校验 ≤1MiB / ≤500 行，返回 `READY` / `DUPLICATE` / `INVALID` 逐行结果与错误定位。 |
| `POST /api/offline-activities/imports/{id}/confirm` | `ADMIN` | 强制 `Idempotency-Key` + `{skipInvalid}`，公司锁内二次查重落库并写审计。 |
| `GET /api/offline-activities` | `ADMIN`, `FOUNDER` | 支持 `status=ACTIVE`、`kind`、`search`、`limit/cursor` 分页（供 Web 与 Android 选取活动）。 |
| `POST /api/offline-activities` / `PUT /api/offline-activities/{id}` | `ADMIN` | 支持单条新增、编辑或归档活动（校验 `version` + `reason`）。 |
| `POST /api/offline-deliveries`（兼容升级） | `ADMIN`, `FOUNDER` | 新增可选入参 `activityId`：传入时强制校验同公司 `ACTIVE` 活动并以活动库的 `kind`、`title`、`businessDate` 落库；旧测试若未传 `activityId` 仍按原校验逻辑兼容。 |

Web 管理端在左侧栏新增 **`/activities`（线下活动管理，仅 `ADMIN`）**，提供「活动列表（搜索/筛选/新建/编辑/归档）」与「表格导入（下载模板 → 预检 → 勾选跳过 → 确认导入）」。

#### 3.3.3 线下交付权限与独立复核闭环（落实 DEC-01）

```mermaid
flowchart LR
    Actor["ADMIN 或 FOUNDER（boss）登记线下业务"] --> Init["初始状态：SCHEDULED / PENDING"]
    Init -->|"发起 结束活动（END_ACTIVITY）"| Route{"路由独立复核人"}
    Route -->|"存在有效直属上级且为 ADMIN/FOUNDER"| DM["直属上级单级审"]
    Route -->|"申请人无上级（如 FOUNDER）"| Peer["自动分配本公司另一名有效 FOUNDER（如 boss2）或 ADMIN"]
    DM --> CheckSelf{"applicant == reviewer?"}
    Peer --> CheckSelf
    CheckSelf -->|"是"| Deny["403 严禁自审"]
    CheckSelf -->|"否，独立审核通过"| Ended["ENDED / PENDING"]
    Ended -->|"发起 确认交付（CONFIRM_DELIVERY）"| Route2["同规则路由独立复核"]
    Route2 -->|"通过"| Delivered["ENDED / DELIVERED（客户与员工视角双端只读同步）"]
```

- **后端改造点**：
  - [DeliveryPolicy.java](../server/src/main/java/cn/workpanel/module/delivery/domain/DeliveryPolicy.java) 与 [ReviewPolicy.java](../server/src/main/java/cn/workpanel/module/review/domain/ReviewPolicy.java)：新增 `eligibleOfflineActor(actor)` = 同公司在职已改密的 `ADMIN` 或 `FOUNDER`（不再只放行 `ADMIN`）。
  - [ReviewApplicationService.java](../server/src/main/java/cn/workpanel/module/review/application/ReviewApplicationService.java)、[ReviewRepository.java](../server/src/main/java/cn/workpanel/module/review/infrastructure/ReviewRepository.java)、[DeliveryReviewedRevision.java](../server/src/main/java/cn/workpanel/module/delivery/application/DeliveryReviewedRevision.java)：
    - `mode()` 保持 `OFFLINE_DELIVERY` 走 `"DIRECT_MANAGER"`（不走 `FOUNDER_EXEMPT` 免审）。
    - `route()` 若直属上级有效且满足 `eligibleOfflineActor`，则路由给直属上级；若直属上级为空（常见于 `boss` 等 `FOUNDER`），按规则路由给同公司另一名有效 `FOUNDER`（优先）或 `ADMIN`（`id != applicant.id`）；仅在全公司无任何其他有效复核人时才保留 `REVIEW_UNASSIGNED`。
    - `requireKindAccess()` 与 `validReviewer()` 同步校验 `eligibleOfflineActor` 且 `applicant != reviewer`。

---

### 3.4 模块四：Android 端全面选择器化与移动端闭环修复（对应需求 2 + 链路二～六）

#### 3.4.1 Android 表单与筛选「手填转选择器」全量改造表

统一复用 [premium_pickers.dart](../mobile/lib/shared/pickers/premium_pickers.dart)（`showPremiumDatePicker`、`showPremiumDateTimePicker`、`PremiumDropdownField` 等），凡涉及数据库时间、活动主数据、人员、枚举、标签的字段一律禁止自由文本输入：

| 功能页面 | 所在文件 | 字段 / 控件 | 现状问题 | 改造方案 |
| --- | --- | --- | --- | --- |
| **登记线下业务** | [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart) | 活动名称、类型、日期 | 标题和 `YYYY-MM-DD` 全部手输 | **改为「选择活动」列表选择器**（拉取 `/api/offline-activities?status=ACTIVE`，支持类型过滤与搜索），选中后自动填充并锁定 `kind` / `title` / `businessDate`（历史无 `activityId` 记录编辑时日期使用 `showPremiumDatePicker`）。 |
| **线下业务人员** | [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart) | 参与员工（`participants`） | 单选循环弹窗，加 N 人跳 N 次页面 | 升级 `_EmployeePicker` 为**同页多选模式**，支持搜索与一次勾选多人完成返回。 |
| **新建/编辑客户 & 修改申请** | [crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart) | `birthDate`（生日） | 手输 `YYYY-MM-DD` 文本框 | 替换为只读点选框 + `showPremiumDatePicker`（1900 年至今天）。 |
| **新建/编辑客户 & 修改申请** | [crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart) | `tags`（标签） | 手输逗号拼接字符串 | 替换为**标签 Chip 选择器**（预置常用标签点选 + 轻量新增/删除标签芯片）。 |
| **新建/编辑客户** | [crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart) | `gender` / `source` / `tier` / `lifecycleStage` / `companyScale` / `decisionRole` | 原生简陋 `DropdownButtonFormField` | 统一替换为手帐风 `PremiumDropdownField` / 分段选择器。 |
| **绑定会员 & 发放权益** | [crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart) | `joinedAt` / `expiresAt` / `validFrom` / `validTo` / `level` | 4 个日期均手输 `YYYY-MM-DD`；等级纯手填 | 所有日期替换 `showPremiumDatePicker`（内置起止日先后校验）；会员等级提供预设等级选项选择（并允许自定义补充）。 |
| **写跟进备注** | [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart) | `nextFollowUpAt`、`followUpType` | 连续弹出两次原生时间框且页面显示裸 `.000`；原生态下拉框 | 替换为 `showPremiumDateTimePicker` + `PremiumDropdownField`；所有跟进列表和预览统一格式化为 `YYYY-MM-DD HH:mm`。 |
| **客户目录筛选** | [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart) | `silentDays`（未跟进天数）、`tag` | 裸文本输入框 | `silentDays` 改为预设芯片（`全部 / 7天 / 15天 / 30天 / 60天`）；`tag` 提供已知标签快速点选。 |

#### 3.4.2 移动端业务闭环修复详单

1. **全面接入下拉刷新（解决功能三撤权 & 功能四审批回读）**：
   - 在客户手帐目录、客户 360° 详情（含顶部展示「仅显示已向你分享的内容」横幅一致性）、我的修改申请列表、[detail_pages.dart](../mobile/lib/features/common/detail_pages.dart) 的审批中心列表统一包裹 `RefreshIndicator`（含 `AlwaysScrollableScrollPhysics`），确保列表为空或仅 1 条时也能下拉刷新。
2. **跟进图片选取与高清预览（功能四）**：
   - [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart) 写跟进增加「选择图片（相册）」快捷触发（过滤图片扩展名/类型，同时保留文件选取兼容），上传前显示缩略图；
   - 跟进列表中的图片附件通过私有鉴权接口加载后展示缩略状态，**点击直接弹出全屏缩放图片预览弹窗**（带可选「保存到本地」按钮）；若撤权导致接口返回 `404`/`403`，提示「附件已不可访问」并自动刷新客户状态。
3. **修复 403 全局锁定与权限细节**：
   - [crm_live_api.dart](../mobile/lib/features/crm/crm_live_api.dart#L38-L47)：取消「任意 403 一刀切锁死整个 CRM 会话」逻辑，改为仅在目录根接口无权或 `401` 会话失效时触发无权页/登出，单次操作 `403` 就地提示。
   - [crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart)：
     - 联系人修改申请提交后补齐 `showAppNotice(context, '申请已提交，正式档案尚未改变。', NoticeTone.success)`；
     - 打开 `_Benefit` 核销页返回时触发外层 `refresh()` 实时刷新已核销次数；
     - 会员分区「绑定/编辑会员」「发放权益」「核销一次」写操作显式校验 `scope.founder || scope.administrator`；
     - 「业务 → 线下业务」对 `FOUNDER`（`boss`）开放「登记线下业务」「结束活动」「确认交付」入口，与后端 `DEC-01` 对齐。
4. **修复推送点击返回栈（功能六）**：
   - [push_controller.dart](../mobile/lib/core/push/push_controller.dart#L342-L357) 与 [app_router.dart](../mobile/lib/routing/app_router.dart#L395-L397)：点击推送通知不再直接 `router.go('/item/...')` 替换整棵路由树，而是先确保进入主壳对应 Tab（如 `/me` 或 `/dashboard`）后再 `push` 对应详情页（审批统一走 `/me/reviews/:id`），保证左上角返回键与底部五栏完好。

---

### 3.5 模块五：全端 UI 瘦身与冗余环节清理（对应需求 4）

> 清理原则：**去修饰、去解释性长文、去重复入口、去无意义多步跳转**；同时严格保留业务与合规必需提示（如「原始订单金额（非实收）」「仅显示已向你分享的内容」）。

#### 3.5.1 Web 端瘦身清单

| 文件 | 待删除 / 合并的冗余内容 | 保留内容 |
| --- | --- | --- |
| [AdminConsole.vue](../web/src/console/AdminConsole.vue) | 删除登录页营销大字（`PANDORA · ADMIN`、标语）、全大写英文眉标（`PEOPLE & ACCOUNTS` 等）、`日常管理`/`管理员专属` 徽标、4 个页签顶部重复规则的 `.info-strip` 提示条、抽屉多余提示段。 | 页面中文标题、核心操作按钮、筛选项、表格与就近错误提示。 |
| [CommerceView.vue](../web/src/commerce/CommerceView.vue) & [OrderSheet.vue](../web/src/commerce/OrderSheet.vue) | 删除右上角重复的「导入文件」按钮（下方已有页签）、JSON/表格格式切换条、长段导入说明文字（压缩为单行提示：`仅支持 .xlsx / .csv，≤1MB`）。 | 「原始订单金额，非实收或退款净额」合规声明、筛选与导出。 |
| [Directory.vue](../web/src/crm/Directory.vue) & [PeoplePicker.vue](../web/src/crm/PeoplePicker.vue) | 取消 `<details><summary>更多筛选</summary>` 折叠（直接将等级/生命周期/来源/标签收拢成紧凑筛选栏，免去多点一次）；`PeoplePicker` 取消「输关键词 → 点查找 → 再选下拉」两步，改为输入即时过滤直选。 | 全量可组合筛选与导出。 |
| [Detail.vue](../web/src/crm/Detail.vue) | 客户「商城订单」分区删除冗余二次请求 `openOrder()`（列表接口已含金额、币种、下单时间、批次号与行号，直接同表展示）；将 `PAID` / `SCHEDULED` / `PENDING` 等裸英文和 ISO 时间统一中文化与格式化；「写跟进」删除冗余提示句。 | 完整 360° 字段、跟进记录、会员与订单明细。 |
| [HrConsole.vue](../web/src/hr/HrConsole.vue) | 删除 `HR ACCESS` / `SECURITY` 英文眉标、重复模式标签、多余副标题；将「新增/修订合同」表单收进侧抽屉，主页面清爽分区为「到期提醒」「员工授权」「合同列表」。 | 到期提醒 `30天/7天/今日` 徽标、刷新扫描与历史版本对比。 |

#### 3.5.2 Android 移动端瘦身清单

| 页面 / 组件 | 待精简的冗余环节与文字 | 替代方案 |
| --- | --- | --- |
| **客户目录筛选**（`crm_live_workspace.dart`） | 为筛选打开全屏页 + 返回弹出「放弃未保存的修改？」确认弹窗。 | 改为紧凑底部弹层 `crmSheet`，点确定即应用，关闭不弹窗打扰。 |
| **权益核销、结束活动、确认交付、审批驳回** | 仅 1 个备注/理由输入框却跳转全屏表单页（且审批驳回还重复拉取详情）。 | 全部改为轻量化底部弹层或确认弹窗，就地填写并提交。 |
| **客户「业务」Tab**（`crm_live_customer.dart`） | 进入 Tab 后先看「线下业务 / 商城订单」二选一菜单卡片再点进列表。 | Tab 内直接用顶部双段切换展示「线下业务 / 商城订单」列表，减少 1 次跳转。 |
| **客户扩展字段卡片**（`crm_live_customer.dart#L297-L302`） | 每个扩展字段各自包一层带边框卡片，导致纵向堆砌十余张空隙失调的卡片。 | 合并为 1 张分组「补充资料」卡片；空选填字段统一省略或简洁显示。 |
| **全模块冗余说明文** | 删除「暂无补充资料，可记录……」「正式连接企业后端后，这里将展示……」「这是你发起的申请……」等长段说明，精简目录下 3 行操作排为紧凑单行操作条。 | 严格保留「仅显示已向你分享的内容」隐私提示与操作成功/错误反馈。 |

---

### 3.6 模块六：其余链路查缺补漏（功能二 / 三 / 四 / 六）

1. **功能二（CRM 校验、防撞单与批量导入）**：
   - [ProfileEditor.vue](../web/src/crm/ProfileEditor.vue)：校验错误时执行 `invalid.scrollIntoView({ block: 'center', behavior: 'smooth' })` + `focus()` + 高亮行内中文报错；遇 `409 CUSTOMER_POSSIBLE_DUPLICATE` 时弹出醒目的**「可能已有同一客户」**确认框（含查看已有客户 / 取消 / 确认仍新建），修改表单字段后重置 `duplicate` 标记；请求固定携带 `Idempotency-Key`（确认仍新建时刷新键），保证 [CustomerService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerService.java#L51) 每次必执行查重。
   - [CustomerTransferService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerTransferService.java)：批量导入模板增加 1 行填写示例，预检支持中文枚举映射（来源、等级、生命周期、企业规模）。
2. **功能三（逐项授权体验闭环）**：
   - [Grants.vue](../web/src/crm/Grants.vue) + [Detail.vue](../web/src/crm/Detail.vue)：保存或撤权成功后原地刷新数据，不卸载组件也不清空当前选中人员，并显示「授权已保存 / 已撤销」反馈；按 `customer.kind`（个人/企业）仅显示匹配的字段选项。
3. **功能四（单联系人授权提审）**：
   - [CustomerReviewedRevision.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerReviewedRevision.java)：当员工仅拥有某个联系人的 `contact:<id>` 授权（未拥有整块 `field:contacts`）时，允许其对该指定联系人发起修改申请，仍禁止触碰未授权联系人。
4. **功能六（HR 提醒标识与真机推送完整闭环）**：
   - [HrConsole.vue](../web/src/hr/HrConsole.vue)：到期提醒条目直接显示剩余天数标签（`30天内 / 7天内 / 今日到期`），为 `ADMIN` 提供「立即检查到期提醒」按钮（调用既有 `POST /api/hr/reminders/run`）。
   - [PushRules.java](../server/src/main/java/cn/workpanel/module/push/domain/PushRules.java#L23)：为非入职类 `REVIEW_APPROVED` 返回 `new Notice("reviews", "你的申请已通过")`，确保审批通过时触发系统推送而非仅发站内信。

---

## 4. 分批实施路线与验证计划

严格按「后端底座 → Web 前端 → Android 端 → 联调与文档收口」分 4 批顺序执行，每批提交前运行全量对应校验：

### Batch 1：后端迁移、闭环修复与活动导入 API
- **改造范围**：
  - 新增 `V52__offline_activities.sql`；
  - 新增活动导入/查询/维护服务（`module/delivery`）；
  - 修复 `CommerceSpreadsheetService.java`、`CommerceService.java`、`CommerceExportService.java`、`SpreadsheetFiles.java`；
  - 放开 `DeliveryPolicy.java`、`ReviewPolicy.java`、`ReviewApplicationService.java`、`ReviewRepository.java`、`DeliveryReviewedRevision.java` 的 `ADMIN/FOUNDER` 线下交付权限与独立复核路由；
  - 修复 `CustomerTransferService.java`、`CustomerReviewedRevision.java`、`PushRules.java`；
  - 补全对应单元与集成测试（覆盖会员自动建档、表格重放、活动导入、线下交付 `boss -> boss2` 审批及自审阻断、`contact:<id>` 提审、`REVIEW_APPROVED` 推送）。
- **验收命令**：
  ```powershell
  powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1
  ```

### Batch 2：Web 统一外壳、删去 JSON 导入、活动管理与 UI 瘦身
- **改造范围**：
  - 新建 `web/src/shared/auth.ts` 与 `web/src/shell/AppShell.vue`，合并登录与左侧并排导航，移除内嵌登录；
  - 删除 `commerce-import-example.json` 与 `CommerceView.vue` JSON 逻辑，修复 `OrderSheet.vue`、`console.css`；
  - 新增 `/activities` 线下活动管理与表格导入页；
  - 优化 `ProfileEditor.vue`、`Directory.vue`、`Grants.vue`、`Detail.vue`、`HrConsole.vue` 并执行全量文案/环节瘦身；
  - 同步更新 `web/tests/admin/*.spec.ts` 与 `web/tests/crm/*.spec.ts`（确保 `test:e2e:legacy` 零回归）。
- **验收命令**：
  ```powershell
  cd web
  npm run build
  npm run test:e2e
  npm run test:e2e:crm
  npm run test:e2e:legacy
  ```

### Batch 3：Android 移动端选择器改造、刷新/预览与 UI 瘦身
- **改造范围**：
  - 全部时间/日期/活动/标签/枚举/多人参与改为 Picker 选择器（强制从活动库选活动）；
  - 全页面补齐 `RefreshIndicator`；实现跟进图片相册选图与全屏预览；
  - 单字段弹层化与「业务」Tab 合并瘦身；修复 403 误锁、Toast、核销刷新、会员按钮校验与推送返回栈。
- **验收命令**：
  ```powershell
  cd mobile
  flutter analyze --no-pub
  cd ..
  powershell -ExecutionPolicy Bypass -File scripts/test-flutter.ps1
  cd mobile
  flutter build apk --release --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51
  ```

### Batch 4：六大业务链全端联调、PRD/OpenSpec 对齐与发版门槛
- **收口工作**：
  - 在目标测试环境同步执行 6 条业务链全步骤真机 + Web 实测（含异常场景）并验证一期协作零回归；
  - 将已拍板的 3 项决议（`DEC-01/02/03`）同步更新至 [方案.md](../方案.md) 对应章节与复用中的 OpenSpec change（如 `crm-customer-workspace`、`phase2-commerce-overview`）；
  - 运行严格规范校验：
  ```powershell
  openspec.cmd validate --all --strict
  ```

---

## 5. 六大业务链端到端验收核对矩阵

| 业务链路 | 关键验收路径（正向 + 异常） | 本方案对应闭环保障 |
| --- | --- | --- |
| **功能一：商城订单导入导出与 CRM 回查** | 登录 `/commerce`（左侧导航切换免重登）→ 表格导入下载 `.xlsx` → 传 1 正常 + 1 负金额行 → 预检禁用保存 → 勾选跳过后确认写入 1 跳过 1 → 查看本批订单与原始金额声明 → 重传同文件识别重放 → 筛选导出 Excel/CSV 无乱码无科学计数法 → `/crm` `boss` 回查关联订单与批次 | 删 JSON 入口；`OrderSheet` 常驻按钮 + 清 input + checkbox 修复；后端会员桩自动建档 + SHA-256 双阶段 `replayed: true` + 文本单元格保护。 |
| **功能二：真实 CRM 客户管理** | `boss` 进 `/crm` 无旧禁用提示 → 新建客户（全字段+联系人）→ 非法手机拦截并滚至错行 → 重复手机/姓名弹「可能已有同一客户」提示 → 组合筛选（无折叠多点）+ 模板/导出 → 手机 `boss` 客户手帐字段一致 | `ProfileEditor` `scrollIntoView` + 重复弹窗 + 固定 `Idempotency-Key`；客户导入中文枚举适配；`Directory` 展开高频筛选；Mobile 合并扩展字段卡片。 |
| **功能三：创始人独占与逐项授权/撤权** | `boss` 逐项授权 `zhou`（勾名称+微信，不勾手机）→ `zhou` 手机端见「仅显示已向你分享的内容」→ 无新增按钮、`admin` 亦无权新建/未授权查看 → 不显示手机且搜手机号无结果 → 全部撤权后 `zhou` 下拉刷新立即消失，历史跟进图片不可查看/下载 | 服务端硬投影 + 搜索防反推 + 附件实时鉴权 `404`；Mobile 全量接入 `RefreshIndicator`；修复单次 403 误锁死；Web 授权保存保留当前人状态。 |
| **功能四：跟进备注 + 禁直改 + Diff 审批** | `zhou` 选跟进方式/时间器/正文/相册选图提交 → 立即显示并点击全屏预览图片 → 无直接编辑按钮 → 申请改微信号提示「申请已提交，正式档案尚未改变。」且档案仍为旧值 → `rlead` 审批页仅见微信号 Diff 不泄露隐藏手机号，空理由驳回被拒，通过生效 → `zhou` 刷新见新微信号与「已通过」 | Mobile 统一 `showPremiumDateTimePicker` + 图片预览 + 联系人修改补齐 Toast；后端 `contact:<id>` 提审放开；审批 Diff 严格剥离未授权字段与客户名。 |
| **功能五：会员权益核销 + 线下交付双态审批** | `boss` 发放「2026赛演年卡」（日期选择器+次数 3）→ 核销一次见剩余 2 次与历史 → 「业务→线下业务」从活动库选活动并多选 `zhou` 登记 → 发起结束活动/确认交付（本人不可自审）→ `boss2` 或独立上级审批通过 → 客户侧显已结束/已交付，`zhou` 「我的→线下活动」只读一致且无绩效奖金计算 | 活动库表 `V52` + 管理员 `/activities` 表格导入；Mobile 强选活动与多人多选；`DEC-01` 放开 `FOUNDER`/`ADMIN` 登记与独立复核路由防死锁；核销返页自动刷新。 |
| **功能六：人事合同与真机推送** | `zhou` 访 `/hr` 明确被拒 → `admin` 授合同权限后可查/新增/归档保留历史，清晰展示 30/7/0 天到期提醒 → `zhou` 开启手机与系统通知 → 后台/锁屏收到派发任务与**审批通过**推送并点击直达详情且保留返回栈 | Web 统一外壳保留 `/hr` 明确拒绝视图；`HrConsole` 增加天数徽标与手动触发；`PushRules` 补齐 `REVIEW_APPROVED` 推送；修复 `router.go` 丢失底栏与返回栈。 |

---

## 6. 风险控制与回滚预案

1. **数据库迁移安全**：`V52` 仅新增 3 张活动相关表和 `offline_deliveries.activity_id` 可空列，不触碰存量订单/客户/合同数据；回滚时可通过停用新入口与保留可空列无缝降级，不破坏已有记录。
2. **Web E2E 测试适配**：由于登录入口从 4 套页内登录收敛为统一 `/login` + 左侧栏，且移除 JSON 导入与「更多筛选」折叠，Batch 2 须同步更新 `web/tests/admin/console.spec.ts`、`commerce.spec.ts`、`hr.spec.ts` 与 `web/tests/crm/customer-workspace.spec.ts`，并通过 `test:e2e:legacy` 验证历史路由无影响。
3. **实体机推送环境变量前置**：后端 `PushRules` 修复后，实际手机锁屏收发仍依赖部署环境配置 `PUSH_ENABLED=true`、阿里云移动推送密钥及 APK 打包注入 `pandora_push_app_key`/`secret`；若测试环境未配厂商密钥，应在验收记录中如实区分「代码与站内/任务触发通过」与「云端推送凭据待配」。
4. **批次独立回滚**：Batch 1（后端）在 `activityId` 可空及保留 `POST /api/commerce/imports` 的前提下完全兼容旧版客户端；Batch 2（Web）与 Batch 3（Android）互不阻塞，可按批次独立提交 PR、审阅与回滚。
