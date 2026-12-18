# 客户管理交互重构、多负责人派发与跟进审批技术开发详细文档

> 历史设计，供核对旧实现与迁移使用。当前需求、待办和验收以[方案 v4.0 及其活动规格索引](../方案.md)为准。本文不构成新一轮 UI 或开发授权。

> - **文档定位**：对齐 [统一产品需求规格说明书（方案.md）](../方案.md)、[仓库开发规范（AGENTS.md）](../AGENTS.md) 与 [二期全链路闭环开发方案](phase2-closure-development-plan.md)，作为本次客户管理交互优化、多负责人派发、职务展示及跟进上级审批落地的唯一技术开发与验收依据。
> - **对齐基线**：分支 `feature/116-ocr-lite`，基线提交 `cfb58520a9635de53f9ea227c77f5cb07cbea8eb`，对齐日期 `2026-12-14`（Asia/Shanghai）。
> - **适用范围**：Spring Boot 后端与 Flyway 迁移（`server/`）、Android Flutter 移动端（`mobile/`）、Web 管理端（`web/`）及 OpenSpec 活动变更同步。

---

> [!IMPORTANT]
> 本文档描述**目标技术设计**，不表示相关代码、Flyway 迁移或部署已经完成。文中所列现网路径与行号均基于基线提交 `cfb58520a9635de53f9ea227c77f5cb07cbea8eb` 源码核对；各模块在进入开发与验收前，应以本文档及同步更新后的 OpenSpec 为准。

## 1. 需求总览与现网映射（REQ-01 ~ REQ-08）

本次改造覆盖移动端 7 张核心交互截图及客户派发跟进审批业务闭环，共拆分为 8 个需求项：

| 编号 | 来源 | 需求摘要 | 现网痛点（基线源码） | 目标能力 | 影响范围 |
| --- | --- | --- | --- | --- | --- |
| **REQ-01** | 图 1 | 客户等级仅保留「普通客户」与「VIP客户」，前后端至数据库全链路统一 | 现网固定 5 级枚举 `STANDARD/SILVER/GOLD/BLACK_VIP/STRATEGIC`（[V49](../server/src/main/resources/db/migration/V49__crm_customer_profile_extensions.sql#L9)、[CustomerProfileFields.java](../server/src/main/java/cn/workpanel/module/customer/domain/CustomerProfileFields.java#L18)、[crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart#L45-L56)） | 数据库、域模型、导入导出与全端 UI 统一为 `NORMAL`（普通客户）与 `VIP`（VIP客户），兼容历史审批快照可读展示 | DB、Server、Mobile、Web、OpenSpec |
| **REQ-02** | 图 2 | 分享资料「选择可见资料」按信息块分组，每项以标题展示并支持展开预览再折叠；补充资料、跟进记录、企业联系人保持逐条细粒度授权 | [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L205-L218) 将所有集合、24 个字段与明细混为扁平长列表，选取成本高 | 资料字段收敛为信息块（基础身份、联系方式、商业属性、我方跟进、会员权益），全项支持标题点击展开预览再折叠；联系人/资料/跟进保留总开关+逐条展开折叠 | Mobile（含申请页安全复用）、Server（多负责人字段联动投影） |
| **REQ-03** | 图 3 | 取消授权期限中的「允许委派读取权限」；删除选择同事页「按部门和团队展开选择」提示句 | [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L382-L444) 与 [Grants.vue](../web/src/crm/Grants.vue#L83) 暴露 `delegable` 勾选与提示条 | 全端移除「允许委派读取权限」交互与传参，服务端禁用 `delegable=true`，保留底层路由视图安全兜底至授权创始人；移除冗余提示语 | DB、Server、Mobile、Web、OpenSpec |
| **REQ-04** | 图 4 | 选择员工列表不显示「在职」，改为显示员工「职务」 | `_EmployeePicker` 单选分支硬编码 `'在职'`（[crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L2720-L2751)），多选无副标题；`/api/organization/people` 未返回职务 | 新增可空 `users.job_title` 列，提供三级职务回退 `positionLabel`（自定义职务 → 业务职位 → 系统角色）；员工/同事选择器统一展示职务 | DB、Server、Mobile、Web（管理员维护） |
| **REQ-05** | 图 5 | 客户详情底部删除「业务」和「任务」标签页；跟进页需展示「是谁在跟进」 | [crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart#L842-L855) 底部含 `档案/会员/业务/跟进/任务`；`followups()` 未展示跟进提交人与负责人（L789-L835） | 底部仅保留「档案」、条件「会员」、「跟进」（不破坏线下活动独立页及后端接口）；跟进页顶部显示我方负责人，每条跟进展示跟进人姓名及职务 | Server、Mobile、OpenSpec |
| **REQ-06** | 业务闭环 | 派发客户后员工可写跟进，提交后由直属上一级在「我的 → 审批中心」审核，审核通过后才加入客户跟进记录 | 当前 `POST /customers/{id}/progress` 直接落库 `customer_progress`（[CustomerSharingService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerSharingService.java#L225-L248)），无审批链；客户派发负责人无派生跟进权 | 复用统一审批引擎新增 `CUSTOMER_FOLLOWUP` 类型（`DIRECT_MANAGER` 路由至直属上级），预留附件隔离防清理，审批通过后事务原子写入 `customer_progress`；派发负责人在服务层自动派生基础跟进权限，撤人即时收回 | DB、Server、Mobile、Web、OpenSpec |
| **REQ-07** | 图 6 | 「我方跟进负责人」支持多选 | 当前仅单列 `customers.owner_id`（[V45](../server/src/main/resources/db/migration/V45__customer_profile_contacts.sql#L2)）与单选触发（[crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart#L412)） | 新增 `customer_owners` 关联表并双向兼容 `ownerId`/`ownerName`；表单升级为多选芯片组，筛选/搜索/详情/卡片支持多负责人 | DB、Server、Mobile、Web、OpenSpec |
| **REQ-08** | 图 3 / 图 7 | 删除「加载更多同事」和「加载更多员工」按钮 | `LiveCrmApi._page` 硬编码 `limit: 10`（[crm_live_api.dart](../mobile/lib/features/crm/crm_live_api.dart#L143)），列表依靠按钮翻页 | 移动端新增全量分页拉取能力（`limit=100` 自动迭代拉全）并支持毫秒级本地检索，彻底移除「加载更多同事/员工」按钮，消除 10 人截断缺陷 | Mobile |

---

## 2. 总体架构原则与技术路线选型

### 2.1 兼容性红线与架构守则

1. **模块化单体分层不变**：严格沿用 `Controller（协议与参数绑定） → Application（用例编排、事务、幂等与事件） → Domain（纯校验与权限规则） → Infrastructure（JDBC/PostgreSQL）`，不引入外部工作流引擎或额外中间件。
2. **既有业务零扰动**：
   - **一期业务保护**：任务（`tasks`）、日报（`daily_logs`）、个人待办/日历、AI 办事工作台、AI 地图与长期记忆零修改；任务选人 `PersonPicker` 维持既有规则（是否同步去除其「加载更多成员」作为独立可选优化项，不捆绑破坏主流程）。
   - **会员体系隔离**：`customer_memberships.level`（[V37](../server/src/main/resources/db/migration/V37__customer_membership.sql#L26)）与 `commerce_members.level` 属于商城会员自由文本字段，**严禁**与 `customers.tier`（客户价值等级）混淆或加 enum 约束。
   - **接口与独立入口保护**：仅删除移动端客户详情底部「业务」「任务」标签页；后端 `GET /api/offline-deliveries`、`GET /api/commerce/orders`、`GET /api/customers/{id}/tasks` 及其依赖的 `MyOfflineActivitiesPage`（`/me/activities`）、目录「员工视角」与 Web 管理端继续保持完整可用。
3. **安全与数据权限底线**：
   - 所有人员范围、客户可见字段、跟进记录与附件下载必须在**服务端**校验（禁止仅依赖客户端隐藏）；撤权/移除负责人即时生效。
   - 审批中心严格执行**禁止自审**（`403 SELF_REVIEW`）、**驳回必填原因**（`400 REASON_REQUIRED`）、**并发乐观锁**（`expectedVersion`）与 **Outbox 事务消息通知**（`REVIEW_PENDING` / `REVIEW_APPROVED` / `REVIEW_REJECTED` / `REVIEW_UNASSIGNED`）。

### 2.2 核心技术路线对比与决策

| 决策议题 | 备选方案 A | 备选方案 B（推荐） | 推荐理由与兼容影响 |
| --- | --- | --- | --- |
| **1. 客户等级枚举值** | 保留库内 `STANDARD` 仅改前端中文为「普通客户」，`VIP` 另加或复用 `GOLD` | 新增 Flyway 迁移将 `customers.tier` 规范为 `NORMAL` / `VIP`，历史快照保留中文兼容展示 | 用户明确要求“从前端到数据库存储都改了”；规范枚举消除语义歧义，且 [review_display.dart](../mobile/lib/data/models/review_display.dart#L237-L241) 保留历史旧值兜底展示 |
| **2. 分享信息块模型** | 后端新增 `block:*` 令牌并改写 `customer_share_items` 与视图 | 后端保持 `field:*`/`collection:*`/`contact:*`/`entry:*`/`progress:*` 原子令牌；前端按“信息块”折叠分组并批量勾选展开的原子令牌 | 100% 兼容既有 `effective_customer_grants`、`editable_customer_grants`、`CustomerSharing.project()` 与历史授权窗口，零破坏旧数据 |
| **3. 员工职务来源** | 仅拼接现有 `users.role` 与 `users.business_position` | `users` 表新增可空 `job_title` 列，并由服务端统一输出三级回退 `positionLabel`（`job_title` → `business_position` → `role`） | 既支持企业真实职务（如「高级客户经理」「交互设计师」），又保证所有存量账号开箱即有非空中文职务展示 |
| **4. 多选跟进负责人** | 将 `customers.owner_id` 改为 `text[]` 数组列 | 新增 `customer_owners` 关联表，保留 `customers.owner_id` 作为首位负责人兼容镜像列 | 关联表可建外键、复合主键与索引，支持高效 `EXISTS` 筛选与权限视图联查，同时完全兼容旧版单负责人读取接口 |
| **5. 跟进审批数据存放** | 提交时先插入 `customer_progress` 并加 `status='PENDING'`，所有查询加过滤 | 审核通过前仅存于 `review_requests.candidate`（附件暂存 `customer_progress_pending_attachments`），通过后事务原子写入 `customer_progress` | 与 `TASK_CREATE`、`CUSTOMER_UPDATE` 架构完全一致，从物理上杜绝未过审跟进污染正式表、`last_follow_up_at`、导出与搜索 |
| **6. 取消「加载更多」** | 仅删除按钮并调大单次 `limit`（如 `limit=100`） | 前端封装 `allPeople`/`allEmployees` 自动循环翻页拉取全量（最多 20 页、2,000 人）+ 本地即时搜索 | 后端 `Business.page` 强制 `limit <= 100`；超过页数上限或游标异常时明确报错，不显示残缺名单 |

---

## 3. 分项详细技术设计

### 3.1 REQ-01（图 1）：客户等级简化为普通客户与VIP客户

#### 3.1.1 数据库与历史数据迁移（Flyway `V66`）

- **现状定位**：[V49__crm_customer_profile_extensions.sql](../server/src/main/resources/db/migration/V49__crm_customer_profile_extensions.sql#L9) 定义了未显式命名的内联约束 `ADD tier varchar(32) NOT NULL DEFAULT 'STANDARD' CHECK (tier IN ('STANDARD','SILVER','GOLD','BLACK_VIP','STRATEGIC'))`（PostgreSQL 默认生成约束名通常为 `customers_tier_check`）。
- **安全迁移策略**：
  1. 在 `DO $$ ... END $$;` 块中通过 `pg_constraint` 动态检索挂载在 `customers.tier` 上的 `CHECK` 约束并 `DROP CONSTRAINT`，避免不同环境约束名差异导致迁移报错。
  2. 执行存量数据映射更新：
     - `'STANDARD'` → `'NORMAL'`
     - `'SILVER'`, `'GOLD'`, `'BLACK_VIP'`, `'STRATEGIC'` → `'VIP'`。
  3. 修改默认值：`ALTER TABLE customers ALTER COLUMN tier SET DEFAULT 'NORMAL';`
  4. 新增显式命名约束：`ALTER TABLE customers ADD CONSTRAINT customers_tier_valid CHECK (tier IN ('NORMAL','VIP'));`

#### 3.1.2 后端改动清单

| 类/文件 | 改造点 | 具体实现规范 |
| --- | --- | --- |
| [CustomerProfileFields.java](../server/src/main/java/cn/workpanel/module/customer/domain/CustomerProfileFields.java#L18-L35) | 枚举集合与默认值 | `ENUMS.get("tier")` 改为 `Set.of("NORMAL", "VIP")`; 空串/null 默认值由 `"STANDARD"` 改为 `"NORMAL"` |
| [CustomerTransferService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerTransferService.java#L20-L30) | 导入导出标签与模板 | `IMPORT_LABELS.get("tier")` 改为 `Map.of("普通客户", "NORMAL", "普通", "NORMAL", "VIP客户", "VIP", "VIP", "VIP")`（导入前对文本做 `strip()` 且兼容英文大小写 `"normal"`/`"vip"`）；模板示例行 `"金卡"` 改为 `"VIP客户"`；**导出**建议同步将 `tier` 翻译为中文 `"普通客户"`/`"VIP客户"`（或按导出契约保持一致） |
| [JdbcCustomerRepository.java](../server/src/main/java/cn/workpanel/module/customer/infrastructure/JdbcCustomerRepository.java#L73-L75) | 目录与导出筛选 | 自动读取 `CustomerProfileFields.ENUMS.get("tier")`，无需硬编码改动；传入旧值（如 `GOLD`）返回 `400 INVALID_FILTER` |
| 场景种子与集成测试 | 种子与断言同步 | 不修改已发布的 `scenario-annual2026/V7__maintained_customer_and_employee_records.sql`，在场景迁移回调内将旧高阶等级转换为 `VIP` 并补齐负责人；同步更新 `CustomerIntegrationTest.java`、`CustomerMigrationUpgradeTest.java`、`CustomerSharingTest.java` |

#### 3.1.3 移动端与 Web 端改动清单

- **移动端表单与筛选（[crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart#L45-L56)）**：
  - 将 `_profileFields` 中 `'tier'` 的 `choices` 修改为 `{'NORMAL': '普通客户', 'VIP': 'VIP客户'}`。
  - **新建客户表单默认值**：`tier` 默认初始化为 `'NORMAL'`；底部弹窗 `PremiumDropdownField` 在编辑/新建时直接提供「普通客户」「VIP客户」两项单选（不显示多余「未选择」空项，对齐图 1 诉求）；列表筛选弹窗（[crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L372-L420)）继续保留 `'全部'` 选项。
- **移动端统一等级映射工具**：
  - 消除 [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L1051-L1096) 中 `_DirectoryCustomerCard` 的重复硬编码 `_tierLabels`，统一复用常量映射：`NORMAL -> '普通客户'`、`VIP -> 'VIP客户'`；`_ribbonColor` 与 `_tierPill` 对 `VIP` 使用金色高亮标识（`CrmTone.yellow`），`NORMAL` 使用常规浅底样式。
- **历史审批快照兼容（[review_display.dart](../mobile/lib/data/models/review_display.dart#L237-L241)）**：
  - `_customerChangeValue()` 主映射为 `{'NORMAL': '普通客户', 'VIP': 'VIP客户'}`，同时保留旧枚举只读回退映射：`STANDARD -> '普通客户（历史：标准）'`、`SILVER/GOLD/BLACK_VIP/STRATEGIC -> 'VIP客户（历史：银卡/金卡/黑卡/战略）'`，保证已归档审批记录可读不报裸英文。
- **移动端测试同步**：更新 [crm_release_entry_test.dart](../mobile/test/crm_release_entry_test.dart#L535) 与 [review_notification_display_test.dart](../mobile/test/review_notification_display_test.dart#L25)。
- **Web 管理端同步（[contract.ts](../web/src/crm/contract.ts#L7)）**：`options.tier` 改为 `{ NORMAL: '普通客户', VIP: 'VIP客户' }`，[Directory.vue](../web/src/crm/Directory.vue)、[Detail.vue](../web/src/crm/Detail.vue)、[ProfileEditor.vue](../web/src/crm/ProfileEditor.vue) 均自动消费该字典。

---

### 3.2 REQ-02（图 2）：分享资料「选择可见资料」信息块化与折叠预览

#### 3.2.1 设计边界与底层令牌兼容性

后端 `POST /api/customers/{id}/sharing`、表 `customer_share_items` 及视图 `effective_customer_grants`、`editable_customer_grants` 继续使用**原子资源令牌**（`field:*`、`collection:*`、`contact:*`、`entry:*`、`progress:*`）。移动端在前端完成“信息块”聚合展示与批量勾选映射，带来三重收益：

1. **零破坏后端投影**：[CustomerSharing.java](../server/src/main/java/cn/workpanel/module/customer/domain/CustomerSharing.java#L27-L36) 的 `project()` 与搜索字段权校验无需引入两套授权语义。
2. **历史分享记录回显无损**：已存在的细粒度授权记录可准确反映在对应信息块的选中计数中（如“部分选中 2/4”或全选）。
3. **四大核心区块完全保留**：基础资料按信息块收敛；**企业联系人、补充资料、跟进记录**原样保留总开关 + 逐条独立授权，且所有项均支持“标题展开预览 → 再点击折叠”。

#### 3.2.2 信息块与原子资源完整映射表

| 分区 | 信息块标题（折叠行主标题） | 勾选后映射的原子令牌（按客户存在字段过滤） | 展开后预览内容 |
| --- | --- | --- | --- |
| **一、基础资料（按信息块）** | `基础身份信息` | 通用：`field:name`, `field:kind`, `field:status`<br>个人追加：`field:gender`, `field:birthDate`<br>企业追加：`field:creditCode`, `field:industry`, `field:companyScale`, `field:website`, `field:companyProfile` | 逐行展示本块已填字段名与当前值（未填写项显示「未填写」） |
| | `联系方式与地址` | `field:phone`, `field:email`, `field:wechat`, `field:address` | 展示电话、邮箱、微信号、地址当前值 |
| | `商业属性与备注` | `field:source`, `field:tier`, `field:lifecycleStage`, `field:tags`, `field:externalId`, `field:note` | 展示来源、等级（中文）、阶段、标签、外部编号、备注 |
| | `我方跟进信息` | `field:ownerName`, `field:ownerId`, `field:lastFollowUpAt` | 展示我方全部跟进负责人姓名与最近跟进时间 |
| | `会员权益信息`（仅客户含会员数据时展示） | `collection:memberSummary`, `collection:memberHistory` | 说明：勾选包含会员金额摘要与权益流水明细；展示当前权益总额/已用/余额摘要 |
| | `允许登记会员消费`（独立敏感开关） | `collection:memberDebit` | 展开提示说明：「仅授予登记消费扣减权限，不与只读金额默认捆绑」（遵守最小权限原则） |
| **二、企业联系人（原样保持逐条）** | `全部企业联系人`（企业客户有联系人时显示） | `field:contacts` | 展开提示：「授予当前及未来新增的全部企业联系人查看权限」 |
| | `联系人 · <姓名>`（逐条） | `contact:<id>` | 展开显示职务、决策角色、电话、邮箱、微信、备注 |
| **三、补充资料（原样保持逐条）** | `全部补充资料` | `collection:entries` | 展开提示：「授予当前及后续新增的全部补充资料查看权限」 |
| | `资料 · <标题>`（逐条） | `entry:<id>` | 展开显示资料正文与最近更新时间 |
| **四、跟进记录（原样保持逐条）** | `全部跟进记录` | `collection:progress` | 展开提示：「授予当前及后续新增的全部已通过跟进记录查看权限」 |
| | `跟进 · <阶段> · <日期>`（逐条） | `progress:<id>` | 展开显示跟进人（姓名+职务）、跟进方式、下次跟进时间、正文、附件数量 |

> [!NOTE]
> **后端联动微调**：当多负责人上线后（见 REQ-07），[CustomerSharing.java](../server/src/main/java/cn/workpanel/module/customer/domain/CustomerSharing.java#L27-L36) 的 `project()` 方法需在 `grants.contains("field:ownerName")` 时同时透出 `owners` 列表；在 `grants.contains("field:ownerId")` 时同时透出 `ownerIds` 列表，确保信息块授权与多负责人展示一致。

#### 3.2.3 移动端折叠交互组件规范（`crm_live_sharing.dart` & `crm_live_access.dart`）

1. **交互解耦（防误触）**：在 `_SharePage`（[crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart)）中新增 `_ExpandableShareItem` 组件：
   - 左侧 `Checkbox`（宽度 `44dp` 热区）：仅触发该信息块（批量增删其包含的原子令牌）或单条资源的勾选状态。
   - 中间主区域（标题 + 选中状态副标题如 `已选 4/4 项` 或 `未展开`）+ 右侧旋转箭头图标（`Icons.expand_more`）：点击切换 `expanded` 状态，通过 `AnimatedCrossFade` 展开/折叠明细预览卡片。
   - **全选与总开关联动**：当勾选 `全部企业联系人`、`全部补充资料` 或 `全部跟进记录` 时，UI 可在对应单条项展示「已由全部权限覆盖」提示，避免用户重复勾选；取消总开关时保留其独立勾选状态。
2. **员工读取权限申请页同步（[crm_live_access.dart](../mobile/lib/features/crm/crm_live_access.dart#L54-L146)）**：
   - `_AccessApplication` 同步按上述信息块（基础身份、联系方式、商业属性、我方跟进、会员权益）+ 全部补充资料/全部跟进记录分组展示（不含 `collection:memberDebit` 和具体单条 ID，与 `CustomerSharing.requestable` 一致）。
   - **未授权防泄露红线**：员工在申请页面点击标题展开时，**严禁请求或显示任何客户字段实际内容**，仅展示该信息块包含的**字段名称清单**（例如展开「联系方式与地址」仅显示：`包含字段：联系电话、联系邮箱、微信号、地址`）。

---

### 3.3 REQ-03 & REQ-08（图 3 & 图 7）：移除委派权限、提示语与「加载更多」按钮

#### 3.3.1 彻底移除「允许委派读取权限」

- **移动端（[crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L382-L388)）**：
  - 删除 `bool delegable = false;` 状态变量与 `CheckboxListTile(title: Text('允许委派读取权限'))` 组件。
  - `save()` 调用 `POST /customers/:id/sharing` 时不再发送 `delegable`（或统一不传递）。
  - 底部「共享记录」区域不再显示委派状态标签。
- **Web 端（[Grants.vue](../web/src/crm/Grants.vue#L15,L37,L49,L53,L83)）**：删除 `delegable` 状态、复选框及提交载荷字段。
- **后端与数据库兼容处置**：
  - `CustomerSharingService.share(...)`（[CustomerSharingService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerSharingService.java#L200-L219)）：`Db.fields` 仍暂允许接收 `delegable` 字段以保持老版本客户端请求体向后兼容，但若传入 `delegable == true` 则直接抛出 `400 DELEGATION_DISABLED`（「系统已关闭委派读取权限」）；缺省或 `false` 时固定按 `false` 落库。
  - Flyway `V66`：将历史 `customer_share_windows` 中 `delegable = true` 的记录清洗为 `false`，并添加 `CHECK (NOT delegable)`；**保留 `delegable` 列本身**，避免破坏 [V54](../server/src/main/resources/db/migration/V54__customer_review_teams.sql#L20-L44) 中视图 `current_customer_share_items` 与函数 `customer_delegation_source` 的 DDL 依赖。
  - **审批路由影响验证**：经核查 [V54](../server/src/main/resources/db/migration/V54__customer_review_teams.sql#L76-L91) 视图 `customer_review_routes`：
    - 当 `delegable` 恒为 `false` 时，非创始人的客户服务团队主负责人（`lead`）不再满足 `customer_delegation_source(...) IS NOT NULL`，因此员工发起的 `CUSTOMER_ACCESS`（客户读取申请）将自动、确定地交由 `customer_review_teams.founder_id`（绑定的授权创始人）审核，**不会造成无审核人或死锁**。
    - `CUSTOMER_UPDATE` 与 `CUSTOMER_ENTRY_UPDATE` 校验的是 `editable_customer_grants`，与 `delegable` 无关，原有路由行为不受影响。

#### 3.3.2 移除「按部门和团队展开选择」提示条

- 删除 [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L444) 的 `crmHint('按部门和团队展开选择')`。
- 删除 [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart) 中 `_EmployeePicker` 对应的 `crmHint('按部门和团队展开选择')`。

#### 3.3.3 删除「加载更多同事」与「加载更多员工」并全量加载

- **根因诊断**：[LiveCrmApi._page](../mobile/lib/features/crm/crm_live_api.dart#L143) 硬编码 `limit: 10`，而后端 `Business.page` 单页最大允许 `limit = 100`；若仅删除 UI 按钮而保留 `limit: 10`，当组织人数 > 10 时后续同事将永久不可选。
- **全量拉取方案**：
  1. 在 `LiveCrmApi`（[crm_live_api.dart](../mobile/lib/features/crm/crm_live_api.dart)）新增全量拉取方法 `allPeople({bool includeInactive = false})` 与 `allEmployees({bool activeOnly = true})`：
     - 内部以 `limit = 100`、`search = ''` 从 `cursor = 0` 循环请求 `GET /organization/people` 或 `GET /offline-deliveries/employees`，按 `id` 去重合并直至 `nextCursor == null`（加防御性安全上限 `maxPages = 20`，即最多 2,000 人，超限明确提示而非死循环）。
     - 若仅面向全公司管理员/创始人选人，也可直接调用已无 100 人上限的 `GET /api/organization`（[OrganizationApplicationService.java](../server/src/main/java/cn/workpanel/module/organization/application/OrganizationApplicationService.java#L26-L31)）一次获取 `users` 全量数组（注意：非全局角色调用 `/api/organization` 会按汇报/部门范围裁剪，而选同事/选负责人的发起方在 CRM 场景下通常为创始人；采用 `limit=100` 自动翻页可同时兼容不同接口与权限范围）。
  2. `_SharePage` 与 `_EmployeePicker` 加载完成后一次性渲染完整组织树，**彻底删除 `CrmButton('加载更多同事', ...)` 与 `CrmButton('加载更多员工', ...)`**。
  3. 顶部搜索框改为对内存全量列表做防抖（150ms）本地实时过滤（支持匹配姓名、职务 `positionLabel`、部门名、团队名），既免除输入卡顿与反复网络请求，又确保 `OrganizationDirectory` 的 `showCounts` 恒为 `true`，各部门/团队人数角标立即可见且准确。
  4. **附带范围说明**：非 CRM 模块的通用任务选人弹窗 `PersonPicker`（[form_page.dart](../mobile/lib/features/common/form_page.dart#L2490)）目前有「加载更多成员」（`limit=30`），本次不改动一期任务模块契约；如需统一全端体验，可在后续批次按相同 `limit=100` 全量拉取思路独立优化。

---

### 3.4 REQ-04（图 4）：选择员工显示职务（替代「在职」）

#### 3.4.1 数据库与职务回退模型

1. **数据库变更（Flyway `V66`）**：
   - 在 `users` 表新增列：`ALTER TABLE users ADD COLUMN job_title varchar(64);`（可空；约定入库前 `strip()`，禁止控制字符，空串存为 `NULL`）。
2. **统一职务计算规则（后端新建领域工具类 `EmployeePosition.java`）**：
   - 优先级 1：若 `users.job_title` 非空，直接返回 `job_title`（如「高级客户经理」「UI 设计师」）。
   - 优先级 2：否则读取 `users.business_position`（[V36](../server/src/main/resources/db/migration/V36__employee_business_position.sql#L2-L4)）：`GENERAL_MANAGER` → `"总经理"`，`DEPUTY_GENERAL_MANAGER` → `"副总经理"`。
   - 优先级 3：否则回退 `users.role`：`FOUNDER` → `"创始人"`，`ADMIN` → `"管理员"`，`DIRECTOR` → `"部门负责人"`，`LEADER` → `"团队负责人"`，`EMPLOYEE` → `"员工"`。

#### 3.4.2 后端接口增量字段（向后兼容）

| 接口 | 仓储与方法 | 新增查询列与返回字段 |
| --- | --- | --- |
| `GET /api/organization`<br>`GET /api/organization/people` | [OrganizationRepository.java](../server/src/main/java/cn/workpanel/module/organization/infrastructure/OrganizationRepository.java#L43-L54) | SQL 补充 `u.business_position, u.job_title`；返回 DTO 增加 `"businessPosition"`, `"jobTitle"`, `"positionLabel"`（由 `EmployeePosition.label(...)` 生成） |
| `GET /api/offline-deliveries/employees` | [DeliveryRepository.java](../server/src/main/java/cn/workpanel/module/delivery/infrastructure/DeliveryRepository.java#L59-L67) | SQL 补充 `u.role, u.business_position, u.job_title`；返回 DTO 增加 `"role"`, `"businessPosition"`, `"jobTitle"`, `"positionLabel"` |
| `GET /api/admin/console/employees`<br>`POST /api/admin/console/employees`<br>`POST /api/admin/console/employees/{id}/revisions` | [AdminConsoleRepository.java](../server/src/main/java/cn/workpanel/module/organization/infrastructure/AdminConsoleRepository.java#L21-L42)<br>[EmployeeProvisioning.java](../server/src/main/java/cn/workpanel/module/organization/domain/EmployeeProvisioning.java) | 管理员开通或编辑员工时支持可选维护 `jobTitle`（最长 64 字符），查询返回 `job_title` 与 `positionLabel`，并在审计记录 `EMPLOYEE_PROVISIONED`/`ADMIN_EMPLOYEE_UPDATED` 中留痕 |

#### 3.4.3 移动端与 Web 改造

- **移动端 `_EmployeePicker`（[crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L2720-L2751)）**：
  - 新增本地兜底解析函数 `_position(CrmRow row)`：优先取 `row['positionLabel']`，缺失时按 `jobTitle` → `businessPosition` → `role` 中文映射，最终兜底 `'员工'`（**绝不显示 `'在职'`**）。
  - 单选行：`_tile(crmValue(row, 'name'), _positionLabel(row), ...)`。
  - 多选行：`CheckboxListTile` 补充 `subtitle: Text(_positionLabel(row))`。
- **移动端 `_SharePage` 同事选择器（[crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L445-L484)）**：
  - 同事已按部门与团队折叠节点归组，行内 `subtitle` 从重复的 `'$department / $team'` 优化为 `_positionLabel(row)`，界面清爽且信息互补。
- **测试边界提醒**：[crm_release_entry_test.dart](../mobile/test/crm_release_entry_test.dart#L565) 校验的是员工目录卡片（`_DirectoryEmployeeCard`）的状态标签 `'在职'`，改造时严禁误改员工在职状态卡片，仅修改「选择员工/同事」选择器。
- **Web 管理端**：[AdminConsole.vue](../web/src/console/AdminConsole.vue) 员工管理表单新增「职务（可选，如：客户经理）」输入框，列表展示 `positionLabel`。

---

### 3.5 REQ-05（图 5）：客户详情删减「业务/任务」标签页与跟进人显示

#### 3.5.1 移动端客户详情标签页精简

- **改造位置**：[crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart#L842-L855)（`_CustomerContentState.build`）。
- **改前标签**：`['档案', (条件)'会员', (条件)'业务', '跟进', '任务']`。
- **改后标签**：仅保留 `['档案', (条件)'会员', '跟进']`；删除 `'业务'` 与 `'任务'` 两个标签项。
- **死代码与复用安全核查**：
  - 可在确认无其他引用后清理 `crm_live_customer.dart` 内专属私有组件 `_LinkedTask`、`businessTab` 状态与 `business()` 方法；
  - **严禁删除** `_Records`、`MyOfflineActivitiesPage`（`/me/activities`）、`_Directory` 的「员工视角」（[crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L599-L605)）以及后端 `/api/offline-deliveries`、`/api/commerce/orders`、`/api/customers/{id}/tasks` 等接口，确保现有线下业务、商城订单与任务标签关联能力完全无损；
  - **Q-02**：彻底删除移动客户详情的参与登记及专属逻辑，不提供任何替代入口。

#### 3.5.2 跟进页显示「是谁在跟进」

1. **后端联查返回跟进人与审核人信息（[JdbcCustomerRepository.java](../server/src/main/java/cn/workpanel/module/customer/infrastructure/JdbcCustomerRepository.java#L222-L238,L284-L290)）**：
   - `progress(...)` 与 `progressEntry(...)` SQL 改为关联员工表与审核人表：
     ```sql
     SELECT p.*,
            u.name AS actor_name,
            u.role AS actor_role,
            u.business_position AS actor_business_position,
            u.job_title AS actor_job_title,
            appr.name AS approved_by_name
     FROM customer_progress p
     LEFT JOIN users u ON u.company_id = p.company_id AND u.id = p.actor_id
     LEFT JOIN users appr ON appr.company_id = p.company_id AND appr.id = p.approved_by
     WHERE p.company_id = ? AND p.customer_id = ?
     ORDER BY p.created_at DESC, p.id
     ```
   - 映射输出新增字段：`actorName`、`actorPosition`（通过 `EmployeePosition.label(...)` 生成）、`reviewRequestId`、`approvedBy`、`approvedByName`、`approvedAt`。
2. **移动端跟进页布局升级（[crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart#L789-L835)）**：
   - **顶部「当前跟进负责人」卡片**：读取客户 `owners`（或兜底 `ownerName`），明确展示负责跟进该客户的我方员工列表（姓名 + 职务，多人以芯片或顿号展示；未指定时提示「暂未指派跟进负责人」）。
   - **每条正式跟进卡片**：头部右侧/副行醒目展示「跟进人：`<actorName>`（`<actorPosition>`）」及提交时间；底部如有 `approvedByName` 可用浅灰小字标注「审批人：`<approvedByName>`」。
   - **待审核/已驳回跟进专区**：紧接「跟进记录」上方或折叠展示当前用户（或创始人查看全部）的待审核/已驳回跟进申请，点击直达 `/me/reviews/:reviewId`（详见 REQ-06）。

---

### 3.6 REQ-06：派发客户 → 写跟进 → 上一级审批中心审核 → 入库跟进记录

#### 3.6.1 业务全链路时序与状态机

```mermaid
sequenceDiagram
    autonumber
    participant F as 创始人
    participant S as 客户/权限服务
    participant E as 员工(被派发/获授权)
    participant R as 审核服务(Review)
    participant O as Outbox/推送
    participant M as 直属上一级(审批中心)

    F->>S: 1. 创建/编辑客户指定我方跟进负责人(多选)
    S->>S: 写入 customer_owners + 同步 owner_id
    Note over S,E: 员工自动获得客户基础读取与写跟进权限<br/>(敏感资料/联系人/金额仍需分享授权)

    E->>S: 2. POST /api/customers/{id}/progress (写跟进+附件)
    S->>S: 校验权限、附件归属与未占用
    alt 提交人 == FOUNDER
        S->>S: 免审原子写入 customer_progress + 绑定附件 + 更新 last_follow_up_at
        S-->>E: 201 APPROVED (正式跟进)
    else 提交人 != FOUNDER (普通员工/团队长/总监)
        S->>S: 写入 customer_progress_pending_attachments 预留附件
        S->>R: 创建审核单 kind=CUSTOMER_FOLLOWUP (mode=DIRECT_MANAGER)
        R->>R: 解析 reporting_relations 直属上级 (缺失走 company_review_fallbacks)
        R->>O: 同事务写入 outbox_events (REVIEW_PENDING)
        S-->>E: 202 PENDING_REVIEW (返回 reviewId 与审核人信息)
    end

    O-->>M: SSE / Push 通知与「我的 -> 审批中心」红点待办
    M->>R: 3. 打开 /me/reviews/{id} 查看跟进内容与附件
    alt 审核通过 (POST /reviews/{id}/decision approve=true)
        R->>R: 校验非自审(403) + 待审态 + 直属/后备权限
        R->>S: CustomerFollowupRevision.apply()
        S->>S: 校验客户 ACTIVE + 以原申请人 actor_id 插入 customer_progress<br/>迁移 pending 附件至正式表 + 更新 last_follow_up_at
        R->>O: 写入 REVIEW_APPROVED 通知提交员工
        R-->>M: 200 APPROVED
    else 审核驳回 (approve=false, 必填 reason)
        R->>S: 清理 customer_progress_pending_attachments 释放附件
        R->>O: 写入 REVIEW_REJECTED 通知提交员工
        R-->>M: 200 REJECTED (不写入 customer_progress)
    end
```

```mermaid
stateDiagram-v2
    [*] --> PENDING : 员工提交跟进 (CUSTOMER_FOLLOWUP)
    PENDING --> APPROVED : 直属上一级审批通过<br/>写入 customer_progress + 迁移附件
    PENDING --> REJECTED : 直属上一级驳回(必填原因)<br/>释放 pending 附件
    PENDING --> SUPERSEDED : 员工主动撤回<br/>释放 pending 附件
    APPROVED --> [*]
    REJECTED --> [*]
    SUPERSEDED --> [*]
```

#### 3.6.2 「派发客户」与跟进权限闭环设计

- **现状缺口**：现网 [JdbcCustomerRepository.java](../server/src/main/java/cn/workpanel/module/customer/infrastructure/JdbcCustomerRepository.java#L50-L57) 与 [CustomerSharingService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerSharingService.java#L77-L102) 仅认 `effective_customer_grants` / `editable_customer_grants`，**指定 `ownerId` 并不会授予员工查看客户或写跟进的权限**。
- **打通方案（最小权限派生 + 撤人即时收回）**：
  1. 在数据库（或等价联合视图）中，当在职员工（`status='ACTIVE' AND NOT must_change_password`）存在于 `customer_owners` 时，系统自动为其派生以下**最小基础权限集合**（**只读客户基础身份 + 可写跟进**，绝不自动泄露联系方式、企业联系人、敏感补充资料、会员余额或消费权限）：
     - `field:name`、`field:kind`、`field:status`、`field:ownerId`、`field:ownerName`、`field:lastFollowUpAt`、`collection:progress`。
  2. `customer_read_grants` 合并显式读取授权和 `active_customer_owners` 派生集合，供目录、详情和正式附件读取使用。提交及批准均复核负责人或有效跟进授权，不扩大资料编辑、活动、任务或会员范围。
  3. **撤人即时生效**：当创始人从「我方跟进负责人」移除该员工且其无其他显式分享授权时，派生权限立即消失，客户立即从该员工目录不可见且无法继续写跟进或下载历史附件。
  4. **敏感信息按需加授**：若创始人希望负责人查看客户电话、联系人、补充资料或会员金额，仍在「分享资料」中按信息块勾选授权，两套机制完美正交叠加。

#### 3.6.3 审批引擎与存储扩展设计

1. **数据库变更（Flyway `V66`）**：
   - **扩展审批类型约束**：更新 `review_requests` 表的 `review_requests_kind_valid` CHECK 约束，在既有 19 个类型基础上追加 `'CUSTOMER_FOLLOWUP'`。
   - **`customer_progress` 增补审批溯源列（全可空，兼容历史直写数据）**：
     - `review_request_id text UNIQUE REFERENCES review_requests(id)`
     - `approved_by text REFERENCES users(id)`
     - `approved_at timestamptz`
   - **新增待审附件预留表 `customer_progress_pending_attachments`**：
     - 列：`company_id text NOT NULL`、`review_request_id text NOT NULL REFERENCES review_requests(id) ON DELETE CASCADE`、`attachment_id text NOT NULL UNIQUE REFERENCES attachments(id)`、`created_at timestamptz NOT NULL DEFAULT now()`。
     - 主键：`PRIMARY KEY (company_id, review_request_id, attachment_id)`，并建立按 `attachment_id` 查询的索引（唯一约束已自带索引）。

2. **路由与策略规则（[ReviewPolicy.java](../server/src/main/java/cn/workpanel/module/review/domain/ReviewPolicy.java#L10-L19)）**：
   - `CUSTOMER_FOLLOWUP` **不加入** `ReviewPolicy.customerChange(kind)`（后者专用于走 `customer_review_teams` 的 `CUSTOMER_UPDATE`/`CUSTOMER_ENTRY_UPDATE`/`CUSTOMER_ACCESS`）。
   - `ReviewPolicy.mode(applicant, "CUSTOMER_FOLLOWUP")`：
     - 非 `FOUNDER` 返回 `"DIRECT_MANAGER"` → 由 `ReviewRoutingService` 自动解析 `reporting_relations` 中的**直属上一级**；若无直属上级或上级未改密/离职，自动走 `company_review_fallbacks` 兜底；若仍无合格审核人，自动写入 `review_routing_incidents` 并发送 `REVIEW_UNASSIGNED` 通知管理员配置。
     - `FOUNDER` 返回 `null`（免审直存）。

3. **提交、审核、驳回与撤回核心逻辑**：
   - **提交跟进（[CustomerSharingService.addProgress](../server/src/main/java/cn/workpanel/module/customer/application/CustomerSharingService.java#L225-L248)）**：
     - 强制校验 `Idempotency-Key`（格式 `[A-Za-z0-9:_.-]{1,128}`）、客户未归档（`409 CUSTOMER_ARCHIVED`）、`canAppendProgress == true`、字段长度与枚举（`followUpType`、`nextFollowUpAt`、`stage`、`note`）、附件最多 5 份且属于本人未占用私有文件。
     - **非创始人分支**：
       1. 构造 `candidate` JSON：
          ```json
          {
            "title": "客户跟进审核 · 栖岸空间设计有限公司",
            "customerId": "cus_xxx",
            "customerName": "栖岸空间设计有限公司",
            "stage": "方案报价沟通",
            "followUpType": "VISIT",
            "nextFollowUpAt": "2026-12-20T06:00:00Z",
            "note": "已确认预算与排期...",
            "attachmentIds": ["att_1", "att_2"],
            "attachments": [{"id": "att_1", "filename": "报价单.pdf", "size": 102400}]
          }
          ```
       2. 构造 `before_value`：`{"customerId": "cus_xxx", "customerName": "栖岸空间设计有限公司"}`。
       3. 调用 `reviews.create(a, "CUSTOMER_FOLLOWUP", customerId, 0, before, candidate, "提交客户跟进记录")` 创建审批单，获得 `reviewId`。
       4. 将 `attachmentIds` 插入 `customer_progress_pending_attachments`（复用 `CustomerProgressAttachmentRepository` 原子占用检查，防止同一附件并发绑定其他任务或合同）。
       5. 返回响应（HTTP `202 Accepted`）：`{"status": "PENDING_REVIEW", "reviewId": "...", "customerId": "...", "reviewerId": "...", "reviewerName": "...", "reviewerConfigured": true}`。
   - **审批执行器（新增 `CustomerFollowupRevision.java` 实现 `ReviewedRevisionApplication`）**：
     - 注册 `kinds() = Set.of("CUSTOMER_FOLLOWUP")`，并在 [ReviewApplicationService.java](../server/src/main/java/cn/workpanel/module/review/application/ReviewApplicationService.java#L20) 的 `SUPPORTED_KINDS` 与 [ReviewRepository.lockCustomerDecision](../server/src/main/java/cn/workpanel/module/review/infrastructure/ReviewRepository.java#L121-L127) 中纳入 `'CUSTOMER_FOLLOWUP'`（锁定客户防并发归档竞争）。
     - `apply(...)` 在 `@Transactional(propagation = Propagation.MANDATORY)` 内执行：
       1. `sharing.lock(applicant, customerId)` 校验客户非 `ARCHIVED`（已归档抛 `409 CUSTOMER_ARCHIVED`）。
       2. **以原提交员工 `applicant`（而非审批人 `approver`）为 `actor_id`** 调用仓储插入 `customer_progress`，并写入 `review_request_id`、`approved_by = approver.id()`、`approved_at = now()`。
       3. 将 `customer_progress_pending_attachments` 中关联的附件原子迁移到 `customer_progress_attachments`（校验附件仍有效）并删除 pending 占位记录。
       4. 更新 `customers.last_follow_up_at = greatest(last_follow_up_at, created_at)` 并写审计 `CUSTOMER_PROGRESS_ADDED`。
   - **驳回与撤回**：
     - 驳回（`approve == false`）由 `ReviewPolicy.reason` 强制校验驳回理由非空（`400 REASON_REQUIRED`），在 `ReviewApplicationService.decide` 驳回分支删除 `customer_progress_pending_attachments` 释放附件，`customer_progress` 保持零写入。
     - 撤回：扩展 `POST /api/reviews/{id}/withdraw-customer`（或 `ReviewApplicationService.withdrawCustomer`）允许申请人撤回 `PENDING` 的 `CUSTOMER_FOLLOWUP`，同步作废 pending 步骤并删除 `customer_progress_pending_attachments`。

4. **附件安全隔离与审批人权限边界**：
   - `CustomerProgressAttachmentRepository.bound(company, attachment)` 必须将 `customer_progress_pending_attachments` 计入“已绑定”，从而天然受 `StorageCleanup`、`TaskAttachments`、`HrRepository` 保护，防止审批期间临时清理误删。
   - `CustomerProgressAttachmentAccess.requireRead(actor, attachment)`（[CustomerProgressAttachmentAccess.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerProgressAttachmentAccess.java#L23-L39)）增加 `pendingProgress` 分支：仅允许**申请人本人、该审批单当前/历史审批步骤的 `reviewer_id`、或本公司 `FOUNDER`/`ADMIN`** 下载预览；无关员工即使猜到 `attachmentId` 也返回 `404`。
   - **不扩大客户主档权限**：直属上一级在审批中心查看 `CUSTOMER_FOLLOWUP` 审批单时，只看到该条跟进提交内容与随附附件，**不自动获得**客户敏感档案字段的读取权。

5. **待审核与已驳回跟进查询**：
   - 在 `GET /api/customers/{id}`（[CustomerSharingService.detail](../server/src/main/java/cn/workpanel/module/customer/application/CustomerSharingService.java#L90-L122)）响应新增 `pendingProgress` 字段（返回当前用户发起的 `PENDING` / 近 30 天 `REJECTED` 跟进摘要；`FOUNDER` 可见本客户全部待审跟进）：
     - 字段包括：`reviewId`, `customerId`, `actorId`, `actorName`, `actorPosition`, `stage`, `followUpType`, `nextFollowUpAt`, `note`, `attachments`, `status`（`PENDING`/`REJECTED`）, `reviewerId`, `reviewerName`, `rejectReason`, `createdAt`。
   - 保持历史 `CUSTOMER_PROGRESS` 的审核状态同步：`ReviewRepository.list`（`GET /api/reviews`）与 `NotificationQueryService` 自动兼容 `CUSTOMER_FOLLOWUP`，其中 `title` 直接读取 `candidate->>'title'`（`客户跟进审核 · <客户名>`）。

#### 3.6.4 移动端与 Web 端改造清单

- **移动端写跟进表单（`_FollowupForm` in [crm_live_sharing.dart](../mobile/lib/features/crm/crm_live_sharing.dart#L682-L1029)）**：
  - 当 `!widget.scope.founder` 时，副标题由 `'即时保存，不修改客户正式档案'` 改为 `'提交后由直属上级审核，通过后加入跟进记录'`；按钮文案由 `'保存跟进'` 改为 `'提交审核'`。
  - [LiveCrmApi.addProgress](../mobile/lib/features/crm/crm_live_api.dart#L300-L301) 兼容解析 `200/201/202` 响应，判断 `res['status'] == 'PENDING_REVIEW'` 时弹出明确反馈：「已提交给 `<reviewerName>` 审核，可在「我的 → 审批中心」查看进度」，并刷新客户详情 `pendingProgress`。
- **移动端审批中心适配**：
  - [Dashboard `ProfilePage`](../mobile/lib/features/dashboard/dashboard_pages.dart#L330-L336) 入口（「我的」→「审批中心」/「我的申请」）与红点角标无需改动即可统计 `CUSTOMER_FOLLOWUP` 待处理数。
  - [repository.dart](../mobile/lib/data/repositories/repository.dart#L638-L709)：`_record()` 对 `CUSTOMER_FOLLOWUP` 映射 `reviewKind = 'CUSTOMER_FOLLOWUP'`，`Record.title` 取服务端返回标题（缺失时兜底 `'客户跟进审核'`）。
  - [review_display.dart](../mobile/lib/data/models/review_display.dart#L89-L226)：`reviewSnapshotText()` 新增 `CUSTOMER_FOLLOWUP` 格式化分支，按序输出：`客户名称`、`跟进阶段`、`跟进方式`（枚举转中文：电话/微信/拜访/宴请/活动/回访/其他）、`下次跟进时间`（上海时间格式化）、`跟进说明`、`附件数量`。
  - [detail_pages.dart](../mobile/lib/features/common/detail_pages.dart#L1383-L1552)：
    - `ListPage('reviews')` 可选在状态筛选芯片旁补充审批分类筛选（含「客户跟进」）；
    - `DetailPage('reviews', id)` 因 `baseVersion == 0` 自动沿用 `creating` 布局（隐藏空「申请前内容」卡片），并在 `CUSTOMER_FOLLOWUP` 分支新增**待审附件预览与下载入口**（调用既有附件下载器，受服务端 `CustomerProgressAttachmentAccess` 权限校验保护）；
    - 点击「通过」或「驳回（必填原因）」直接复用 `POST /api/reviews/{id}/decision`。
- **Web 端同步与特别注意事项**：
  - 保持 Web `/crm*` 旧深链重定向至 `/items`。实际入口为 [AdminConsole.vue](../web/src/console/AdminConsole.vue) 的员工管理和「申请与审核」；保留的 CRM 组件只做契约兼容，不恢复菜单或独立路由。
  - [Reviews.vue](../web/src/crm/Reviews.vue#L7,L28,L34-L38,L42)：新增 `CUSTOMER_FOLLOWUP` 展示分支，格式化跟进字段并支持撤回与决定。
  - [Detail.vue](../web/src/crm/Detail.vue#L101-L103,L119-L120)：区分创始人直存与非创始人提交审批的提示文案，并展示 `pendingProgress`。
  - **[RoutingIncidents.vue](../web/src/console/RoutingIncidents.vue#L26) 关键防误伤修复**：现网代码使用 `row.kind.startsWith('CUSTOMER_')` 一刀切提示「由有权创始人维护客户服务团队」，但 `CUSTOMER_FOLLOWUP` 走的是 `DIRECT_MANAGER`（员工汇报关系），**并非** `CUSTOMER_TEAM`！必须在 `RoutingIncidents.vue` 修改判断为 `['CUSTOMER_ACCESS', 'CUSTOMER_UPDATE', 'CUSTOMER_ENTRY_UPDATE'].includes(row.kind)`，避免运维人员被错误指引去配置客户服务团队而非员工直属上级。

---

### 3.7 REQ-07（图 6）：「我方跟进负责人」支持多选

#### 3.7.1 数据库模型（Flyway `V66`）

1. **新增关联表 `customer_owners`**：
   ```sql
   CREATE TABLE customer_owners (
       company_id text NOT NULL,
       customer_id text NOT NULL,
       user_id text NOT NULL,
       position int NOT NULL DEFAULT 0 CHECK (position >= 0),
       assigned_by text REFERENCES users(id),
       created_at timestamptz NOT NULL DEFAULT now(),
       PRIMARY KEY (company_id, customer_id, user_id),
       FOREIGN KEY (company_id, customer_id) REFERENCES customers(company_id, id) ON DELETE CASCADE,
       FOREIGN KEY (company_id, user_id) REFERENCES users(company_id, id)
   );
   CREATE INDEX customer_owners_user_idx ON customer_owners(company_id, user_id, customer_id);
   ```
2. **存量数据无缝回填**：
   ```sql
   INSERT INTO customer_owners (company_id, customer_id, user_id, position, created_at)
   SELECT company_id, id, owner_id, 0, created_at
   FROM customers
   WHERE owner_id IS NOT NULL
   ON CONFLICT DO NOTHING;
   ```
3. **双向兼容约束**：保留 `customers.owner_id` 作为首位负责人（`position = 0`）的同步镜像列；每次通过应用层写入 `customer_owners` 时，同步在同一事务更新 `customers.owner_id`（无人时置为 `NULL`）。

#### 3.7.2 后端契约与业务协作边界

- **输入解析（[CustomerDraft.java](../server/src/main/java/cn/workpanel/module/customer/domain/CustomerDraft.java#L17-L43)）**：
  - 允许字段新增 `ownerIds`（`List<String>`，去重保持顺序，单客户上限 `20` 人，空列表表示清空全部负责人）。
  - 向后兼容：若请求体传 `ownerIds`，优先以 `ownerIds` 为准；若未传 `ownerIds` 但传了 `ownerId`（老版本客户端），自动转换为单元素或空列表；`ownersProvided = body.containsKey("ownerIds") || body.containsKey("ownerId")`。
- **员工有效性校验（[CustomerService.java](../server/src/main/java/cn/workpanel/module/customer/application/CustomerService.java#L61,L89)）**：
  - 批量校验所有在 `ownerIds` 中的员工必须为本公司 `status = 'ACTIVE'` 的在职员工（`requireActiveOwners`，`FOR SHARE` 锁防并发离职）。
- **查询、搜索与筛选（[JdbcCustomerRepository.java](../server/src/main/java/cn/workpanel/module/customer/infrastructure/JdbcCustomerRepository.java#L17-L103)）**：
  - 客户 DTO 返回新增：
    - `"ownerIds"`: `["usr_1", "usr_2"]`
    - `"owners"`: `[{"id": "usr_1", "name": "周予安", "positionLabel": "客户经理"}, ...]`（按 `position ASC` 排序）
  - 保留兼容字段：
    - `"ownerId"`: 首位负责人 ID（或 `null`）
    - `"ownerName"`: 全部负责人姓名以顿号拼接（如 `"周予安、何书瑶"`，无人时为 `null`）
  - `directory(...)` 中 `filters.ownerId` 筛选与 `search` 关键词按负责人姓名检索改为 `EXISTS (SELECT 1 FROM customer_owners co JOIN users u ...)`，多负责人中的任意一人均可命中筛选与检索。
- **与 `customer_review_teams` 的职责正交说明**：
  - `customer_owners`（多选）：表示**业务跟进负责人（派发客户）**，决定“谁在跟进”展示及自动派生基础跟进权限；
  - `customer_review_teams`（单 `lead_id` + 单 `founder_id`）：专职用于 `CUSTOMER_UPDATE`/`CUSTOMER_ENTRY_UPDATE`/`CUSTOMER_ACCESS` 资料修改与授权申请的审核路由，保持单主负责人不变，二者职责清晰互不干扰。

#### 3.7.3 移动端与 Web 端改造

- **移动端新建/编辑表单（[crm_live_forms.dart](../mobile/lib/features/crm/crm_live_forms.dart#L412,L451,L469-L479,L727-L739)）**：
  - 状态由 `String? ownerId, ownerName` 升级为 `List<CrmRow> owners = []`。
  - `restore(row)` 优先读取 `row?['owners']`，缺失时兼容回退 `[{'id': row['ownerId'], 'name': row['ownerName']}]`。
  - `pickOwner()` 打开多选模式：`await widget.scope.open<List<CrmRow>>(context, _EmployeePicker(widget.scope, const {}, organization: true, maximum: 20, initial: owners))`。
  - UI 渲染：在「我方跟进负责人」区展示已选人员 `Wrap` + 可单独点 `×` 移除的 `InputChip`，下方保留「选择我方跟进负责人」按钮（支持多选追加/修改）及「清空全部」按钮（当非空时）。
  - 提交 `payload()` 发送 `'ownerIds': owners.map((e) => e['id']).toList()` 与兼容 `'ownerId': owners.isEmpty ? null : owners.first['id']`。
  - 并发刷新 `reload()` 冲突比对改为按有序 `ownerIds` 列表比较，并逐一展示新版与本地的负责人姓名清单。
- **移动端详情与目录**：[crm_live_customer.dart](../mobile/lib/features/crm/crm_live_customer.dart#L546-L549) 与 [crm_live_workspace.dart](../mobile/lib/features/crm/crm_live_workspace.dart#L1125) 自动展示逗号/顿号拼接或芯片组展示全部负责人。
- **Web 端同步**：[PeoplePicker.vue](../web/src/crm/PeoplePicker.vue) 增加 `multiple` 模式（保留单选默认以兼容 [ServiceTeam.vue](../web/src/crm/ServiceTeam.vue) 与 [Grants.vue](../web/src/crm/Grants.vue)），同步改造 [ProfileEditor.vue](../web/src/crm/ProfileEditor.vue)、[Detail.vue](../web/src/crm/Detail.vue)、[Directory.vue](../web/src/crm/Directory.vue)。

---

## 4. 数据库 Flyway 迁移与视图统一设计（`V66__crm_refinement_and_followup_approval.sql`）

> 遵循 `AGENTS.md`：严禁修改已发布迁移 `V1`–`V65`，所有结构与数据变更统一沉淀于新增迁移 `V66__crm_refinement_and_followup_approval.sql`（若本地/分支在合并前已占用 `V66`，顺延版本号即可）。

### 4.1 `V66` 迁移逻辑结构设计

以 [V66 实际迁移](../server/src/main/resources/db/migration/V66__crm_refinement_and_followup_approval.sql) 和 [数据库结构](database-schema.md) 为准。年度场景通过 Flyway 回调兼容旧版种子，在场景迁移期间转换旧等级并回填首位负责人；常规应用不接受旧等级输入。

### 4.2 迁移安全性与回滚预案

- **视图兼容性**：保留 `effective_customer_grants` 与 `editable_customer_grants` 原义，避免经 V61 的 `customer_participation_readers` 意外扩大参与记录可读范围。
- **回滚策略**：发版前必须执行数据库全量快照备份；若上线后发生不可恢复缺陷，严禁直接修改或回删 `V66`，应通过备份回滚或新增 `V67` 逆向修复迁移处理（注：`tier` 细粒度五分值无法从 `VIP` 自动反推，因此必须保留上线前库快照）。

---

## 5. API 接口契约变更与兼容矩阵

| 接口方法与路径 | 关联需求 | 请求/响应契约变更 | 向后兼容与幂等说明 |
| --- | --- | --- | --- |
| `POST /api/customers`<br>`PUT /api/customers/{id}` | REQ-01<br>REQ-07 | `tier` 仅接受 `NORMAL` / `VIP`（默认 `NORMAL`）；新增 `ownerIds: string[]`（最多 20 人，空数组清空）；响应新增 `ownerIds` 与 `owners` 数组，保留 `ownerId` 与 `ownerName` | 若老客户端仅传 `ownerId` 不传 `ownerIds`，服务端自动桥接兼容；`PUT` 严格校验 `version` 乐观锁 |
| `GET /api/customers`<br>`GET /api/customers/{id}` | REQ-01/05<br>REQ-06/07 | `GET /customers?tier=` 仅接受 `NORMAL`/`VIP`；`detail` 中 `progress[]` 新增 `actorName`/`actorPosition`/`approvedByName`；新增 `pendingProgress[]`；`customer` 新增 `ownerIds`/`owners` | 非授权用户仍经 `CustomerSharing.project` 严格裁剪；`pendingProgress` 仅本人（或创始人查看全部）可见 |
| `POST /api/customers/{id}/progress` | REQ-06 | 非创始人提交创建 `CUSTOMER_FOLLOWUP` 审批单，返回 HTTP `202` + `{"status":"PENDING_REVIEW","reviewId":...,"reviewerName":...}`；创始人直存返回 `201` + `{"status":"APPROVED",...}` | 强制 `Idempotency-Key` 防重提交；同一 `Idempotency-Key` 异参返回 `409` |
| `POST /api/customers/{id}/sharing` | REQ-03 | 若请求传 `delegable: true` 返回 `400 DELEGATION_DISABLED`；不传或 `false` 均正常创建非委派共享窗口 | 强制 `Idempotency-Key` 与客户 `version` |
| `POST /api/reviews/{id}/decision`<br>`POST /api/reviews/{id}/withdraw-customer` | REQ-06 | 支持 `kind='CUSTOMER_FOLLOWUP'`；通过时原子写入 `customer_progress` 并迁移附件；驳回/撤回时清理 pending 附件 | 严格校验 `expectedVersion`、禁止自审（`403 SELF_REVIEW`）、驳回必填原因（`400 REASON_REQUIRED`） |
| `GET /api/organization`<br>`GET /api/organization/people`<br>`GET /api/offline-deliveries/employees` | REQ-04 | 员工列表项增量返回 `jobTitle`、`businessPosition`、`role`（补充缺失处）、`positionLabel` | 纯增量只读字段，完全兼容所有现有调用方；支持 `limit` 最大 100 |
| `POST /api/admin/console/employees`<br>`POST /api/admin/console/employees/{id}/revisions` | REQ-04 | 请求体可选支持 `jobTitle`（最长 64 字符）；列表返回 `job_title` 与 `positionLabel` | 仅限 `ADMIN`，写审计记录 |
| `GET/POST /api/customers/imports*`<br>`GET /api/customers/export` | REQ-01 | Excel 模板、预览校验与导出同步使用 `普通客户`/`VIP客户` 与 `NORMAL`/`VIP` | 沿用既有批处理预览与幂等确认机制 |

---

## 6. 既有文档与 OpenSpec 同步影响清单

> 根据 [AGENTS.md](../AGENTS.md)「一个主题只有一个维护入口」「只有实现具体大功能才新建 OpenSpec，优先复用活动 change 原位更新」规则，**不另建重复 OpenSpec change**，在开发交付阶段同步原位更新以下制品：

1. **[方案.md](../方案.md)**：更新第 3.2 节客户等级枚举说明、第 3.3 节“派发跟进走上级审批”与“取消委派读取”、第 5 章移动端底部 3 标签页结构与多负责人说明。
2. **[phase2-closure-development-plan.md](phase2-closure-development-plan.md)**：修订原 L21、L101、L131、L143、L182、L232 中关于“跟进直接追加不走审批”“可委派读取权限”“每客户单主负责人 vs 多跟进负责人边界”的口径，指向本文档。
3. **数据库与接口基准文档**：同步更新 [database-schema.md](database-schema.md)、[backend-interface.md](backend-interface.md) 与 [openapi.json](openapi.json)。
4. **活动 OpenSpec 原位更新**：
   - [crm-customer-workspace/spec.md](../openspec/changes/crm-customer-workspace/specs/crm-customer-workspace/spec.md)（L113-L116 等级分层、L131-L133 跟进审批与只追加约束、L201-L206 组织树多选与职务展示）及对应 `design.md`、`tasks.md`。
   - [phase2-customer-membership/spec.md](../openspec/changes/phase2-customer-membership/specs/customer-membership/spec.md)（L26、L32-L37、L88-L97 跟进提交审批与附件生命周期）及对应 `tasks.md`。
5. 归档前统一执行 `openspec.cmd validate --all --strict`。

---

## 7. 分批实施路线与验收测试矩阵

实际联验范围及限制见[后端验证与验收入口](backend-validation.md)。现行 Web 管理入口提供职务维护、申请与审核及线下活动；独立 CRM 组件按契约验证，不恢复已下线的 `/crm` 路由。

### 7.1 四阶段开发批次

| 批次 | 实施内容 | 前置依赖 | 完成后可验证目标 |
| --- | --- | --- | --- |
| **Batch 1：基础数据与模型统一** | Flyway `V66`（`tier`、`job_title`、`customer_owners`、`delegable` 禁用、`CUSTOMER_FOLLOWUP` 与附件预留表）；`CustomerProfileFields`、`CustomerTransferService`、`EmployeePosition`、`AdminConsole` 职务维护；禁用 `delegable=true` | 无 | 迁移可重复干净升级；旧等级自动映射；组织/员工接口返回 `positionLabel`；`delegable=true` 被拦截 |
| **Batch 2：多负责人与派发权限打通** | `CustomerDraft`/`CustomerService`/`JdbcCustomerRepository`/`CustomerSharing` 全面支持 `ownerIds` + `owners`；`customer_owners` 派生基础读取与跟进权校验；`CustomerSharingTest` 与 `CustomerIntegrationTest` 更新 | Batch 1 | 多选负责人建档/编辑、目录按任一负责人过滤、被派发员工自动获可见与写跟进权、撤人即时失权 |
| **Batch 3：跟进上级审批中心闭环** | `CustomerSharingService.addProgress` 分流、`CustomerFollowupRevision`、`ReviewApplicationService`/`ReviewPolicy`/`ReviewRepository` 扩展、`CustomerProgressAttachmentAccess` 隔离、`pendingProgress` 查询、审批单元测试与集成测试 | Batch 1、2 | 员工写跟进进入待审，不污染正式表；直属上级在审批中心可见内容及附件、通过后入正式表且 `actorId` 为原员工、驳回释放附件 |
| **Batch 4：移动端、Web 端与全量联调** | 移动端图 1–图 7 全部 UI/API 改造（等级、信息块折叠分享、删委派与提示、全量拉取去加载更多、职务副标题、删业务/任务标签、多选负责人、审批中心展示与附件预览）；Web `contract.ts`/`Grants.vue`/`PeoplePicker.vue`/`Reviews.vue`/`RoutingIncidents.vue` 同步；文档与 OpenSpec 收口 | Batch 1、2、3 | 真机/模拟器全链路端到端跑通；全量后端/移动端测试与 OpenSpec 严格校验全绿 |

### 7.2 自动化验证命令清单

- **后端全量测试**（含 Flyway 升级与集成测试）：
  ```powershell
  powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1
  ```
  *(资源受限环境使用 `-DockerMaven` 参数。)*
- **移动端静态检查与单元测试**：
  ```powershell
  Push-Location mobile
  flutter analyze
  Pop-Location
  powershell -ExecutionPolicy Bypass -File scripts/test-flutter.ps1
  ```
- **Web 端类型与单测**（如已同步 Web）：
  ```powershell
  cd web
  npm.cmd run build
  npm.cmd run test:e2e:crm -- --workers=1
  ```
- **OpenSpec 严格校验**：
  ```powershell
  openspec.cmd validate --all --strict
  ```

### 7.3 功能与异常/边界验收用例表

| 用例编号 | 类型 | 测试场景 | 预期结果 |
| --- | --- | --- | --- |
| **AC-01** | 正向/边界 | 创建/编辑客户选择「普通客户」「VIP客户」；尝试通过 API 传 `tier: "GOLD"` 或导入旧模板「金卡」 | 合法枚举正常入库筛选与导出；非法枚举 `GOLD` 返回 `400 INVALID_CUSTOMER_FIELD`；旧库迁移后 `STANDARD→NORMAL`、高阶→`VIP` |
| **AC-02** | 正向/安全 | 创始人在「分享资料」折叠勾选「联系方式与地址」信息块+单条「资料」+单条「跟进」；员工在「申请读取」展开同一信息块 | 分享保存映射准确原子令牌，未选字段员工端零返回；员工在申请页展开信息块仅见字段名清单，严禁泄露真实手机号/内容 |
| **AC-03** | 异常 | 分享页面无「允许委派读取权限」「按部门和团队展开选择」「加载更多同事/员工」；重放旧接口传 `delegable: true` | UI 元素彻底移除；>10 人公司自动全量加载无遗漏，本地搜索准确；传 `delegable: true` 接口返回 `400 DELEGATION_DISABLED` |
| **AC-04** | 正向 | 管理员为员工 A 设置 `jobTitle="资深顾问"`，员工 B 留空但 `role="LEADER"`；在员工/同事选择器查看 | 员工 A 显示「资深顾问」，员工 B 显示「团队负责人」，不再出现「在职」字样 |
| **AC-05** | 正向/回归 | 打开客户详情页底部标签；同时从「我的 → 线下活动」打开活动记录 | 客户详情底部仅含「档案 / (会员) / 跟进」，无「业务」「任务」；「我的 → 线下活动」独立记录功能正常可用 |
| **AC-06** | 正向 | 创始人同时多选 2 名「我方跟进负责人」保存；其中一名员工登录查看客户 | 列表与详情展示 2 名负责人；员工可见客户名称与跟进页并可写跟进，但未授权的手机号、企业联系人与补充资料不可见 |
| **AC-07** | 负向/权限 | 创始人从「我方跟进负责人」移除上述员工后，该员工刷新客户详情或尝试写跟进 | 员工立即失去访问与跟进权，接口返回 `404`（未授权可见） |
| **AC-08** | 正向 | 员工提交含 2 份附件的跟进；直属上级在「我的 → 审批中心」查看并通过 | 提交返回 `202`，正式跟进列表无该条；上级在审批中心可见标题/跟进内容/2份附件并预览；通过后正式跟进表落库且跟进人为该员工，更新 `lastFollowUpAt` |
| **AC-09** | 异常 | ① 上级尝试自审（`403`）；② 驳回不填原因；③ 员工撤回待审跟进；④ 审批期间客户被创始人归档后上级点通过；⑤ 无关同事尝试下载待审跟进附件 | ① 返回 `403 SELF_REVIEW`；② 返回 `400 REASON_REQUIRED`；③ 驳回/撤回均释放附件且正式表无记录；④ 返回 `409 CUSTOMER_ARCHIVED`；⑤ 无关同事下载附件返回 `404` |
| **AC-10** | 并发 | 两个创始人同时编辑同一客户的多选跟进负责人列表 | 后提交方携带旧 `version` 触发 `409 VERSION_CONFLICT`，移动端提示版本冲突并展示最新负责人对比 |

### 7.4 非功能性验收要求（按规范至少覆盖 2 项）

1. **安全性与隔离性**：
   - 未获 `field:phone` 等敏感字段授权的派发员工，服务端查询、搜索与导出结果均不含敏感字段；
   - 待审核跟进附件与正式跟进附件严格区分权限主体，未过审附件不可被无关同事探测或被清理任务误删；
   - 审批链路全程强制执行禁止自审、直属关系动态校核与 Outbox 事务通知，严禁出现审批结果与业务落库状态不一致。
2. **性能与可靠性**：
   - 员工/同事选择器在 100–500 人组织规模下，通过 `limit=100` 批量拉取与本地防抖过滤，打开首屏及搜索响应耗时稳定可控（本地过滤 < 50ms）；
   - 跟进提交与撤回严格受 `Idempotency-Key` 保护，网络弱网重放不产生重复审批单；
   - Flyway `V66` 在含历史数据的库上一次性升级成功，所有既有单测与集成测试无回归失败。

---

## 8. 已确认的产品边界（2026-12-14）

| 编号 | 事项 | 执行方案 | 说明 |
| --- | --- | --- | --- |
| **Q-01** | 存量 `SILVER`（银卡）客户归类 | 统一归入 `VIP`（`VIP客户`） | 若仅 `GOLD`/`BLACK_VIP`/`STRATEGIC` 算 VIP、`SILVER` 归 `NORMAL`，只需修改 `V66` 迁移映射一行 |
| **Q-02** | 移动端客户详情 | 彻底删除「登记客户参与」、业务与任务标签及专属逻辑，不留任何替代入口 | 独立活动页、员工视角、Web 和后端业务接口不变 |
| **Q-03** | 创始人本人写跟进是否免审 | 沿用现有机制，创始人免审直接写入 `customer_progress` | 若要求创始人也互审或需记录留痕，需单独调整 `ReviewPolicy.mode` |
| **Q-04** | 员工被设为「我方跟进负责人」后的默认字段可见范围 | 仅默认派生名称、类型、状态、负责人、最近跟进时间、正式跟进读取与写跟进权，电话/联系人/补充资料仍由创始人「分享资料」按块授权 | 若希望被设为负责人后默认直接可见客户电话与基础档案，在 `V66` 派生资源列表补充对应 `field:*` 即可 |
