# 后端验证与验收入口

需求验收目标见 [统一产品需求文档第 10 章](../方案.md#10-端到端验收用例总表与发版门槛)。本文件记录实际环境、命令、结果与限制，逐用例签收留在关联Issue；历史通过不外推到当前代码或线上环境。

## 后端测试契约断言同步（2026-12-25）

基于 `main@b6dd365b5011a06c0e3c6a29b1623c7a0dee240a`（分支 `fix/backend-test-sync`），修复两处因上游实现演进未同步的测试，未修改任何生产代码或数据库迁移：

- `AdminConsoleIntegrationTest`（对照 commit `36422c1` 合同入职 v4.0 契约）：新增 `uniqueName()` 避免硬编码同名触发 `409 SAME_NAME_ONLY`；`postEmployee()` 在 `hr_contract_intake_items.extracted_fields` 写入 `{"signedOn":"2026-01-01"}` 并移除手工 `signedOn` 入参（匹配 `400 SIGNED_DATE_AUTO_ONLY`）；`explainsEveryDuplicateFieldWithoutLeakingExistingIdentity()` 与 `concurrentDuplicateInsertCreatesOnlyOneAccount()` 改为断言单错误码（`ACCOUNT_TAKEN`、`PHONE_MATCHED`、`ID_CARD_MATCHED`）并保留身份证不泄露校验。
- `TaskQueryServiceTest`（对照 PR #182 / `50d3064` SQL 谓词顺序）：`receivedCardKeepsPhasesAndSortsByEarliestRealDispatch` 改为同时断言 `personal.company_id=?` 与 `t.company_id=personal.company_id`（语义等价）。
- 定向验证：`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests "AdminConsoleIntegrationTest,TaskQueryServiceTest"` 27/27 通过（`AdminConsoleIntegrationTest` 17/17、`TaskQueryServiceTest` 10/10，退出码 0，`output/test-reports/raw/verify-fixed-two.log`）。
- 全量验证（Windows 11、JDK 21.0.8、Maven 3.9.9、Docker 隔离 PostgreSQL 16.15 / Redis 7 / Neo4j 5.26）：`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1`，**715 项运行、712 通过、0 失败、0 错误、3 跳过**（单元测试 53 类 216 例中 215 通过 / 1 跳过；集成测试 31 类 499 例中 497 通过 / 2 跳过；`AdminConsoleIntegrationTest` 17/17、`TaskQueryServiceTest` 10/10、`TaskDispatchIntegrationTest` 45/45），`BUILD SUCCESS`，退出码 0，耗时 11:44 min。日志与 XML：`output/test-reports/raw/backend-full-final.log`、`output/test-reports/raw/surefire/`。
- 跳过项（均未计为通过）：`RealOssStorageIntegrationTest` 2 项（未设置 `OSS_REAL_ACCEPTANCE`）、`HolidayControllerTest#realPublicSourceFlowsThroughHttpMapping` 1 项（未设置 `calendar.live`）。
- 已知环境限制与偶发提示：此前两次全量压跑期间 `TaskDispatchIntegrationTest#homeBoardAllParticipantsSeeMoreThanTenTasks` 曾触发 15s `HttpTimeoutException`，单独复跑（1/1，11.48s）与整类复跑（45/45，21.05s）及本轮全量（45/45，14.76s）均通过；本机 Android SDK 系统镜像为 0 字节无法启动模拟器，真实 OSS/OCR/DeepSeek 及实体真机 TalkBack 未验证。

## 任务列表、日历、接收卡片、日志与统计查询性能（2026-12-24 至 25 日）

在 `good@ad2e81d` 上对比后端工作区修复，相关范围为 #28 的参与人和标签、#22 的日志授权。环境为 Windows 11、Java 21.0.8、PostgreSQL 16.15 和 Redis 7，隔离库含 1,012 个用户、10,001 个任务、50,050 条日志。沿用原接口和迁移，未改客户端。

- 12 月 24 日首轮修复时，在同一数据集上分别启动修改前后的 JAR。每个接口串行预热 3 次、采样 10 次。员工查询首屏 20 条任务卡片及日志，响应时间中位数分别从 59.49、837.17 ms 降至 19.73、22.93 ms。总监按部门查看 2026-12-17 所在周统计，从 2,033.87 ms 降至 280.12 ms。各接口最后一次响应按键排序并排除统计生成时间 `updatedAt` 后一致。
- 12 月 25 日对照基线为 `ad2e81d`。每个版本重新建库并导入相同规模的数据，Locust 2.48.0 四角色、22 个请求项，依次运行 50 用户（10 人/秒、60 秒）、40 用户（8 人/秒、120 秒）。12 月 24 日首次补测期间数据库断连，耐力监控在约 80 秒中断，该批次不参与对比。首轮修复的两档 P95 为 1,500、1,900 ms，耐力测试中任务列表、日历摘要分别为 2,400、3,700 ms，因此补充列表与日历批量加载。
- 最终对照中，50 用户请求量从 1,247 增至 3,447，整体 P95 从 4,900 ms 降至 800 ms，40 用户请求量从 2,576 增至 5,458，整体 P95 从 3,800 ms 降至 830 ms。两版均未记录脚本失败，草稿写入遇冲突后重读按已处理计。对照各取一次完整运行。额外复跑 50 用户 2,342 次请求、0 失败，整体 P95 为 1,200 ms。组织成员、客户详情、管理历史的 P95 分别从 3,100、2,200、2,100 ms 降到 1,200、1,300、1,200 ms，组织树则从 980 ms 升至 2,200 ms，个别请求仍有波动。2 秒为本次专项参考线，不覆盖方案 §9.2 的 10 万日志、20 并发验收环境。
- 执行 `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests "TaskDispatchIntegrationTest,LogSubordinateContractIntegrationTest,CurrentLogContractIntegrationTest,BackendIntegrationTest,MobileDataContractIntegrationTest,Week6AccessIntegrationTest,LogQueryServiceTest"`。最终 100/100 通过，覆盖跨公司隔离、解除关系后撤权、循环关系拦截、分页、多标签、跨日预览及统计口径。`openspec.cmd validate --all --strict` 通过 21 项。
- 本机验证脚本与证据位于 Git 忽略的 `output/perf-fix/`，包括 `bench/result.json`、`pair-before/`（基线）、`pair-after/`（首轮）、`pair-final/`（最终版）下的 `run/locust/`、`run/monitor/` 、`repeat/run/`（额外复验）及根目录 `final-it.log`。测试会话和造数凭据不得随报告提交。

## 客户历史兑现、薪资与合同导入边界（2026-12-20）

2026-12-20，Windows、JDK 21，隔离 PostgreSQL/Redis/Neo4j；Flyway 新增 V78（客户兑现流水、员工薪资及版本、合同月薪）、V79（分享后续可见性、对接员工派生和统一修改申请视图）与 V80（旧授权并入对接员工、会员历史快照提升至微秒）。客户历史兑现样例只写入本地场景库 `output/local-docker/seed-v79/seed-business.sql`（8 位客户、11 个会员期、24 条兑现流水），不进入生产迁移。本地数据已核对待兑现金额不再统一为 10000，并生成 `zhao` 30 天 `URGENT`、`zhou` 60 天 `SOON` 两级合同提醒。

- 后端：提交前最终复跑 `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests "ContractEvidenceTest,ContractIntakeIntegrationTest,HrContractIntegrationTest,AttachmentPreviewServiceTest,MemberValueServiceTest,CustomerDraftTest,CustomerIntegrationTest,CustomerV4IntegrationTest,CustomerSharingTest,BackendIntegrationTest"`，10 个测试类共 104 项通过、0 失败、0 错误、0 跳过，退出码 0（`output/backend-precommit.log`）；覆盖客户兑现与权限边界、后续可见性、旧授权并入对接员工、表单校验、合同导入边界、薪资同步和附件预览。
- 接口契约：`BackendIntegrationTest` 17 项通过；重新生成 `docs/openapi.json`，包含 `/api/hr/employees/{id}/salary`、`/api/customer-operations/members/{customerId}/redemptions`、`/api/attachments/{id}/preview` 三条新路径及更新后的客户、合同说明。
- 本地服务：`output/local-docker/local.ps1 -Action RebuildApi/RebuildWeb` 重建成功，API `/api/health` 与 Web 首页 200；运行库 Flyway 已到 V80，核对到 24 条兑现流水、8 位客户、23 条员工薪资和 30/60 天两级合同提醒。API 复核提醒重跑 `queued=0`、通知仍为 2 条；林晚晴兑现记录 `total=6`；苏景行 `ownerName` 使用“ / ”分隔；员工 `zhou` 仅见 5 位已分配客户，未分配客户详情 404、名称发现 0、`ownerId` 筛选 403。真实浏览器通过本地 Web 验收兑现历史、两级提醒颜色、薪资编辑与还原、合同录入入口；截图见 `output/local-docker/acceptance-v80-*.png`。
- Web：`npm.cmd --prefix web run build` 通过；`npm.cmd --prefix web run test:e2e` 28 项通过、2 项真实服务测试跳过（含合同导入封面签署日期只读与员工归属切换），退出码 0（`output/web-e2e-final.log`）；本地真实服务浏览器验收见上条。
- 移动端：`scripts/test-flutter.ps1 -Flutter "D:\flutter\bin\flutter.bat"` 退出码 0（`output/flutter-final.log`、`output/flutter-regression/exit-codes.json`），HTTP 模式 127 项通过，Mock 模式 471 项通过、4 项跳过；`flutter analyze --no-pub lib/features/crm` 退出码 0、无问题（`output/flutter-analyze-crm-final.log`）。覆盖客户档案位于会员权益之前、对接员工限高折叠、跟进附件内嵌展示与应用内预览、已分配范围筛选和字段权限申请。
- `openspec validate --all --strict`：21 项通过、1 项失败。失败项为仓库既有的 `flutter-backend-contract-gaps` 没有任何 delta，与本批无关，未修改。
- 未验证：真实 OCR/OSS 上传、真实签署件及签章鉴定、实体设备与 TalkBack、生产数据库迁移和部署。组件、HTTP 替身和隔离服务结果不能替代这些验收。

## OSS 归档、生成文件和旧入口清理（#79、#116、#120）

2026-12-18，Windows、JDK 21、隔离 PostgreSQL 16/Redis/Neo4j、对象存储替身，Flyway 仅新增 V77。部署配置及回滚见 [OSS 资源部署与验收](oss-storage.md)。

- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests "WorkIntegrationTest,ContractGenerationFailureIntegrationTest,CustomerIntegrationTest,RateLimitIntegrationTest"`：250 项通过，退出 0。覆盖 AI 第 25/26 次请求边界、合同生成失败、客户导出失效返回 `409 SOURCE_CHANGED`、禁止原件复用为头像、清理过期预览并保留已确认原件。
- 同一脚本不带 `-Tests`：首轮一项正常 DOCX 被判 `FILE_UNREADABLE`，原因未确定。保留断言与解析限制、增加失败码诊断，不并行执行 Web 构建与浏览器测试后全量复跑退出 0，694 项中 691 通过、0 失败、0 错误、3 项跳过（真实 OSS 2 项、在线节假日 1 项）。本地日志 `output/handoff-targeted.log`、`output/handoff-full.log`、`output/handoff-full-isolated.log`。
- `npm.cmd --prefix web run build` 和 `npm.cmd --prefix web run test:e2e` 退出 0，26 项通过、2 项真实服务测试跳过；模拟清单下单个资源 503 仍保留本地图片。移动端 `flutter analyze --no-pub` 无问题，`scripts/test-flutter.ps1` 的 HTTP 124 通过、Mock 471 通过及 4 跳过，两组退出 0。
- `openspec.cmd validate --all --strict` 21/21；Terraform `fmt -check -recursive`、独立缓存 `init -backend=false -input=false -lockfile=readonly`、`validate` 均退出 0。仅本地盘点确认两张 Web 品牌图进入清单。未做真实 Bucket 探针、生产发布、云端备份恢复或 Terraform 应用，不能据此签收真实服务。

## 移动任务分页与客户任务详情（#172）

实现任务管理每页最多 50 条的独立服务端查询、七列搜索及筛选，并复用正式任务的只读客户详情。客户端保留当前页，筛选回首页，网络失败保留原页，切号或鉴权失败清理旧数据。移动客户界面、筛选及分享字段移除跟进负责人，真实跟进提交人及有效授权派生的对接关系保留。本批无数据库迁移。

- Windows、JDK 21、隔离 PostgreSQL/Redis/Neo4j：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests TaskManagementServiceTest,TaskManagementIntegrationTest,CustomerV4IntegrationTest,TaskPinIntegrationTest`，16 项通过，退出码 0；覆盖分页无重叠、个人置顶、授权筛选选项、上海日期、非法 JSON/分页、客户任务只读授权、过期与未关联拒绝、跨公司隔离及基础任务权限不受额外授权失效影响。日志 `output/issue172-backend.log`。
- `flutter analyze` 无问题。移动专项与客户回归共 48 项全部通过；初次验收失败的两项在修复后重验，新增客户任务详情打开/返回链路另行通过。命令、结果见 `output/issue172-mobile-test.log`、`issue172-mobile-repair.log`、`issue172-linked-detail-test.log`。HTTP 替身与 Widget 测试覆盖只读入口、保页重试、迟到响应、切号隔离、筛选和 360dp/1.5 倍文字，不能替代实体设备验收。
- 本机实际 PostgreSQL，临时验证 API 8186：951 条可见任务首屏和次页各 50 条，无重复；`limit=51` 返回 400。五次当前页查询为 238.0、222.1、207.6、219.6、225.2 毫秒，属于当前本机数据与负载的测量，不代表并发容量。安全隔离由后端集成用例验证。`output/issue172-live-local.json`。本机没有绑定客户的标签，客户关联实连留待云端复验。
- 运行时 OpenAPI 已确认新增三条 GET 路径，任务管理列表引用 `TaskPage`；快照保留原有 104 个模型，并同步到 `docs/openapi.json`。本地重新打包通过，规格不归档。
- 2026-12-17，功能提交 `96042d0` 通过原发布脚本部署到云端 `hcj-96042d0`，备份为 `/root/workpanel-backups/cd-20261217-180927-hcj-96042d0`，健康 UP。保留 V76 的 72 份现有迁移，无新迁移；Web 与业务数据不切换。公网 HTTPS 实测 951 条可见任务每页 50 条、次页无重叠、超限 400、客户关联正式只读详情 200，见 `output/issue172-live-cloud.json`。
- APK `0.1.15`（`versionCode=2026121704`）、非 Mock、`https://39.96.84.51/api`，75522145 字节；SHA256 `d4601e9df373bbb62ab2aff364f39655d21e767460bcfc3261209163788f2cac`，签名与 0.1.14 相同。公开下载全文哈希及 Range 206 通过，固定文件为 `/downloads/pandora-0.1.15-96042d0-cloud.apk`，`pandora-latest.apk` 已指向该版。Pixel_8_Pro 以 `adb install -r -d` 保留数据安装成功（模拟器原有本地调试版号更大），登录页正常显示；实体设备和 TalkBack 未验。见 `output/issue172-apk-verified.json`、`issue172-installed.png`。

## 已入职账号启停（#168）

修正资料编辑及组织审核共用的启用校验：已入职账号可从 `DISABLED` 恢复为 `ACTIVE`，无需重新归档合同，也不检查当前合同有效期。首次入职仍需签署件，完成后直接启用；普通资料编辑不能启用旧待确认账号。权限、公司范围、版本、组织合法性及唯一管理员约束保留。

- Windows、JDK 21、Maven，隔离 PostgreSQL/Redis/Neo4j：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests 'AdminConsoleIntegrationTest,OrganizationIntegrationTest,OrganizationPolicyTest,ContractIntakeIntegrationTest,EmployeeProvisioningTest'`，45 项通过，无失败、错误或跳过，退出码 0。覆盖员工及创始人恢复、首次入职、签署件拒绝、组织审核、并发唯一管理员保护和跨公司拒绝；日志 `output/issue168-backend.log`。
- `openspec.cmd validate --all --strict`：54 项通过，退出码 0。重建本地后端镜像并切换现有 API，实际 HTTP 验证停用、恢复、新登录、旧会话持续 401、旧版本 409、普通员工 403、跨公司 404；证据 `output/issue168-live-local.json`。
- 发布脚本先检查当前数据库是否存在已发布素材目录。不存在时，公共素材清单按接口契约返回 404，不再误判整项发布失败；存在时继续要求返回 `items`，数据库查询失败仍阻止发布。脚本通过 `bash -n`；本次环境无已发布素材目录，有目录分支维持原检查，未做新的真实 OSS 发布。
- 本地与云端 `new1`、`new2` 已启用，无 `PENDING` 员工。取消均衡分配，保留各环境现有部门、团队、汇报关系及手工编辑；云端最近补充了两个账号的上级并停用 `tlead`，不以本地覆盖。合同、密码、日志及任务的摘要在发布前保存于 `output/issue168-before-*.json` 和 `output/issue168-before-cloud.txt`，生产发布、下载回读及发布后摘要核对结果记录在 #168。

## 接口清理回归（2026-12-17，HCJ 工作区）

本地 V76 数据库未变更。删除旧管理代理、旧商城和线下业务控制器，移除只返回 403 的人事分级授权写入口。删除公开注册、成员申请和手工权益的残留写入实现。旧审核记录仍可按原权限查阅，不能通过重路由恢复已退出的业务。当前路由见 [OpenAPI](openapi.json)。

- `scripts/test-backend.ps1 -Tests ManagementIntegrationTest,CommerceIntegrationTest,DeliveryIntegrationTest,HrContractIntegrationTest,Review*Test,MultiFounderReviewIntegrationTest,AdminConsoleIntegrationTest,OrganizationIntegrationTest,Auth*Test,Customer*Test,MemberOrderSheetTest,SignedOriginalIntegrationTest,BackendIntegrationTest,Week6AccessIntegrationTest,OpenApiSerializationTest`：175 项通过，退出码 0，无失败和跳过。新用例同时检查 Spring MVC 路由表和 OpenAPI，避免隐藏但保留旧路径。旧接口的 HTTP 测试仍保留。日志 `output/retire-api-test.log`。
- 使用现有本机运行镜像重建并替换 `pandora-local` 的 API 容器，重载 Nginx。Web 5174 和 API 8080 健康检查均为 UP。两处运行契约的 187 条路径、104 个模型与仓库快照一致；与清理前相比移除一条公开路径及三个未引用模型，其余路径定义不变。
- 按下节配置运行 `workbench-live.spec.ts` 和 `workbench.spec.ts`：10 项通过（含 2 项本地实连），退出码 0，见 `output/retire-web.log`。本次未重跑全仓、移动客户端及外部服务。旧客户端若仍请求线下活动或旧管理代理，需更新客户端，不再提供兼容转发。

## 本地 Web 与后端联调（2026-12-17，HCJ 工作区）

本机 `pandora-local` 使用 Windows、Docker Desktop、Nginx、Java 21、PostgreSQL、Redis 和 Neo4j。Web `http://localhost:5174` 同源代理 `/api`，后端 `http://127.0.0.1:8080/api`。Web 与 API 的健康接口均返回 UP，OpenAPI 各 188 条路径，匿名访问经营数据均为 401。使用年度演示公司指定账号 `admin`，不更改其他公司账号、密码或角色。现有本地运行镜像装入新 JAR 和 Web 构建产物，标签 `hcj-v76-local`，不是从云端拉取的生产镜像。

- **升级**：V67 先 `pg_dump -Fc` 并恢复至独立数据库，验证 V76 迁移后升级本地工作库。核对 25 个账号、44 名客户、987 个任务、20 份合同。2 条旧注册申请失效，2 条客户纠错仍待审。44 条旧会员关联保留，不自动发放新额度；当前正式会员期为 0。备份 `output/local-docker/before-v76-20261217-005125.dump` 仅限本机。回退先停写，另库恢复并验证，再切换旧服务，不覆盖现库。
- **后端**：`scripts/test-backend.ps1 -Tests AdminConsoleIntegrationTest,HrContractIntegrationTest,ContractLifecycleIntegrationTest,ContractIntakeIntegrationTest,SignedOriginalIntegrationTest,CommerceIntegrationTest,CustomerV4IntegrationTest,AuthIntegrationTest,OrganizationIntegrationTest,CustomerIntegrationTest,MemberOrderSheetTest,ManagementIntegrationTest`，113 项通过，0 失败、0 跳过。员工档案补回 `job_title`，避免编辑时误清职务。合同管理下载按合同 ID 和版本读取原件。
- **Web**：`web` 下 `npm.cmd run build` 通过。设置本地 `PANDORA_LIVE_URL`（不带尾斜杠）、`PANDORA_LIVE_ACCOUNT`、`PANDORA_LIVE_PASSWORD`，执行 `npm.cmd run test:e2e -- workbench-live.spec.ts workbench.spec.ts --workers=2`。10 项通过，含 Chrome 桌面与窄屏各 1 项实连、8 项页面夹具。实连用例要求已有员工及合同的年度演示库，覆盖登录、客户经营、会员筛选、原表下载与空表预检、事项和归档、员工档案与组织树、入职批次、合同详情和历史筛选、审计、个人信息、退出。不要在命令或日志中打印账号凭据。
- **隔离写入**：把备份恢复到临时数据容器，用同版后端和 Web 测试事项新增与归档、审计详情、员工职责与职务保存后回读、合同版本原件下载和订单预检。未向日常库写入演示订单或修改员工。日志见 `output/v76-integrated.log`、`output/v76-e2e.log`、`output/v76-write.log`。未运行针对旧路由和已退出功能的全套历史脚本，不视为全仓通过。
- **未通过正式页面验收**：商城确认仍在独立原型；员工入职提交和合同归档/换版仍需接入签署日期、人工确认和专用原件上传。签署不得由前端默认代勾。当前本地无 OSS 凭据，OCR 未启用，运行镜像没有 LibreOffice，真实新附件、OCR 及 DOCX/WebP 转换未验。现有历史文件可下载不能证明新上传可用。

## 商城会员导入和 Web 联调（2026-12-17，HCJ 工作区）

Windows、JDK 21、Spring Boot、隔离 Docker 数据服务、Flyway V76。`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests CommerceIntegrationTest,MemberOrderSheetTest,CustomerV4IntegrationTest,CustomerIntegrationTest,SignedOriginalIntegrationTest,CommerceMigrationUpgradeTest` 共 47 项通过，失败、错误和跳过均为 0。覆盖同名、同单冲突、同键重放、不同键并发、预检后数据变化、第二笔写入失败整批回滚后重试、过期续期、宴请及金额隔离。日志 `output/member-final.log`。运行时 OpenAPI 188 条路径。此轮未重跑全仓。

`web` 目录 `npm.cmd run build` 通过。Chrome 在独立 Vite 原型中复用工作台登录、Web 请求层和会员列表，连接挂载本轮 JAR 的隔离 Java 容器，未使用接口 Mock。通过页面下载空模板，用合成数据填入 5 行，确认 4 单、跳过未匹配的 1 单，2 位会员共扣减 11200 元，剩余 8800 元。核对列表与数据库，再次上传不能重复确认。检查 1440、1024、720、390 宽度，键盘确认可用。日志及原型见 `output/member-live-final.log`、`output/MemberOrderPrototype.vue`、`output/member-preview.png`、`output/member-list.png`。Web 产品页面尚未合入确认按钮；本次不代表正式账号、生产库或供应方真实数据验收。

## v4.0 后端（2026-12-16，HCJ 工作区）

基线 `7c5e3f8` 加未提交差异。Windows、JDK 21、Maven 3.9.15，隔离的 PostgreSQL、Redis、Neo4j，Flyway V75。未切换现有 `pandora-local` 容器或数据库。

- **回归范围**：`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1` 共 698 项，695 项通过，3 项跳过，失败和报错均为 0，退出码 0。日志 `output/v4-all-current.log`。旧商城、手工权益、线下活动、客户交接和旧管理工作区的正向用例已改为入口关闭、不可读写及数据不变检查，不可与旧版 724 项直接比较。真实 OSS 两项和在线节假日一项需分别启用 `OSS_REAL_ACCEPTANCE`、`calendar.live`。
- **补充验证**：全量启动后补了待签草稿的非 PDF 归档和两次商城导出对比。用源码副本隔离 Maven 输出，执行上述脚本同等流程，选择 `MemberOrderSheetTest,CommerceIntegrationTest,CustomerV4IntegrationTest,ContractLifecycleIntegrationTest,ContractIntakeIntegrationTest,SignedOriginalIntegrationTest`。28 项均通过，退出码 0，日志 `output/v4-compare-check.log`。运行时导出 187 条 OpenAPI 路径。专项与全量有重叠，不相加。最终工作区 `mvn.cmd -o -B -f server/pom.xml -DskipTests package` 打包成功，`openspec.cmd validate --all --strict` 54 项通过。
- **客户和会员**：HTTP 验证创建人审批及移交、按提交人和时段筛选、撤权后提醒消失、两名员工独立计划、迟批不覆盖、同一期并发核销只成功一次、驳回和换期不误扣。会员列表不因提前续期遮住当前期，历史查询不返回跟进正文。合成二十列原表验证重排、同单多行、空值与零、缺少编号和两份文件对比。未开放正式入账；合成会员期不证明供应方结算口径。
- **合同**：验证模板和待签生成、创始人证明、人工核对、批次事务、换版冲突、草稿签署与终止。两份不同尺寸的 PNG 逐版核对原件字节和 PDF 图像；转换件损坏时换版失败，旧版仍可下载。私有对象使用内存替身，OCR 和模型使用本地 HTTP 替身，未鉴定真实签章。
- **容器**：`docker build -f deploy/backend/Dockerfile -t workpanel-backend:v4-validation .` 拉取基础镜像时 Docker Hub 认证连接超时，退出码 1，见 `output/v4-image-current.log`。改用本机 `workpanel-backend:hcj-7c5e3f8d` 只读挂载新 JAR，在独立内部网络连接 `collaboration-data-runtime:local`。健康检查、Web 登录、首次改密、会员目录、OpenAPI 和 PostgreSQL 备份恢复到另一新库通过，退出码 0，见 `output/v4-final-smoke.log`。此验证不能替代新镜像构建、LibreOffice 对 DOCX/WebP 的隔离转换、生产旧库升级、正式外部服务或双端联验。

## 管理端客户经营（2026-12-14，#105）

基线 `678e31e16fabe417fa30da26dc36e9d922bc9dd4`。Windows、Java 21、V67、隔离 PostgreSQL/Redis/Neo4j、Spring API 18572、Vite 5192、Chrome；无生产数据，存储适配器使用本地目录。

- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests "Customer*Test,MemberValue*Test"` 匹配客户模块 50 项通过；补充并发、归档和契约校验后以 `-Tests "CustomerIntegrationTest#operations*,CustomerOperationsTest,BackendIntegrationTest#initializationAndAuthentication"` 复验 6 项通过并打包。覆盖跨公司、在职授权、版本/事件冲突、同键重放、整批回滚、共同负责人去重。双管理员同事件竞争仅一次成功和一条审计。导出 OpenAPI 与已有路径和模型逐个结构比对无变化。
- `web/` 下 `npm.cmd run build` 成功，`npm.cmd run test:e2e:crm -- --workers=1` 5/5 通过。`npm.cmd run test:e2e -- --workers=2` 首次 97 通过，6 项依赖独立商城、反馈和合同环境跳过，1 项手机断言同时匹配加载和冲突提示；限定提示文字后 `npm.cmd run test:e2e -- customer-operations.spec.ts --workers=1` 4/4 通过。夹具覆盖非 ADMIN 深链、重试键、冲突与失权清屏。
- 浏览器实连本地 API 和合成库：从登录到左栏首项，核对会员余额 122,799.50、125 人明细翻页、跟进到期/沉默/生日处理与恢复、跨页选 2 人、空原因拦截、二次确认、刷新后历史和接收人名单。320/390/1024/1440 宽统计页未出现横向溢出。本机截图见 Git 忽略目录 `output/operations-live/` 下 `stats1440.png`、`reminders跟进到期.png`、`handoff3.png`、`history.png`。
- `openspec.cmd validate --all --strict` 54 项通过。未跑全量后端、外部服务、生产规模压测或共享环境验收。发布与回退见 [V67](database-schema.md#客户经营v67issue-105)。

## 客户派发与跟进审批（2026-12-14，#105 / #130）

对照客户管理设计 §7（已归档，Git `8f69d2f:docs/crm-refinement-technical-design.md`），基线 `6e11b2dd29118b34cf722867d160df9127c4bcd4`。Windows 本地隔离 PostgreSQL 16、Redis、Neo4j、Java 21 Spring API（18567）、Vite（5187），合成账号与数据；Android `CRM_Local` API 37 x64 通过 adb reverse 访问同一 API，`USE_MOCK=false`。附件实际上传、下载到本机目录，存储适配器替换 OSS。Git 忽略的 `output/crm-device/index.html` 索引 38 张原图，`overview.png` 为总览。

- AC-01 至 05：Chrome 员工管理为周晨设置「资深顾问」，Android 选择器显示该职务及唐宁回退的「团队负责人」，分组展开 107 人。核验两档建档、分块分享、申请仅见字段名、独立线下活动；客户详情无业务、任务或参与登记。旧 `GOLD` 和委派分别返回 400 `INVALID_CUSTOMER_FIELD`、`DELEGATION_DISABLED`。迁移、导出及跨公司隔离见后端集成测试。
- AC-06 至 08：创始人派发 NovaCRM 给两人，未分享的电话不可见、不可搜。周晨通过 Android 文件选择器选两份图片，提交后待审与正式记录分列；唐宁在审批中心分别预览并通过，正式跟进从 1 条变为 2 条，保留周晨、职务、审核人和时间。撤权后刷新清空，读写均 404。修复系统选择器切后台丢草稿，返回时复核权限，失权不上传。
- AC-09 至 10：何欣另一笔跟进经 API 提交，Chrome 管理员预览、下载核对原图、验证空原因拦截后填写驳回。接口另验自审 403、空原因 400、无关同事取待审附件 404、驳回/撤回后可重新绑定、归档后批准 409。第二创始人经 API 先保存，模拟器长表单底部提交旧版返回 409 `VERSION_CONFLICT`，已修复并复测自动定位提示，读取新版展示唐宁与本地周晨的差异。
- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1`：V66 升级、打包通过，710 项中 707 通过，0 失败，跳过真实 OSS 2 项及节假日 1 项（`output/crm-merged-backend.log`）。Web 在 `web/` 执行 `npm.cmd run build`、`npm.cmd run test:e2e:crm -- --workers=1`，构建成功、5/5 通过；当时 Web 无独立客户路由，旧深链跳转、独立表单以 Playwright 夹具验证，不能算作上线入口。
- WSL Ubuntu Flutter 3.38.7 按 CI 分组 `flutter test --dart-define=USE_MOCK=false/true`，实操修复前 HTTP 114 通过、Mock 488 通过 4 跳过（`output/crm-ci.log`）。修复后 `dart analyze lib test` 无问题，HTTP 模式复跑 `test/crm_sharing_test.dart test/crm_release_entry_test.dart` 26 项通过。另以 `_staffMatches` 原函数预热 10 次、各测 100 次，100/500 人本地过滤 P95 分别 0.625/0.405 ms，最大 2.037/0.631 ms，不含网络、渲染和防抖（`output/crm-accept-verified.log`）。
- Windows Dart 工具阻塞后，最后两次装机使用同版本 WSL Android kernel 与 Windows Gradle 离线增量打包，核对最终 APK 内 kernel SHA256 一致。未验 USB 实体手机、真实云服务、共享或生产环境。上线前须备份数据库，VIP 不能反推历史等级。

## Web 方案 C（2026-12-14，#130 / #107 / #116）

从 `98c4cbdeddd324c5d70fb536809fb9a1db647330` 开发，仅新增 V65，未改移动端或历史迁移。Windows 本地使用隔离 PostgreSQL 16、Redis、Neo4j 和合成账号，不操作原展示库。证据位于 Git 忽略的 `output/web-redesign-*.log` 和 `output/web-redesign/`，不上传凭据与运行数据。

- 后端：Java 21，`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1` 最终退出 0，705 项中 702 通过、0 失败、0 错误、3 跳过（真实 OSS 2、节假日 1），迁移至 V65 并成功打包，见 `web-redesign-backend-last.log`。修复了回归中发现的客户参与附件清理误判、无直属上级时已指派后备审核人无法处理的问题；补验已失权或已恢复直属上级时拒绝后备审核。另用打包 JAR 的 `PropertiesLauncher` 在受限 JVM 对合成 DOCX 独立执行预检与解析，段落、表格、后续段落顺序正确。
- Web：`npm.cmd ci`、`npm.cmd run build`、`npm.cmd run test:e2e:crm` 退出 0，旧 CRM 深链跳转 3 项通过。`npm.cmd run test:e2e -- --workers=1` 退出 0，1440/390 两个视口合计 96 通过、2 个独立草稿环境用例条件跳过。Windows 测试进程退出等待时仅清理本次已跑完用例的浏览器与临时 Vite。覆盖五项菜单、检索键盘操作、减弱动效、合同空态与审核、组织树/列表、档案职责、PDF/图片/DOCX 预览、切换释放 Blob、失权清空和文件名。截图见 `amount-*`、`import-*`、`intake-*`、`archive-*`。
- 其中 4 项 `@feedback-live` 在本机前端经代理调用隔离 JAR：两笔合计 150 元，另三行未匹配/缺单号/负金额跳过；同文件重传新增 0 笔；追加 155 和 8.55 元后刷新仍为超额 13.55 元、明细两笔。另验活动钻取、员工草稿编辑回读和下载、普通员工拒绝。见 `web-redesign-admin-final.log`、`live-amount-*`、`live-import-*`。
- 合同集成使用独立 JVM 沙箱、内存对象存储与 OCR/DeepSeek HTTP 替身。两图、PDF、DOCX、小票同批，四份有效且原文互不混入，一份忽略；已验证冲突回滚、同键重试、已有员工关联、新建员工、原件回读、跨公司和无权拒绝、无有效结果、OCR 故障、宏/加密拦截及 `.doc` 415。手工复验真实服务仍须按[部署配置](ai-work-assistant-deployment.md)接入测试私有 OSS 和模型，使用合成合同核验原件归档和三份混合文件全链路小于 25 秒；未在生产执行。
- 离线 OCR 单独实测：构建预置模型镜像后，以只读方式挂载调整线程数及排队逻辑后的 `app.py`、`contract.py`，Docker 禁网、2 核、2 GiB、只读根目录。容器内 `TestClient` 并发提交三张不同姓名的合成中文合同图片，分别在 5.70、8.48、10.79 秒返回 200，姓名、坐标与置信度校验通过；普通识别 200、坏图 422，退出 0。见 `web-redesign-ocr-concurrent.log`。此计时不含上传、模型抽取与归档，不替代真实混合文件联验。
- 规范与配置：`openspec.cmd validate --all --strict` 54/54 通过；后端和 OCR 的 `docker-compose config --quiet`、`python -m compileall -q deploy/ocr` 通过。生成的 `server/target/openapi.json` 与 `docs/openapi.json` 结构一致。Web 构建产物与本批普通日志的常见 DeepSeek/OSS 明文密钥模式扫描未命中，此项仅覆盖已扫描文件与模式。
- 移动兼容：`flutter analyze --no-pub` 无问题，按 CI 分组执行 `flutter test --no-pub`，HTTP `USE_MOCK=false` 116 通过，Mock `USE_MOCK=true` 487 通过、4 条件跳过。Terraform `fmt -check -recursive`、隔离 `init -backend=false -input=false -lockfile=readonly` 和 `validate` 通过。

## Web 反馈、导航与员工文件（2026-12-11，#101 / #105 / #130）

基于 `4f724d7c0c4f8ba5041b921a6ecb15849d928459` 开发；提交前合入 main `d53df828b3d2a2903b33f7cbad65804e96b217b4` 的审批待分派查询修复，无文本冲突。范围包括《前端修改建议》的活动记录钻取、抽屉、获客渠道、权益金额展示和姓名校验，以及公司事项默认页、六项导航、底部账户菜单、员工汇报树、人员文件浏览/Word/打印。手机端 `mobile/` 无改动；后端补可选活动/员工筛选、共享注册校验及管理员本公司客户全量读取，无数据库迁移或资料字段新增。接口用途与权限见[接口对齐清单](backend-interface.md#web-页面接口对齐前端修改建议)。

- 提交前整版复验：Web `npm.cmd run build` 退出0；`ADMIN_WEB_PORT=5194 npm.cmd run test:e2e -- --workers=2` 106通过/10条件跳过；CRM `npm.cmd run test:e2e:crm -- --workers=2` 21通过/1条件跳过。后端按规定脚本选择 `BackendIntegrationTest,DeliveryIntegrationTest,HrContractIntegrationTest,AdminConsoleIntegrationTest,AuthIntegrationTest,EmployeeProvisioningTest,AuthPolicyTest,CustomerIntegrationTest,CustomerSharingTest,CustomerDraftTest,CommerceIntegrationTest,MemberOrderSheetTest`：业务类117项通过，公共类18项中首次有1项因后台投递并发使全库通知计数变化而失败。将该测试改为核对独立事件的事务回滚、实际投递及模拟重投后唯一性，未改生产逻辑；随后 `-Tests BackendIntegrationTest` 18/18通过、退出0并打包。日志 `pr-build.log`、`pr-admin.log`、`pr-crm.log`、`pr-backend.log`、`pr-backend-recheck.log` 保留首次失败及复验，不声称单次全仓全绿。新版接口、Web及库结构兼容范围见下文。
- 后端：Windows + Java 21，`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests 'DeliveryIntegrationTest,HrContractIntegrationTest,AdminConsoleIntegrationTest,AuthIntegrationTest,EmployeeProvisioningTest,AuthPolicyTest'` 退出0，63项通过、0失败/跳过，空临时库迁移至 V61并打包。覆盖筛选先于计数分页、跨公司/正文授权、非法姓名不持久化。该组结果对应筛选及注册改动；后续客户权限专项见下条。
- Web：`cd web; npm.cmd run build` 退出0；`npm.cmd run test:e2e -- --workers=2` 退出0，98通过、8条件跳过；`npm.cmd run test:e2e:crm -- --workers=2` 退出0，17通过、1条件跳过。补回“合同归档与提醒”入口后，构建及 `npm.cmd run test:e2e -- console.spec.ts employee-files.spec.ts --workers=2` 退出0，58通过。桌面1440px、窄屏390/320px和长资料验证无横向溢出；保留列表编辑、审核、商城、CRM及原HR归档/提醒能力。
- 合同模板修正：恢复期限、工作内容、工时休假、报酬、保险福利、劳动保护、变更解除、争议、补充约定与签署区；前端工资8,000元/每月10日与2027-01-01至2029-12-31期限仅在服务端字段空时展示，全部输出注明演示。`npm.cmd run build` 退出0，`npm.cmd run test:e2e -- employee-files.spec.ts hr.spec.ts --workers=2` 28项通过。覆盖仅单位/姓名仍有基本条款、真实值优先、演示值不写回、预览/打印/Word一致及原件下载；证据 `contract-build.log`、`contract-tests.log`、`basic-contract-page-1.png`/`2.png`。本轮仅改前端模板，无接口、数据库或权限变更，未重复启动测试数据库。
- 管理员客户全量读取：按用户明确区分读取与分配的最新规则，ADMIN 默认读取本公司全部客户，标题为“客户管理”且不显示员工申请入口。`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests CustomerIntegrationTest,CustomerSharingTest,CustomerDraftTest,CommerceIntegrationTest` 退出0，50通过、0失败/跳过；使用独立临时数据库，测试容器/卷已清理。覆盖无单独授权的列表计数/分页/电话与联系人搜索/负责人筛选/导出/详情/条目/跟进附件、跨公司拒绝、角色降级及写入分配拒绝，会员专项授权不变。Web 构建退出0，CRM回归21通过、1真实环境条件跳过；桌面1440/390截图已检查，覆盖负责人筛选和导出一致、完整详情只读、员工原授权入口保留。证据 `admin-all-backend.log`、`admin-all-build.log`、`admin-all-web.log`、`admin-all-customers-1440.png`/`390.png`。此项为真实 HTTP 后端集成和浏览器契约夹具验证，未部署线上，不等于云端浏览器已验收。
- 商城会员目录与金额（#130）：`scripts/test-backend.ps1 -Tests CommerceIntegrationTest,CustomerIntegrationTest,MemberOrderSheetTest` 退出0，43项通过、0失败/跳过，临时库验证未绑定来源/普通客户不入会员目录、会员姓名、未建账null与零值区分、分页筛选、冲正及跨公司/角色隔离。Web构建退出0；独立 `ADMIN_WEB_PORT=5194` 运行 `commerce.spec.ts member-amounts.spec.ts`，22通过、6真实环境条件跳过；其中 `@member-amounts-live` 随后连接本机5174前端与8080后端另跑2/2通过。已检查桌面与390px截图，金额使用字符串格式化避免大数精度损失，失败/失权清除旧金额，客户名可跳转。重启本机后端前确认新旧71个迁移文件逐字节一致；只读核对本机36客户均有会员绑定、36会员均有姓名、0金额账户，因此显示未建账，不造金额或修改会员关系。证据 `member-amounts-backend.log`、`member-amounts-build.log`、`member-amounts-web.log`、`member-amounts-live.log` 与 `member-amounts-*`/`member-live-*` 截图；不是生产验收。其余4项独立真实场景未重跑。
- 本机真实接口：隔离临时 PostgreSQL/Redis/Neo4j + 当前服务端 JAR，合成管理员/创始人/员工账号；`playwright.feedback.config.ts` 使用独占随机前端端口及真实 API 代理，`feedback-live.spec.ts` 桌面和窄屏2项通过、退出0。覆盖活动名单到当前活动业务记录、CSV确认后的会员10,000/2,000/8,000金额、员工树到文件页、修改未签草稿/回读/Word下载，以及普通员工HR403、未知活动404和非法姓名400。临时后端停止、对应容器及卷删除；未操作其他既有容器/展示库。
- 文件与隐私：仅显式映射现有字段，档案空值省略；合同保留模板基本条款与签署区，按用户要求对空工资/期限使用明确标记的前端演示值，服务端已有值优先；任意 profile JSON、身份证原文和未知草稿键不进入预览或导出。下载/打印前重新鉴权，403后清空旧资料；实际Word压缩包正文验证了中文、脚本样例转义及缺失字段省略。打印测试执行真实打印文档生成，仅替换系统打印对话框并核对正文无后台导航内容。
- 已用本机 Microsoft Word 只读打开档案、合成草稿及真实接口导出的草稿，导出PDF并逐页检查，档案样例单页无裁切；按用户后续要求补全基本条款及演示工资/期限后的合同样例重新渲染为2页，已逐页检查正文、页码和完整签署区；已检查员工树、文件页、账户入口的桌面和窄屏截图。结构与内容预览不代表劳动合同已签署或具有完备法律条款。
- `openspec.cmd validate --all --strict` 54项通过；`git diff --check` 无空白错误。证据位于忽略目录 `output/frontend-feedback/`：`backend-integration.log`、`build-final.log`、`admin-final.log`、`employee-final.log`、`crm-final.log`、`web-live.log`、`live-run.log`、`openspec-final.log`；`tree-*`、`files-*`、`profile-word-*`、`contract-word-*`、`live-contract-word-*` 为样例截图/渲染。
- 限制：未部署线上或核对生产库实际资料，未使用真实私有附件、实体打印机；原有独立真实场景（商城完整导入、HR单独草稿、CRM审批等）仍按环境条件跳过，不将本批2项真实链路外推为全部线上验收。未执行全仓后端/Flutter回归。历史异常姓名仅保留标记，不自动改名或清理。本次交付排除个人 `.idea/`、指标文件及 `output/` 中的配置、凭据、运行数据和截图；这些本地产物保留原位。

## 二期剩余项修复与本地验收（2026-12-11，Issue #130）

选人入口补齐（基于`c29f721`）：移动端“分享资料→选择同事”此前为独立平铺列表，现已接入同一组织树；网页CRM共用PeoplePicker同步覆盖客户负责人、服务团队与逐项授权。Flutter CRM分析及流程22/22、Web构建及CRM Playwright14项通过/1项真实HTTP未配置跳过，均退出0；未修改后端、账号或业务数据。证据`output/phase2-fixes/colleague-tree-*`，实际分享入口的合成夹具截图为`colleague-tree/share-colleagues-organization-tree-390.png`，核对树展开、多选、原授权不覆盖及冲突后已选保留。此补齐不代表云端或真机验收。

员工选择体验增量（基于`54da8a3`）：手机客户/线下业务负责人及参与员工复用现有组织树；网页合同归属员工、后备审核人改用部门→团队→员工，支持组织搜索及保留已选。员工列表补齐部门/团队ID与名称，不改数据权限，不新增数据库迁移。隔离后端Delivery/HrContract/AdminConsole 39/39、Web构建及hr/console Playwright 64/64、Flutter CRM分析与两组流程22/22均退出0；证据`output/phase2-fixes/tree-*`。原Flutter两项旧平铺点击步骤已适配为展开树后选择并复验通过；网页测试关闭5177临时服务时卡住，经只清理测试服务后正常退出0。安全覆盖跨公司/停用/待确认候选过滤，易用性覆盖组织展开、组织搜索和搜索后保留多选；未重做APK或云端验收。

对照用户提供的二期方案与《测试结果与规划差异》，跳过已签收的A01/A02云端页面操作、已测文件边界和登录必填；本次修复涉及的模块另作回归。用户已将范围限定为仓库代码，云端部署由其他人员负责。修复基于用户推送的`68dce9a6388823b7dabb58f335af377a9b4e09e7`继续；原表单、锁文件及认证测试已在该WIP基线中保留。本节不把原云端账号权限阻塞写成已解除。

| 项目 | 当前代码与验收边界 |
| --- | --- |
| D02 会员等级 | Web等级列已移除；移动旧会员仅回读，移除等级及绑定/编辑入口。保留来源快照和旧接口兼容，不删旧数据。 |
| D04 联合登记 | 手机接入参与+可选消费的单次提交，正数金额/数量、上传失败重试及同内容同键重试通过；真库验证80扣12.50余67.50、余额不足整体回滚、同键不重复扣款、失权重放拒绝。 |
| D05 修改与回读 | 普通员工从客户详情回读本人参与记录，提交PARTICIPATION_UPDATE后原值不变；按客户服务团队批准、失权拒绝及记录中的待审/撤回入口通过。不把旧交付独立审批冒充客户正文审核。 |
| D06 参与详情与附件 | V62保存地点/实际结果/专用附件；验证失败整笔回滚、文件不得跨公司或跨业务复用、原上传者撤权拒绝及清理保护；手机表单和本人参与过滤已验证。 |
| D07 合同 | V64同版DOCX/PDF持久生成、存储失败显式重试、状态完整性校验、签署附件人工确认、已签不可覆盖、终止留版本及新建修订通过。已核对中文PDF渲染，输出位于`output/contract-rendering/`；生成不是签署。 |
| D08 后备审核 | V63显式配置、配置版本与原因、普通ADMIN不自动具业务资格、自审/跨公司拒绝、恢复原待分派申请通过。客户/成员/交付专用路由保留，配置不授予额外业务写权限。 |
| D01及外部验收 | 指定管理账号的严格判定未放宽；云端账号映射、生产私有OSS、实体机及锁屏通知未在本轮验收。D03信息结构收敛仍为单独的体验建议，本轮未重构主导航。 |

本机Windows，Docker29.8.2、隔离PostgreSQL16.15/Redis/Neo4j、Maven3.9.9/Java21镜像及`D:/flutter`。证据均在Git忽略的`output/phase2-fixes/`；全程未连接云端业务库或签署真实合同。

| 命令与结果 | 证据和限制 |
| --- | --- |
| `scripts/test-backend.ps1 -DockerMaven -Tests CommerceIntegrationTest,CustomerIntegrationTest,DeliveryIntegrationTest,HrContractIntegrationTest,ContractDraftMigrationTest,ContractLifecycleIntegrationTest,ContractLifecycleTest,ReviewIntegrationTest,OssStorageIntegrationTest`：退出0，82项通过、无跳过 | `backend-final.log`。后续参与回读/待审增量另跑Customer/Delivery/Commerce专项47/47，退出0，见`participation-final.log`；不是82+47个独立用例。 |
| `scripts/test-backend.ps1 -DockerMaven -Tests ContractLifecycleIntegrationTest`：退出0，3/3 | `openapi-check.log`；导出并核对运行时OpenAPI新路径及PARTICIPATION_UPDATE说明。静态快照只同步相关差异，未无关重排旧接口。 |
| `scripts/test-backend.ps1 -DockerMaven -Tests ContractDraftMigrationTest`：退出0，1/1 | `migration-final.log`；V57→58补缺及含历史合同、草稿和参与数据的V61→64升级，原附件/日期/正文保持，升级后启用员工仍建草稿。 |
| Web `npm.cmd run build`；`npx.cmd playwright test --config playwright.admin.config.ts hr.spec.ts console.spec.ts activities.spec.ts --workers=2`：均退出0，70/70 | `web-build-final.log`、`web-final.log`，1440px/390px，包含生成失败重试、待签/签署区分及后备配置。页面HTTP使用契约夹具，非云端UI签收。 |
| Flutter CRM分析退出0；`flutter test --no-pub --dart-define=USE_MOCK=false test/crm_sharing_test.dart test/crm_release_entry_test.dart`：退出0，22/22 | `flutter-analyze-final.log`、`flutter-final.log`，含上传重试、参与回读/提审/撤回及旧会员只读；这是客户端契约夹具。 |
| `openspec.cmd validate --all --strict`：退出0，54/54；`git diff --check`：退出0 | `openspec-final.log`。保留云端、正式OSS和Android设备/打包的未完成任务，不归档全部change。 |
| 非Mock Android调试APK构建：退出1，未生成本轮APK | `android-build.log`：Gradle下载PKIX证书链错误；仅对进程使用Windows现有信任库重试仍失败，见`android-build-system-trust.log`。未关闭TLS验证或修改系统信任设置，不把Dart测试通过当作Android打包通过。 |

安全/隐私证据包括实时客户范围、附件失权和指定管理账号；可靠性证据包括联合事务、幂等、失败重试及不可变合同历史。合同对象存储使用显式端口替身，OSS专项使用本机测试端口，不代表生产供应商已验收。早期失败（新测试状态码、夹具清理和标签匹配）保留在`backend-complete.log`、`web-tests.log`，修正后以上述复验为准；原型、任务勾选和历史通过不能替代外部环境验收。

### C 员工手机链路核对（2026-12-11，真机手册 C01–C09）

用户提供的《二期业务链：四人真机测试手册》要求 C 用真实 Android 手机完成 C01–C09。本批没有测试环境卡、非 Mock APK 和真机，按用户确认的口径改为“代码 + 自动化用例”核对；下表只证明当前工作树与隔离夹具，真机页面、跨端截图、锁屏通知和正式测试账号仍记为未执行，不计为真机通过。

| 用例 | 核对结论（代码与隔离用例） | 证据 | 真机步骤 |
| --- | --- | --- | --- |
| C01 名称发现与申请 | 名称目录只回读名称与客户编号；读取申请按范围勾选、原因必填，未选范围或无原因时按钮不可提交且服务端返回400；获批前工作列表不含未分享客户，员工档案区没有直接编辑入口。 | `crm_sharing_test.dart`“名称目录独立申请只读…”“读取申请未选范围或未填原因不能提交…”；`CustomerIntegrationTest.readRequestUsesDelegableRangeAndNeverGrantsWrites` | 未执行 |
| C02 跟进与图片 | 表单含跟进方式、本次跟进、内容、下次跟进时间和图片；上传完成前不可提交，上传失败可重试且重试沿用同一幂等键，返回后列表新增一条并可打开图片或下载附件；服务端覆盖 PNG 上传、幂等、回读和他人越权读取404。 | `crm_sharing_test.dart`“员工只读已分享字段，跟进上传失败可重试…”；`CustomerIntegrationTest.c02EmployeePngFollowupIsIdempotentAndCanBeReadBackWithoutLeakingIt` | 未执行 |
| C03 修改资料 | 只提交本人获授的字段并附原因；提交后正式档案仍为旧值，本人自审403，驳回原因必填且旧值不变，第二次通过后回读`qa_new`并能对应同一申请。 | `crm_sharing_test.dart`“员工只提交授权字段并可撤回…”“员工核对授权投影后…”；`CustomerIntegrationTest.c03RejectedWechatStaysOldThenSecondApprovalChangesOnlyRequestedField` | 未执行 |
| C04 扣款边界 | 未授`collection:memberDebit`时不显示登记入口；0与三位小数由客户端拦截，80.01由服务端409；失败后余额与已用不变、无成功消费；非会员客户即使被授扣款范围也返回404，不建账户或流水。 | `crm_sharing_test.dart`“会员期限结束，消费权限…扣款重试不换键”；`CommerceIntegrationTest.c04c05ExactAcceptanceAmountsRejectInvalidDebitsAndReverseOnlyOnce` | 未执行 |
| C05 正常扣款 | 12.50记一笔，总额100.00、已用32.50、余额67.50；同键并发只记一笔；空原因冲正400，冲正后回到100/20/80且重复冲正409。 | 同上，冲正部分同时对应A05 | 未执行 |
| C06 不先建活动 | 客户详情可先登记线下业务、无需预建活动；员工“我的 → 线下活动”按`employeeId=本人`只读回读标题、客户、日期与状态，详情展示负责人和参与员工，不出现登记或修改入口。 | `crm_release_entry_test.dart`“客户业务可先登记，无需预建活动”；`crm_sharing_test.dart`“我的线下活动只回读…” | 未执行 |
| C07 事后关联 | C侧只读回读同一参与记录（客户端用例）；网页端活动名单按客户/员工分组、关联冲突清除过期选择由`activities.spec.ts`覆盖，本轮已重跑。 | `crm_sharing_test.dart`“我的线下活动只回读…”；`web/tests/admin/activities.spec.ts`“名单按客户和员工分组…” | 未执行 |
| C08 旧交付状态审核 | 结束活动/确认交付的状态流转与独立审核路由由后端`DeliveryIntegrationTest`、`ReviewIntegrationTest`及网页“分派审核人只看差异、驳回须填原因”覆盖；申请与审核由B/D操作，真机未执行。 | `DeliveryIntegrationTest`9/9、`ReviewIntegrationTest`9/9；`crm/customer-workspace.spec.ts`“分派的客户审核人…” | 未执行 |
| C09 参与与扣款同笔提交 | 员工登记参与不勾消费只增事实；勾消费超余额时参与与流水整笔回滚；合法金额时各一条并关联，同键重试不重复扣款；修改已存参与内容走客户审核，自审403、独立审核通过后更新且不重复扣款。 | `crm_sharing_test.dart`“员工参与与扣款联合提交…”“参与附件失败可重试…申请修改和撤回”；`CommerceIntegrationTest.participationAndDebitCommitTogetherAndReplayDoesNotChargeTwice` | 未执行 |

本轮发现与处理：

- C09原子用例此前漏掉`PUT /customers/{id}/service-team`与`POST /customers/{id}/change-requests`的`Idempotency-Key`，服务端按缺失必填头返回400；接口与Web都要求并携带该键，属用例缺陷，补齐头部后通过，产品代码未改。
- C04补充非会员扣款断言（404，且无账户/流水）；C01补充“未选范围或未填原因不可提交”的客户端断言；C06补充员工“我的 → 线下活动”只读回读与详情人员字段断言。
- C02、C03的后端用例为本批新增，覆盖PNG跟进与驳回后旧值、二次通过；C04/C05按手册金额（100/20/80、12.50、80.01、0、三位小数）补齐。

| 命令与结果 | 证据和限制 |
| --- | --- |
| Flutter CRM分析退出0；`flutter test --no-pub --dart-define=USE_MOCK=false test/crm_sharing_test.dart test/crm_release_entry_test.dart`：退出0，24/24（分享20、入口4） | `c-accept/c-final-analyze.log`、`c-accept/c-final-flutter.log`；HTTP契约夹具，不是真机。 |
| `scripts/test-backend.ps1 -DockerMaven -Tests CustomerIntegrationTest,CommerceIntegrationTest`：退出0，42/42（Customer 24、Commerce 18） | `c-accept/c-backend4.log`；隔离PostgreSQL/Redis，全为合成数据。前两次失败均因用例漏幂等键，见`c-backend3.log`，修正后以本次为准。 |
| `scripts/test-backend.ps1 -DockerMaven -Tests DeliveryIntegrationTest,ReviewIntegrationTest`：退出0，18/18（各9） | `c-accept/c-backend-delivery.log`；覆盖活动结束/交付状态、审核分派与驳回。 |
| Web `npm.cmd run build`：退出0；`playwright test --config playwright.crm.config.ts --workers=2`：退出0，14通过、1跳过 | `c-accept/c-web-build.log`、`c-accept/c-web-crm.log`；跳过项为`@crm-live`真实HTTP用例，需已配置后端。 |
| Web `playwright test --config playwright.admin.config.ts activities.spec.ts commerce.spec.ts --workers=2`：退出0，22通过、4跳过（1440px/390px） | `c-accept/c-web-admin.log`；跳过项为`@member-sheet-live`、`@commerce-live`真实服务用例。 |
| 未执行：非Mock APK构建与安装、真机登录与截图、锁屏推送、C07/C08的B/D真机操作 | 无测试环境卡、APK与设备；Android打包仍受既有Gradle证书链问题阻塞（见上表），不以Dart或夹具通过代替。 |

## 客户授权与审核修订（2026-12-06，Issue #130）

商城二十列原表：隔离 PostgreSQL 18 / Redis 实跑 `CommerceIntegrationTest,MemberOrderSheetTest,SpreadsheetFilesTest`，18 项通过（七列既有契约、长号/金额/日期、同单冲突、越权及无业务写入）。Web 构建通过；商城浏览器模拟用例 16 项通过；另起空库运行 `@member-sheet-live`，桌面与窄屏各一次从登录、下载模板、上传合成原表到核对后复查经营数据，2/2 通过。这里验证的是只读预检，不覆盖金额入账、真实供应商样本或正式岗位签收。

本地 Windows 工作树基于 `ca85807`，含 Web 草稿冲突修复；隔离数据库不使用生产客户数据。

移动端创始人编辑冲突：`flutter test --no-pub --dart-define=USE_MOCK=false test/crm_release_entry_test.dart` 4/4，`flutter analyze --no-pub` 通过。HTTP 夹具验证新版联系人重排、远端改电话与本地改职务同时保留、核对后才提交及失权后清空。Windows 本机隔离 PostgreSQL 18 空库迁移至 V57，`mvn -B -f server/pom.xml -Dtest=CustomerIntegrationTest test` 21/21，验证详情中的编辑能力区分创始人与员工。未使用生产资料，未做真机签收。

活动历史增量（基于 `1ed39bb`）：`scripts/test-backend.ps1 -Tests DeliveryIntegrationTest` 在新建数据库迁移至 V56，8/8 通过。HTTP 覆盖独立登记后明确关联、部分失败回滚、去重名单、跨租户和权限边界；重放无重复审计、原日期/标题/交付状态不变。`npm run test:e2e -- activities.spec.ts --workers=2` 桌面和窄屏合计 6/6，通过的是浏览器契约夹具（包含 409 后丢弃过期选择），不是生产业务数据。Web 生产构建及 OpenSpec 严格校验 54/54 通过。

| 检查 | 结果及边界 |
| --- | --- |
| `scripts/test-backend.ps1` | Maven 668 项，0 失败、0 错误、3 跳过；隔离 PostgreSQL 执行 V54/V55，客户集成测试 20 项通过；见 `output/phase2-backend-acceptance.log`。 |
| Flutter `analyze --no-pub`、`scripts/test-flutter.ps1` | 分析通过；HTTP 契约 95 项通过，Mock 模式 492 项通过、4 跳过。不代表设备离线通知送达。 |
| Web `npm run build`、Playwright | 构建通过；Admin 76 通过/2 跳过，Legacy 48 通过/6 跳过，CRM 12 通过/1 跳过。覆盖版本冲突后保留草稿并人工核对，以及授权到期、重查未返回时立即移除资料和编辑框。未启用的真实 HTTP 用例不计通过。 |
| `c965f48` 真实 HTTP，隔离 PostgreSQL、Redis 与本机 JAR | `@crm-live` 1/1：员工提审、主负责人批准、员工回读及隐藏字段核查；`@commerce-live` 2/2：桌面与窄屏七列模板导入、跳过无效行、重放、钻取、CRM 订单回查。仅用合成账号，未测试 20 列金额台账。 |
| `openspec.cmd validate --all --strict` | 54 项通过；规格通过不等价于业务签收。 |

客户关联任务增量：隔离 PostgreSQL 16 迁移至 V57，`scripts/test-backend.ps1 -Tests CustomerIntegrationTest` 21/21，覆盖稳定绑定、同名排除、去重、双重权限和授权失效。Web 生产构建及 CRM Playwright 14 项通过（1 项 live 在独立环境运行）；Flutter CRM 分析通过，`USE_MOCK=false test/crm_sharing_test.dart` HTTP 夹具 8/8，验证 320dp、1.5 倍字、只读打开和权限到期清除。隔离 API 浏览器回归 `@crm-live` 1/1、`@commerce-live` 2/2；后者仍是七列导入。OpenSpec 严格校验 54/54。

人事访问修订：`npm run build` 通过，`playwright test --config playwright.admin.config.ts hr.spec.ts --workers=2` 桌面/窄屏 14/14，OpenSpec 54/54。`mvn -q -f server/pom.xml test-compile` 通过；本机 Docker 命名管道超时，未将编译计为数据库权限验收。数据库测试及合并结论以本修订的 PR 门禁为准。

初始合同草稿（V58）：Windows 隔离 PostgreSQL 18 + Redis，Maven `-Dtest=HrContractIntegrationTest,ContractDraftMigrationTest test` 15/15，无跳过。覆盖 V57 存量补缺、保留归档、正式启用、重复初始化、版本与越权、旧合同提醒隔离。仅使用合成数据和真实本地 HTTP，不是签署或生产账号验收。

同批 Web 构建、后端打包及 OpenSpec 严格校验（54/54）通过。Admin Playwright `hr.spec.ts` 桌面/窄屏 16/16，含 409 后人工对照并重提。`hr-draft-live.spec.ts --workers=1` 在上述隔离环境另跑 2/2，浏览器经真实 API 完成登录、填写及回读；两个视口共用临时库，非安卓真机。运行时 OpenAPI 的草稿 GET/PUT 已同步到静态契约。

会员台账（V59，基于 `c05138c`）：Windows 隔离 PostgreSQL 18 / Redis，`CommerceIntegrationTest,MemberOrderSheetTest,SpreadsheetFilesTest,CustomerIntegrationTest` 41/41 通过。合成订单实付 10000、期初已用 2000，余额 8000；到期后扣 500 余 7500；两笔并发 7000 仅一笔成功。跨批测试验证期初按先后两笔分摊、重复订单跳过、来源已省变化不重复扣款。另验失权拒绝重放、明细权限不返回余额、全额冲正及管理员导出。真实隔离浏览器使用两个合成客户跑 `@member-sheet-live`，桌面/窄屏 2/2 完成预检、手选客户、确认、查看流水并下载 XLSX；Flutter HTTP 夹具 `crm_sharing_test.dart` 15/15、分析通过。旧七列导入和次数权益未迁移、未删除。

多客户原表（基于 `f9c17fb`）：同一组四个后端测试类 42/42，通过完整来源组选择、跨组重号/漏选拒绝、不同客户原始地址隔离及重放验证。`@member-sheet-live` 桌面和窄屏 2/2：从两组来源手选一组、凭理由补正空白累计已省、手选客户、确认余额 8000、核查流水并导出。另跑商城页面回归 16/16。补正不覆盖既有余额，不允许跳过支付/实付校验。

V60 外部逐笔补记：同一隔离环境下上述四个后端测试类 43/43 通过；覆盖过时/跨客户来源、不足正差、过时累计、凭据重用的整笔回滚、幂等重放与私有理由隔离。桌面及窄屏 `@member-sheet-live` 2/2 用合成原表入账，后续来源已省 2050、本地已用 2000，按独立凭据补记 50 后余额由 8000 变为 7950；浏览器核对流水并下载。这里未测试真实退款，也不根据负差自动冲正。

本机 V59 全库首次运行非全绿：有 Neo4j 不可用、PostgreSQL 连接耗尽，以及反向日期筛选错误；日期错误已修复并由定向集覆盖，不以定向通过替代全库。参与记录与扣款联动、合同文件及签署状态、正式管理账号和私有 OSS 当时按二期计划（Git `8f69d2f:docs/phase2-closure-development-plan.md`）分别验收。以上本地结果不代表生产、正式设备或私有附件签收。

移动员工修改申请增量：`flutter test --no-pub --dart-define=USE_MOCK=false test/crm_sharing_test.dart` 在 Windows 上通过 12/12 项。新增用例覆盖 409 后保留已改值、同步未改值并要求人工核对，字段失权而客户仍可见，授权到期关闭已展开的日期弹层，以及联系人重排后仍修改原 ID。这是 HTTP 契约夹具，不是生产写入或真机验收。

## 二期活动重放与本地闭环（2026-12-04，Issue #130 / PR #131）

本次基于 `8f811bfa5715e3ad6c35d67767c49ce7fbe6a5cc` 增量修复活动预检回显原批次，并同步接口、V52/V53 数据库说明与产品计划。环境为 Windows、Java 21、本地 Docker PostgreSQL/Redis/Neo4j、Chromium 及 Pixel_8_Pro 模拟器；全部新增业务样本均为本地合成数据。本次没有更改移动端代码或已发布迁移，使用前轮已安装的真实 API 调试 APK。

| 检查 | 实际结果 |
| --- | --- |
| `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests DeliveryIntegrationTest` | 退出0，7项通过、无跳过；从空库执行迁移并成功打包。覆盖正常导入、原文件回执、不同文件全重复回滚、跨公司与上传者隔离、归档后原文件识别及交付独立审批。日志 `output/local-docker/closure-backend.log` |
| `npm.cmd run build`；`npx.cmd playwright test --config playwright.admin.config.ts activities.spec.ts --workers=2` | 均退出0，类型检查/生产构建通过；桌面与390px共4项通过。覆盖同文件重传回显原批次、跳过数量、确认禁用及无可导入行提示。日志 `closure-web-build.log`、`closure-web-tests.log` 位于同一忽略目录 |
| `node output/local-docker/closure-live.cjs` | 退出0，24项真实本地 HTTP/浏览器检查通过。实际上传与重传活动文件；CRM 非法手机号、重复检测、组合筛选、中文模板导入、单联系人提审、隐藏字段保护、空理由驳回拒绝、批准回读与撤权；年卡核销后剩余2次且同键不多扣；创始人分别申请结束和交付、本人自审403、独立创始人批准后员工回读同记录；订单会员引用、CRM订单关联及筛选XLSX导出。报告 `output/local-docker/closure-live.json` |
| 导出内容与运行环境 | XLSX 内37位订单号、27位会员号均为文本单元格，前导零和完整值与导入一致；当前筛选导出仅含对应订单。API/Web已重建且容器健康；活动库补入沙龙、赛演、企业参访、私宴共4条合成演示活动 |
| Android 观察 | 在线模拟器员工“线下活动”列表显示实际新增的“冬日艺术沙龙（演示）”及“活动已结束/服务已交付”，对应本次真实API审批记录。截图 `output/local-docker/closure-android-current.png`；仅证明该页面回读，不作为整套Android交互或实体机推送验收 |
| `openspec.cmd validate --all --strict`；`git diff --check` | 退出0，54项规范通过，差异无空白错误 |

安全验证覆盖跨公司/角色/字段隔离、越权直改和自审拒绝；可靠性验证覆盖同文件重放、核销幂等及空批次回滚；窄屏页面提供可操作性证据。浏览器实际回执截图在 `output/local-docker/closure-activities-replay.png`。

仍未签收：本机API没有OSS访问凭据或实例角色，上传/私有附件、合同归档修订与历史下载无法走真实对象存储；推送凭据及实体手机未配置，无法验证锁屏/后台/进程回收通知；正式供应商文件、岗位字段矩阵和共享环境签收也未提供。本轮不重跑全量回归或等待CI，不把上述环境依赖标记为完成。

## 二期 CRM、客户修改审核与订单表格（2026-12-01 / 2026-12-02 复验，Issue #105 / #107）

本批基于 `e37199a116b4c4d4996dcdcc6da8059aa4237f5d`（PR #128 已合并至 `main` `56d2c57`），并于 2026-12-02 在 `ca702ad` + 本地 Vite 代理调整（`web/vite.config.ts`）上完成全栈复验。环境为 Windows、Java 21、隔离 Docker PostgreSQL 16 / Redis 7 / Neo4j 和 Chromium，使用合成客户、订单及临时账号。只追加 Flyway V49–V51，未修改 V1–V48。

| 集中验证（2026-12-02 全栈复验） | 结果与证据 |
| --- | --- |
| `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1` | 退出 0，655 通过、3 条件跳过、0 失败（共 658 项，含联系人实际变更审批修复）；构建和打包成功。见 `output/acceptance-20261202/backend-full.log`。 |
| Web `npm.cmd run build` | 退出 0，`vue-tsc --noEmit` 与 Vite 生产构建通过。见 `output/acceptance-20261202/web-build.log`。 |
| Web `npm.cmd run test:e2e -- --workers=1`（隔离真实后端 `127.0.0.1:18088`） | 退出 0，72 通过、0 跳过、0 失败；其中 2 项 `@commerce-live` 真实 HTTP/数据库写入覆盖桌面与 390px 的非创始人 403 拦截、JSON 重放、`.xlsx` 模板下载、CSV 五态预检与跳过问题行确认、金额汇总及 CRM 批次回查。见 `output/acceptance-20261202/web-admin-commerce-live.log`。 |
| Web `npm.cmd run test:e2e:crm -- --workers=1`（隔离真实后端 `127.0.0.1:18088`） | 退出 0，10 通过、0 跳过、0 失败；补齐 `@crm-live` 真实三角色审批复跑（创始人建档与逐项授权 → 员工不可见隐藏手机号、提审微信号且原值暂不变 → 直属上级审批仅见本次 Diff 不泄露隐藏字段 → 批准后员工回读新值与记录），同时覆盖表格预检导出、格式校验聚焦与 320/390px。见 `output/acceptance-20261202/web-crm-live.log`。 |
| Web `npm.cmd run test:e2e:legacy -- --workers=2` | 退出 0，48 通过、6 条件跳过、0 失败。见 `output/acceptance-20261202/web-legacy.log`。 |
| `flutter analyze --no-pub`；`powershell -ExecutionPolicy Bypass -File scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat -ResultsDirectory output/acceptance-20261202/flutter` | 均退出 0，分析无问题；HTTP 套件 94 通过，Mock 490 通过、4 条件跳过。见 `output/acceptance-20261202/flutter-analyze.log`、`output/acceptance-20261202/flutter/`。 |
| `openspec.cmd validate --all --strict`；`git diff --check` | 均退出 0，OpenSpec 54 项通过。见 `output/acceptance-20261202/openspec.log`。 |

非功能证据：访问安全由真实隔离后端测试验证隐藏字段不能搜索/筛选/导出、跨公司拒绝、审核差异裁剪（含联系人变更）和撤权后附件拒绝；可靠性由旧库升级、幂等重放、审批版本冲突与订单确认二次校验覆盖；窄屏可用性由 320/390px 浏览器布局、焦点和截图检查覆盖。Android 真机与正式通知通道、正式岗位与供应商实际文件样本以及大数据量性能指标仍待外部签收。

## 合同生命周期与非 CRM 后备审批（2026-12-11，Issue #130）

2026-12-17 本地复核（仅 `pandora-local` 演示公司）：`scripts/test-backend.ps1 -Tests 'SignedOriginalIntegrationTest,AdminConsoleIntegrationTest,ContractIntakeIntegrationTest,ContractLifecycleIntegrationTest,HrContractIntegrationTest,OrganizationIntegrationTest'` 在隔离数据容器通过 55 项；Web `npm run build` 通过，`contracts-v4.spec.ts`、`workbench.spec.ts` 和 `login.spec.ts` 共 22 项桌面和移动端模拟接口测试通过。核对历史筛选、当时的恢复启用材料校验、待确认用户的管理员查看及同版本下载。恢复规则现已由 #168 的账号启停验证替代。真实本机页面已验证会员侧栏金额与历史表、员工档案切换、待确认人员的草稿下载、3 份未签草稿、待归档空态及 9 页劳动合同翻页和专注阅读。转待签、选择待归档合同与上传签署件的前端测试为模拟接口，没有向日常库提交签署操作。数据库回读 23 人文件，20 份归档样本、3 份草稿，状态和入职日期未变；以上均不证明真实签署。日志见 `output/pandora-shad/contracts-v2/` 及其 `supplement/` 子目录，本地测试文件不提交。


本批在 `main@d53df82`（PR #145 合并后）的 `feature/130-d06-closure` 上实现 V62/V63。环境为 Windows、Java 21、隔离 Docker PostgreSQL 16/Redis 7/Neo4j，空库迁移成功到 V63；证据位于忽略目录 `output/phase2-d/`。

- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests 'ContractLifecycleIntegrationTest,ContractGenerationFailureIntegrationTest,ReviewFallbackIntegrationTest'`：退出 0，6 项通过（合同状态机/归档/终止/提醒 2、生成失败重试 1、后备配置/自审/恢复 3）。见 `P2-1211-D06-newtests.log`。
- 受影响回归 `ContractDraftMigrationTest,HrContractIntegrationTest,ReviewIntegrationTest,MultiFounderReviewIntegrationTest,ReviewPolicyTest,BackendIntegrationTest`：更新异常文案断言后 `BackendIntegrationTest` 18/18 通过，其余 5 类 0 失败；首轮 51 项中仅该文案断言失败。见 `P2-1211-D06-regression.log`、`P2-1211-D06-backend-fixed.log`。
- 全量 `scripts/test-backend.ps1`：689 项通过 686、跳过 3、失败 0、错误 0，退出 0，构建与打包成功。为适配隔离 PostgreSQL 连接上限，测试上下文 Hikari 连接池限制为 6；此前默认连接池在完整套件中耗尽连接，已记录为环境问题并以该限制复跑通过。见 `P2-1211-D06-backend-full4.log`。
- `web npm.cmd run build`（vue-tsc + Vite）退出 0；`openspec.cmd validate --all --strict` 54 项通过。
- D01 手机端审批界面已在 Android Pixel 8（API 35）模拟器 + 隔离 annual-2026 真实后端复测：D 查看申请人/字段 Diff、空理由拦截、填写理由驳回、C 回读理由、D 自提自动转创始人 B 且禁止自审均通过；截图与 HTTP 证据见 `output/phase2-d/P2-1211-D01-mobile-screen*.png`、`P2-1211-D1-D01-mobile-http.json`。模拟器不等同正式设备签收。
- 未执行/外部阻塞：真实私有 OSS 的合同生成文件归档下载、浏览器完整签署链路、Android 真机厂商推送后台/锁屏、正式岗位样本。不得以本批 API 或模拟器测试替代这些签收项。

## 二期商城文件导入与经营概览（2026-11-25，Issue #107）

本次工作树基于 C 的提交 `f57725c72f21eeeaeb05cbeee119112cd033ef6e`。环境为 Windows、Docker Maven 3.9.9 / Java 21、PostgreSQL 16.15 和 Redis，浏览器为 Chromium。输入为合成文件和隔离账户。

- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -DockerMaven -Tests CommerceImportParserTest,CommerceIntegrationTest,CommerceMigrationUpgradeTest,CustomerDraftTest,CustomerIntegrationTest,AdminConsoleIntegrationTest` 退出 0，36 项通过。覆盖 Flyway 空库和 V36→V39、同文件并发只生效一次、旧版本保护、错误整批回滚、同条件精确金额、C 客户绑定及跨角色、跨公司拒绝。
- `mvn.cmd -B -f server/pom.xml "-Dtest=CommerceIntegrationTest#publishesCommerceOpenApi" verify` 在同一隔离数据环境退出 0，最终运行时契约断言通过。商城 5 个路径及其响应 schema 同步至快照。
- `npm.cmd run build` 与 `npm.cmd run test:e2e -- --workers=2` 退出 0，46 项通过。其中 2 项使用本地真实 HTTP/数据库，在桌面和窄屏分别验证 C 客户绑定、商城文件导入、重放、金额分组和批次回查。夹具用例验证 320px、键盘操作、异常定位和失权清理。
- 商城接入原后台布局后，使用独立演示库在 1440px 和 390px 复验共用会话、原有四个栏目往返、订单批次回查及文件幂等重放。截图位于 `output/commerce-preview/shared-desktop.png` 和 `shared-mobile.png`。
- 中文展示调整后，Web 构建通过，48 项桌面和窄屏浏览器回归通过，2 项需单独启用的写入式真实导入用例沿用首轮验收。本轮在英语浏览器中用 1700px 和 390px 加载已有演示数据，复验中文日历、人民币和美元、原编号展开及查询、日期筛选和批次回查。截图位于 `output/commerce-preview/` 下的 `overview-zh-*.png` 和 `members-zh-*.png`。
- 订单明细调整后，Web 构建通过，50 项浏览器回归通过，2 项写入式真实导入用例沿用首轮验收。使用已有 24 笔数据在 1700px 和 390px 核对 10、10、4 笔分页与页码。延迟真实明细请求时，保留原列表和滚动位置。响应后显示 2 笔已取消订单及可见的返回按钮，返回可恢复第 2 页。浏览器回归同时覆盖筛选条件、请求失败后保留原页及重试。截图位于 `output/commerce-preview/` 下的 `orders-page-*.png` 和 `orders-group-*.png`。
- `openspec.cmd validate --all --strict` 共 52 项通过。复验截图位于工作树忽略目录 `output/commerce-verification/`。对接条件及联合验收未完成项见 [二期商城任务](../openspec/changes/phase2-commerce-overview/tasks.md)。

## 首页月历复用与日志关联任务（2026-11-17，Issue #94）

基线 `70f97503dc4ee5dd0f5fac163baa61118b0b4782`，工作分支 `feature/94-home-calendar-diary-tasks`，本段结果对应本次提交前的实现工作树。首页摘要等高、顶部排列并增加深棕圆点，个人事项直接复用公司月历；日志正文下以紧凑黄色“关联任务”下拉框多选本人参与且 RECEIVED 的任务，排除 FEEDBACK 待验收候选，保留可读的历史关联，详情/历史回显，移除右上角下属日志入口。用户在本机验收并提出调整后，已明确授权提交及创建 PR；该授权不替代未完成的设备验证。未部署线上服务。产品边界由现有 [首页 tasks](../openspec/changes/home-company-daily-todos/tasks.md#7-首页月历复用与摘要布局2026-11-17) 和 [日志 tasks](../openspec/changes/log-task-linkage/tasks.md#今日任务选择2026-11-17) 维护。

环境：Windows/PowerShell、Java 21.0.6、Maven 3.9.15、Flutter 3.38.7/Dart 3.10.7、Docker Desktop 29.9.2；过程证据位于忽略目录 `output/home-log-verification/`。

- 本机原无数据运行镜像。按 `deploy/runtime/Dockerfile` 构建 `collaboration-data-runtime:local`，保留 PostgreSQL16/Redis7/Neo4j5.26/Java21 组成；Docker Hub及PG软件源网络失败后，临时 Dockerfile 使用镜像下载入口和 Debian 镜像源，保留软件包签名校验，未改仓库部署文件。镜像 ID `sha256:248c243df9f5d97a9b76817ddc1bf33f2937572384cd727ffa4511441f3c2afa`，构建退出0，证据 `image-build-final.log`。数据库从空库由服务端 `db/migration` 执行32个正式迁移，成功到V34，未使用 `deploy/postgresql` 模型，也无本次新增迁移。
- 后端执行 `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests 'PersonalTodoIntegrationTest,TodoDraftTest,LogTaskLinksTest,LogWorkflowServiceTest,LogEditWindowTest,CurrentLogContractIntegrationTest,LogSubordinateContractIntegrationTest,BackendIntegrationTest,TaskDispatchIntegrationTest#dailyLogWorkflowKeepsDraftPrivateAndHistoryConsistent'`。首次59项中，新增端点/日志及其他专项41项全部通过；`BackendIntegrationTest` 新夹具创建任务漏传幂等键，导致该组4失败1错误（包含连带失败），退出1，保留 `backend-final.log`、`backend-first-reports/`。补齐夹具幂等键后仅重跑 `-Tests BackendIntegrationTest`，18项全部通过，verify/JAR成功，退出0，证据 `backend-recheck.log`、`backend-recheck-reports/`。最终59个不同用例均通过，不将首次失败或重复执行计成新增通过数；本轮不是全量后端回归。
- 真实HTTP→应用层→PostgreSQL验证月网格分页、跨月事项仅返回一次、邻月边界、本人/上级/管理员/他司隔离、非法月份和参数拒绝；日志草稿→提交→任务完成后保留→正文与任务修改→版本历史→省略保留/空数组清空通过。未接收/已完成新增、非参与人、可读但未参与管理者、非法数组及旧版本均拒绝，正文/关联/版本失败回滚。保留服务端下属日志读取权限既有测试，仅移除客户端入口。
- Flutter集中回归 `flutter test --no-pub --dart-define=USE_MOCK=true --dart-define=HOME_VISUAL_CAPTURE=true test/home_summary_navigation_test.dart test/home_shared_calendar_test.dart test/diary_today_tasks_test.dart test/personal_todos_test.dart test/home_prototype_layout_test.dart test/home_daily_todos_visual_test.dart test/calendar_agenda_test.dart test/calendar_movement_test.dart test/calendar_drag_widget_test.dart test/recent_logs_acceptance_test.dart --reporter expanded`：94通过、1既有跳过、退出0（`flutter-final.log`）。新增邻月HTTP响应边界测试后 `personal_todos_test.dart` 17通过、退出0（`personal-todos-grid-http.log`）；个人改期确认提示修正后 `home_shared_calendar_test.dart calendar_movement_test.dart calendar_drag_widget_test.dart` 24通过、退出0（`calendar-confirmation-final.log`），不累加重复用例。
- 真实模式HTTP适配器套件 `diary_task_links_contract_test.dart week6_log_contract_test.dart subordinate_log_range_http_test.dart`：9通过、退出0（`http.log`）；验证发送taskIds与兼容省略语义，HTTP适配器测试不能替代上述真实数据库结果。全项目 `dart analyze` 无问题、退出0（`analyze-final.log`）；最后小范围提示与测试修改另执行受影响分析，结果见 `analyze-followup.log`。
- 界面验证包括320/360/390/480dp、文字放大、等高圆点、长按日期创建、长按记录拖动、跨月区间/颜色/完成状态保持、个人与公司独立选日、换号清理、候选完整分页及历史已完成关联。截图 `../home-prototype/flutter-390-top.png`、`../home-prototype/flutter-390-agenda.png`、`diary-today-tasks.png` 为组件实际渲染及测试数据，非设备截图。
- 本机真实后端浏览器验收入口 `http://127.0.0.1:18081/preview.html`，Flutter Web使用 `USE_MOCK=false`、API `http://127.0.0.1:18080/api`。独立容器 `workpanel-home-log-acceptance` 从正式Flyway空库升级，再执行现有年度虚构场景B1及V2–V6，未访问生产库。已通过浏览器登录 `zhou`，创建“验收：拖动调整个人日程”，PostgreSQL确认2026-11-17、version1；页面保留供用户操作，截图 `browser-acceptance.jpg`。窗口外框提供320/360/390/480宽度切换，仅位于忽略目录，不修改产品页面。原生产Web入口因不支持Android安全存储而阻止日志编辑；因此本机验收另用 `output/home-log-verification/acceptance_main.dart` 入口，保留真实产品Widget、会话认证、HTTP仓储和服务端，只将会话保存及本地DraftStore替换为当前页面内存，外框明确标注刷新即清空。这是临时平台适配，不代表生产Web新增草稿能力，也不能作为Android加密持久化证据；服务端提交数据仍持久化到独立数据库。
- `flutter build web --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://127.0.0.1:18080/api` 退出0（`web-build.log`）；最后 `flutter build apk --debug --no-pub --dart-define=USE_MOCK=false` 退出0（`apk-final.log`），产物 `mobile/build/app/outputs/flutter-apk/app-debug.apk`。`openspec.cmd validate --all --strict` 49通过、0失败、退出0（`openspec-delivery.log`），`git diff --check` 退出0。运行时OpenAPI真实导出后只保留新月份路径与taskIds属性两项语义增量，测试生成的无关AI检索指标已恢复。

以上为首轮实现验证。按用户反馈完成固定卡片底部按钮、统一快速日期/时间面板、个人事项直接移动、去除日历顶部提示和自动消失的黄色底部提示后，追加以下集中验证；此前的个人改期确认与行内胶囊布局已被替换。

- `flutter test --no-pub --dart-define=USE_MOCK=true` 受影响批次首轮138通过、2跳过、5失败（`flutter-feedback.log`）。修复嵌套滚动控制器、日历诊断字段及旧节假日提示断言后，日志/日历定向复验34通过、退出0（`flutter-feedback-repair.log`）；AI工作台改用实际HTTP模式执行，与日志契约合计18通过、退出0（`http-ai-feedback.log`）。只收紧 RECEIVED 候选后，日志组件4通过、退出0（`diary-received-feedback.log`）；不累加重复用例，不声称全项目套件通过。
- `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests 'LogTaskLinksTest,LogWorkflowServiceTest,LogEditWindowTest,CurrentLogContractIntegrationTest,BackendIntegrationTest,TaskDispatchIntegrationTest#dailyLogWorkflowKeepsDraftPrivateAndHistoryConsistent'`：34通过、0失败、退出0，JAR成功（`backend-feedback.log`）。包含新增FEEDBACK关联拒绝、原有关联完成/待验收后保留及事务一致性。
- 最终 `flutter analyze --no-pub` 无问题、退出0（`analyze-received-final.log`）；真实HTTP Web验收入口构建成功、退出0（`web-feedback-build.log`）；`flutter build apk --debug --no-pub --dart-define=USE_MOCK=false` 退出0（`apk-feedback-build.log`）；OpenSpec严格校验49通过、退出0（`openspec-feedback.log`）。Web构建仍有未打包CupertinoIcons字体提示，未作为错误隐藏。
- 本机API已换为本批JAR，Web已更新。快速选日面板实际浏览器截图为 `browser-quick-date.jpg`；已观察点击日期直接返回并跳转首页选日。最终下拉框、个人移动及底部提示有组件交互回归，最终版本浏览器完整保存/回读链路尚未补验；提交授权不记为这些步骤已执行。

非功能证据：安全/隐私为服务端参与资格及本人数据范围、失败不写入和客户端换号隔离；可靠性为版本冲突/幂等重试、分页不一致最多重读一次及失败不显示完整月；易用性为窄屏/放大文字及48dp主要操作组件测试。Android真机、TalkBack及正式部署未完成；这些限制保留在现有tasks。调试APK仍默认连接原线上API，线上尚无新增月份端点，本轮以本机浏览器作为实际验收入口，不以旧线上服务验收新功能。

## 全分支整合（2026-11-13，八个PR，自动验收通过，用户授权直接推送main）

比较基线 `origin/main=3f9eb2d561e17a41f91fb22c80cbfd23da2361ff`，整合分支 `codex/integrate-requested-prs`，复用 [PR #83](https://github.com/Ash123-star/Grade3_Work/pull/83)；previous head为 `e73376153be0f5fcad9753a60738819e391e49b4`，最终head由PR记录。本批保留 #77/#78/#80/#81/#83/#85/#87/#89 全部原head及merge历史，不改写原分支。

- #77：消息分页、搜索、条件GET/304、会话缓存与30秒再验证、静默身份检查；保留200/304/错误完成修复和账号隔离。
- #78：本人事项起止日、颜色、月历长条、头像入口及无草稿日志预填。
- #80：创始人权限内免审，其他人由当前有效直属上级审核；旧互审待审作废，保留已决定历史、审计和outbox。
- #81：附件、生成文件及静态资源接入OSS，保留授权、导出一致快照、多标签、日志与迁移恢复规则。
- #83：既有迁移碰撞协调、年度空库B1/旧V1–V6兼容、429缓存月历布局与回归修复全部保留，不伪造创始人上级，不改发布过的年度V1。
- #85：资料性别选填与服务端校验、首页三条任务预览、精确到天的工龄及头像入口调整。
- #87：阿里云必要通知、偏好/设备绑定、授权点击和outbox投递；SDK改在Application主线程初始化，持久化同意门控覆盖冷channel进程，设备及厂商注册仍在授权后执行。补实际OkHttp/XML依赖和精确SDK规则，R8正常开启；可选Tlog由反射异常捕获后保留默认logger和后续网络初始化，不使用全局ignorewarnings。
- #89：默认管理员简易后台及员工直接开通；原组织权限 `/admin/accounts`、公司事项 `/admin/company-items` 与AI `/legacy` 仍可使用，分离两套样式且保留OSS素材初始化。恢复根README原文档和开发入口，保留新后台说明。
- 正式迁移为V31本人事项、V32退休互审、V33 OSS、V34推送；main已有V1–V30逐字节不变。运行过独立V31（包括曾部署的OSS版本）的环境必须先核对历史脚本/校验和与备份，不能直接套用整合迁移或自动repair，见[数据库说明](database-schema.md)。

环境：Windows/PowerShell、Java21、Maven3.9.9、Flutter3.38.7，真实隔离Docker PostgreSQL/Redis/Neo4j。以下结果来自本批完整兼容修复工作树；验收后仅整理文档、规则注释与索引，未改变产品执行逻辑。过程证据在本机忽略目录 `output/pr-merge/`。

| 最终检查 | 实际结果 | 证据（相对output/pr-merge） |
| --- | --- | --- |
| `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1` | 退出0；556项，553通过、0失败、0错误、3条件跳过；verify和JAR成功 | `backend-final.log`、`backend-final-exit.json`，JUnit在server/target/surefire-reports |
| `scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat -ResultsDirectory output/pr-merge/flutter-final` | 退出0；HTTP83通过，Mock471通过、6条件跳过，无失败 | `flutter-final.log`、`flutter-final/exit-codes.json`、`flutter-final-exit.json` |
| `flutter analyze --no-pub` | 退出0，全项目无问题 | `flutter-analyze.log`、`flutter-analyze-exit.json` |
| Web `npm.cmd run build` / `npm.cmd run test:e2e` | 类型检查/构建退出0；新后台浏览器20通过 | `web-build.log`、`web-ui.log`、`web-exit.json` |
| Web `npm.cmd run test:e2e:legacy` | 退出0；原管理及AI浏览器48通过、6真实服务条件跳过 | `web-legacy-final.log`、`web-legacy-final-exit.json` |
| `flutter build apk --release --dart-define=USE_MOCK=false` | 退出0；R8开启，APK构建成功，仍使用仓库原调试签名，未安装/真机验收 | `android-release-verified.log`、`android-release-verified-exit.json` |
| `openspec.cmd validate --all --strict` | 退出0；49通过、0失败；收尾重新执行同样通过 | `openspec.log`、`openspec-exit.json`及终端收尾输出 |
| Git完整性 | 8个原head均为整合HEAD祖先；已发布迁移字节不变；无冲突标记，空白检查退出0 | Git历史与本批最终差异 |

APK为 `mobile/build/app/outputs/flutter-apk/app-release.apk`，126743252字节，SHA-256 `47972751CB6FDC3E49D2C1BCE8E006D075365D028D1306ED4939A2A4A3F011AA`。本次没有剥离资源、正式签名、安装或发布，不能把构建通过当作锁屏推送送达证明。

本轮后端3个跳过为真实OSS2项（未设置OSS_REAL_ACCEPTANCE）及外部节假日公告1项（未设置calendar.live）。Flutter6项和Web legacy6项依赖真实服务/设备或在当前模式主动跳过。测试脚本将推送测试归入真实HTTP模式，未改变产品开关或放宽断言；迁移测试最终版本改为34并新增推送三表断言。测试生成的检索指标已恢复；OpenAPI仅同步运行时真实9个管理操作的502响应及operationId差异，保留原顺序。

历史证据单独保留：2026-11-11的e733761阶段完整后端528项中527通过、1条件跳过；当时真实OSS2项通过，321素材/80583656字节，随机前缀已清理（`output/integration/repaired-real-publication.json`及对应Surefire）；年度专项最终5项通过，覆盖新库、旧V1/V6、重放及临时B1副本的2026-11-04/05/06边界（`annual-final-boundaries.log`、`annual-final-reports/`）。这些历史真实OSS和专项结果不计入本轮通过数，也不代表生产激活。原527项2错误、Flutter HTTP3/Mock50失败及本轮旧版本33断言失败均保留原始日志，以当前最终结果取代旧阻塞结论。

非功能：安全/隐私覆盖本人/跨公司、首次改密、角色注入拒绝、私有对象、账号缓存隔离；可靠性覆盖事务原子性、幂等/版本冲突、304、重试与迁移重放；组件无障碍几何覆盖窄屏、大字和48dp触控高度。后台真实HTTP/PostgreSQL链路与新旧浏览器入口均通过，组件/夹具截图不替代设备签收。

边界：EMAS/RAM/厂商通道/正式签名及真机前后台、锁屏、进程回收和离线恢复未验收，推送任务5.1/5.2不勾选；OSS生产迁移/激活、双端远程渲染、RAM审计、Android/TalkBack/性能矩阵仍按既有任务签收。本批不部署、不重播生产种子、不重置数据库，相关OpenSpec不归档。用户明确要求“直接推送到主分支，确保PR都被合并，列表里不显示”，本批按该指令直接快进推送main并核对PR合并状态；没有非作者审阅记录，不伪造审批。此为本次明确授权，不更改仓库通用合并规则。

## 消息缓存与定时再验证（2026-11-07，已部署，设备待验收）

在 PR #77 的 `472ac42e9aaca0f9d24cebf180e54dfd7d5485a8` 上修订。此前消息页缓存随路由销毁、回前台无变化的Session替换及初始SSE历史回放仍会导致重复请求；共享客户端本地合成429又使其他操作显示限流。此次采用先显示缓存再后台验证：同会话按查询保留分页、离页5分钟回收，有订阅且前台每30秒检查、相同请求合并；后台暂停，已有内容不因临时网络错误而清空。定时对已加载分页发送条件GET，未变304不下载列表或更新状态；历史分页边界变化只重建首屏，不混合两个OFFSET快照。点击已读后立即核对，真实401/403及切号/退出清缓存。首次SSE以当前序号为基线，其他业务仍按后续事件刷新；消息页不再受SSE全局失效驱动。常规回前台身份校验静默进行，身份/权限不变不替换Session，服务端始终重验权限；客户端不再合成429阻断业务操作，后台仍尊重服务端Retry-After。

依据为成熟查询库的缓存新鲜时间、保留时间、结构复用和后台验证机制，以及HTTP标准条件请求，复用现有Riverpod，不新增框架或迁移。30秒与5分钟是本项目可调整的默认取值，非企业统一标准；本次缓存仅内存，冷启动仍需首屏加载。参考：[TanStack Query默认行为](https://tanstack.com/query/latest/docs/framework/react/guides/important-defaults)、[Riverpod生命周期](https://riverpod.dev/docs/concepts2/auto_dispose)、[RFC9110条件请求](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-none-match)。ETag在当前用户授权查询后生成，减少网络传输，不代表免除数据库查询；后续若证据显示查询成本过高，再考虑持久版本与真正增量协议。

- 规划阶段 `openspec.cmd validate --all --strict`：46项通过、退出0，`output/yellow-theme/notification-cache-spec.log`。
- Java21/Maven3.9.15：`mvn.cmd -B -f server/pom.xml -Dmaven.test.skip=true package`退出0，测试源码及执行均跳过；`output/yellow-theme/notification-cache-backend-build.log`。
- D:/flutter：`flutter.bat build apk --debug --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51/api`退出0，assembleDebug成功；证据 `output/yellow-theme/notification-cache-mobile-build.log`，安装包 `output/yellow-theme/workpanel-notification-cache-debug.apk`。受影响差异检查通过。
- 业务提交 `6f2ec8e606b51799acf7a714efcee64121a2b1c6` 已部署；云端内外健康UP，消息接口200后携带ETag再次请求返回304、正文0字节，核对会话已退出。仅为必要发布连通性核对，不运行测试套件；设备页面/切号/后台定时/已读同步仍待用户验收。详见[云端部署](cloud-systemd-deployment.md)。

合并前补充验收（2026-11-11，PR #77，增量基线 `aa70b3574d1b9263b52f60a01ad12e315e16784a`）：消息请求清理回调原先返回自身Future，导致首次请求、304和错误结果无法完成。改为仅移除在途记录，保留原分页、权限、限流、ETag及其他模块行为。新增真实HttpRepository/Dio适配器测试，更新消息预览、静默轮询及SSE重连旧断言；计时测试明确区分假时钟与DateTime.now，30秒轮询使用真实时间验证。未修改服务端、数据库或部署配置，未包含OSS改动。

- 原回调运行 `flutter test --no-pub test/notification_page_http_test.dart --plain-name "notification request completes and a 304 reuses its cached page"`：退出1，复现2秒超时；证据 `output/pr77/cache-before.log`。
- 修复后 `flutter test --no-pub test/notification_page_http_test.dart test/notification_preview_test.dart test/review_notification_display_test.dart test/live_notifications_contract_test.dart test/calendar_notification_refresh_test.dart --reporter expanded --file-reporter json:output/pr77-tests.json`（在mobile目录执行）：退出0，22项通过；覆盖200/304、同查询请求合并、503后重试、查询/账号隔离、30秒刷新、重复SSE去重、后台校验、重连及月历事件刷新。原始JSON副本 `output/pr77/test-results.json`。Windows、D:/flutter，未重跑无关完整套件或构建APK。
- 四份消息测试文件 `dart analyze`：退出0，无问题；`openspec.cmd validate --all --strict`：46项通过、退出0；Git差异空白检查通过。安全/可靠性由上述账号隔离与失败重试测试覆盖，不外推为全部权限或生产设备验收。线上仍为原消息版本，本次补修尚未部署。

## 消息刷新与限流修复（2026-11-06，已部署，设备待验收）

基线 `3f9eb2d561e17a41f91fb22c80cbfd23da2361ff`，分支 `fix/53-notification-refresh`，关联 Issue #53。通知改为每页30条、显式加载更多，搜索/分类/未读筛选在服务端分页前执行，返回全量未读数及按当前任务/日志/审核权限读取的摘要。客户端移除逐条详情摘要请求；SSE事件2秒合并、刷新至少间隔5秒，按类型和对象刷新，连接成功/常规重连不再触发全局刷新，前后台重放保留尚未刷新的事件。限额仍为同账号120次/60秒，429返回剩余窗口的Retry-After，客户端共享冷却、缺失头默认60秒，不自动重放写入。无数据库迁移。

- Windows / PowerShell、Java21、Maven3.9.15：`mvn.cmd -B -f server/pom.xml '-Dmaven.test.skip=true' package` 退出0，JAR打包成功；证据 `output/yellow-theme/notification-refresh-backend-build.log`。测试源码编译及测试执行均跳过。
- D:/flutter：`flutter.bat build apk --debug --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51/api` 退出0，assembleDebug成功；证据 `output/yellow-theme/notification-refresh-mobile-build.log`，导出安装包 `output/yellow-theme/workpanel-notification-refresh-debug.apk`，289315802字节。受影响文件的`git diff --check`通过。
- 规划阶段 `openspec.cmd validate --all --strict` 46项通过、退出0；证据 `output/yellow-theme/notification-refresh-spec.log`。本批只做编译验证，不运行测试套件、数据库/API或设备链路验收；分页变化、权限收回、通知密集到达、前后台重放与429恢复待用户验证。
- 需要先更新后端以支持新的筛选和摘要，再安装对应APK；旧后端只提供旧字段，无法兑现完整筛选。用户随后明确授权将本次修复推送云端，提交仅纳入消息刷新修复；工作区既有指标JSON、Android运行配置及依赖锁文件的无关改动保留。实际部署结果见云端部署记录与对应PR。
- 代码提交 `bec842266a5be42e4d0587e065c3b4e5a30f569e` 已部署，草稿PR #77，未合并main。镜像、线上JAR哈希一致，服务active/running、NRestarts=0，公网健康UP；登录后新版通知分页接口200，summary/unread字段存在，核对后退出会话。实际库与旧JAR已备份，迁移SQL未变化，未运行测试套件。详见[云端部署](cloud-systemd-deployment.md)；发布核对不等于刷新功能设备验收。

## 月历、日志与统计布局修复（2026-11-06，未发布）

基线 `983b7e76ec1532df5ac7a59bbf86197cff61e8ba`，分支 `fix/53-calendar-cell-overflow`，关联 Issue #53。月历各周统一预留五行显示空间，超过五项时前四项加右下角黄色 `+N`，今天右上角显示角色；移除创建任务按钮下方的整行占位。日志近三天查询原被转换成起始日的单日查询，现本人日志与下属日志均保留明确的 `from/to`；编辑器保持同一输入框，取消因键盘高度主动失焦，右上角下属日志入口使用单行自然宽度。统计页周期居中在上、日期及唯一筛选入口在下，并同步现有 HTML 原型。接口、权限与数据库未改。

- Windows / D:/flutter：`flutter.bat build apk --debug --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51/api` 退出0，assembleDebug 成功；证据 `output/yellow-theme/calendar-diary-statistics-build.log`，导出安装包 `output/yellow-theme/workpanel-calendar-diary-debug.apk`。
- `openspec.cmd validate --all --strict` 46项通过、退出0；受影响文件的 `git diff --check` 通过。按用户要求未运行测试套件或设备操作；日历溢出、手机输入与日志提交显示、统计筛选交互均待用户手工验收，编译不代表功能验收通过。
- 无后端修改，未重新部署。用户后续明确要求提交PR并合并；本批提交仅包含上述修复及年度登录表补全，既有指标JSON、Android运行配置及依赖锁文件的无关修改保留在本地，不纳入提交。合并状态以远端PR为准。

## APP验收对齐修复（2026-11-05，尚未合并发布）

基线为 `e5bc21557618a8c1d331eea3ab5578b8661d70f0`，分支 `fix/53-app-acceptance-alignment`；关联Issue #53、#28、#58、#60、#63。用户明确的三项覆盖旧要求：任务管理只读完成情况、五行折叠、同页人员树。任务和证据分别维护在对应OpenSpec与本入口，不新建平行验收报告。

- A/H：补齐近三天上海业务日分区、跨午夜/回前台/提交/通知刷新、历史筛选，恢复任务管理完成情况及真实派发时间、多人员/多标签折叠；摘要非消息区域可进入完整列表。完成情况来自服务端正式phase，未知/空值不伪装完成；dispatchAt只取真实派发事件。列表权限和派发表单禁状态不变。
- B：同页部门→团队→人员树，稳定ID多选确认/取消、搜索路径、会话失效及小屏键盘避让；沿用服务端组织和标签校验。
- C/D：≤5项全显，>5前4项与总数减4的+N；完整日清单、邻月只读任务、跨周同ID、独立节假日/候选行，保留抓取日、版本、幂等和审核策略。
- T：现有独立本人todo和任务看板链路复验；新增修复跨客户端完成排序/数量变化后的OFFSET分页漏项。检测不一致后保留列表并自动重读一次，失败可手动重试，旧会话响应被丢弃。
- 恢复来源：核对 `4a1885fd1833f2073903095879b5f616ffc78ef5` 的patch和完整树，不包含近三天或完成情况列。相应代码在 `C:/Users/念/.codex/worktrees/member-a-verification/Grade3_Work` 的未提交修改中；仅只读参考，未改该工作树，不能据指定SHA断言合并丢代码。

环境：Windows/PowerShell、Java21、Maven3.9.15、D:/flutter、Docker隔离PostgreSQL/Redis/Neo4j；Android模拟器Pixel_8_Pro另行运行。证据均在忽略的 `output/`，其中fixture与临时定义含合成测试凭证，不提交或外传。

| 检查 | 本批实际结果 | 证据位置 |
| --- | --- | --- |
| `scripts/test-backend.ps1 -KeepContainers` | 退出1；513项，1失败、2错误、1跳过。失败为本批派发时间断言比较毫秒JSON与微秒DB，已修正；2错误为年度场景既有日期缺陷，见#73 | `output/app-acceptance/backend.log`、`backend-initial-reports/` |
| 干净隔离后端重点复验 | 通过MAVEN_ARGS选择BackendIntegrationTest、TaskDispatchIntegrationTest、TaskQueryServiceTest、OpenApiSerializationTest、PersonalTodoIntegrationTest、MultiFounderReviewIntegrationTest、OrganizationIntegrationTest，再执行原test-backend脚本；95项全部通过、退出0，JAR打包成功 | `output/app-acceptance/backend-clean-recheck.log` |
| `flutter analyze --no-pub` | 全项目最终无问题、退出0；末次todo边界修复后两文件定向分析通过 | `output/app-acceptance/flutter-final-analyze.log`、`todo-partial-refresh-analyze.log` |
| `scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat` | 最终HTTP55、Mock403通过；6个opt-in跳过，退出0；此后仅末页失败边界一处修正，按下一行定向补验 | `output/flutter-regression/{http.log,mock.log,exit-codes.json}` |
| todo并发分页定向回归 | 先18项通过，再补三页局部刷新/末页失败回归，最终19项通过、退出0；覆盖重排、总数变化、重读失败重试、切号以及61条稳定列表保留 | `output/app-acceptance/todo-partial-refresh-test.log` |
| `scripts/test-home-todos-live.ps1` | 退出0；Flutter UI→真实HTTP→PostgreSQL，事项新增/重登/完成恢复/跨日编辑/删除、他人不可读写、甲乙12条共同参与任务及外人空看板；运行时OpenAPI重新导出 | `output/workpanel-home-live-d86649e8a5/` |
| `scripts/test-calendar-live.ps1 -SkipBuild -CrowdedTarget -Device emulator-5554` | 两次退出1，均未完成正式移动/审核链路；连续取消后的再次长按失败，第二次有坐标/状态和截图诊断。设备图像与采样日期错位，尚不能确认产品/测试根因，不计Android通过 | `output/calendar-live-375094a7ab/`、`output/calendar-live-c179c4c309/` |
| 真实HTTP release APK | 构建退出0；0.1.6 / 20261109，120976423字节；apksigner验证退出0，为Android Debug内部测试签名；API为仓库现有 `http://39.96.84.51/api`，未部署本批后端，不能代表匹配环境签收 | `output/app-acceptance/releases/pandora-app-acceptance-0.1.6.apk`、`apk-release.log`、`apk-signature.log` |
| `npm ci` / `npm run build` | 均退出0 | `output/app-acceptance/web-{install,build}.log` |
| `openspec.cmd validate --all --strict` / 文档链接 / 差异 | 46项通过、退出0；28份受影响Markdown的本地链接无缺失；最终diff另在提交前复核 | `output/app-acceptance/openspec-final.log` |

候选APK SHA-256：`2e5da45a871506babaaf382ff9b31042a895cc169ee56cacfedb47a2e95b088c`。仅本地构建，未发布；正式候选须从实际合并提交重建并使用匹配后端验收。

后端第一次定向复验曾复用已初始化测试库，因初始管理员密码已变更产生级联失败（`backend-recheck.log`）；未以此修改认证或放宽测试。上表95项结果来自重新创建并清理的干净隔离数据环境。

非功能已覆盖安全/隐私（跨公司、待确认、本人todo与组织隔离、自审禁止）及可靠性（幂等重放、版本冲突、并发审核/重路由、跨页一致性恢复）；这不替代设备性能与TalkBack人工验证。

未解决：Issue #73 的年度V1演示初始化随日期滚动插入空审核人，新空库显式annual-2026和完整后端回归仍阻塞；不改已发布V1、不伪造夹具掩盖。Android拖动集成链路尚未通过；非作者审阅、合并提交干净构建、实际候选APK全部41项签收、实体设备/TalkBack及完整人工/性能矩阵仍未完成。本批未合并、未部署，不宣称全部APP验收通过。

2026-11-05 首页样式与入口定向增量：删除每日事项右下方日期按钮，年月标题打开1900–2100年月滚轮，确认切到所选月1日、取消不变；双摘要改低饱和信纸细横线/小折角；移除日志页任务管理快捷按钮。Windows/D:/flutter 下，`flutter test --no-pub --concurrency=1 test/personal_todos_test.dart test/home_prototype_layout_test.dart test/home_summary_navigation_test.dart` 34项通过、退出0；`flutter test --no-pub test/recent_logs_acceptance_test.dart` 6项通过、退出0；受影响4份源码、首页主题及2份测试的定向 `dart analyze` 无问题、退出0。覆盖320/360/390/480宽、1.0/1.5字号、年月确认/取消/上界、事项与摘要交互及日志原功能；源码差异检查通过。日志见 `output/home-prototype/home-stationery-{recheck,logs-test}.log`，Flutter截图 `output/home-prototype/flutter-390-top.png`。首次统一运行被主线程正在编辑的人员目录fold类型错误阻塞，修复由主线程完成后日志测试已复验通过；初次年月测试控件定位错误也已更正复验。此增量尚未独立重建/安装APK，未提交或推送，工作区包含其他并行修改，不把组件截图当作真机验收。

## 公司月历节日本日与离线兜底（2026-11-05，未发布）

沿用 `fix/53-app-acceptance-alignment` / HEAD `e5bc215` 的未提交工作区，关联既有Issue #60。用户本次要求覆盖旧星标/逐日假期名称：只在节日本日显示名称，无星标；联网取现有公告的休/班并持久缓存，断网以缓存和本地历法兜底，不推算行政调休。服务端接口/数据库未改，新增锁定依赖lunar 1.7.8（MIT，许可证随客户端保留）；最终产品口径见 [产品需求文档 5.3 节](../方案.md#53-公司页与日周月任务月历)。

- Windows/PowerShell、D:/flutter（3.38.7），`flutter test --no-pub --dart-define=USE_MOCK=true test/holiday_data_test.dart test/member_d_calendar_test.dart test/calendar_month_preview_test.dart test/calendar_preview_lane_test.dart test/calendar_drag_widget_test.dart`：56项通过，退出0。覆盖2024–2026公农历/清明、除夕、重合/闰月、1900/2100边界、跨年、联网/断网/缓存损坏/存储失败、360dp及1.4倍字号、五行折叠与拖动候选。证据 `output/app-acceptance/holiday-tests-recheck.log`。
- `flutter test --no-pub --dart-define=USE_MOCK=false test/holiday_http_test.dart`：1项通过，退出0；真实StreamProvider→HttpRepository/Dio→合成HTTP适配器及SharedPreferences测试存储，验证既有URL/相邻年度查询、跨provider会话恢复、联网刷新及缓存不含token。未连接真实供应商，也不等于Android系统持久存储已验收。证据 `output/app-acceptance/holiday-http-test.log`；已加入 `scripts/test-flutter.ps1` 的HTTP分组。
- 初始 `flutter analyze --no-pub` 全项目无问题、退出0；最终布局修复和HTTP测试补齐后，`dart analyze` 对两个受影响实现和三个测试文件无问题、退出0。证据 `holiday-analyze.log`、`holiday-final-analyze.log`。`openspec.cmd validate --all --strict` 46项通过、退出0，证据 `holiday-openspec.log`。
- 初轮55项通过、1项长任务拖动失败：新增提示行改变网格高度。已把提示移至现有星期标题装饰区域，保持网格高度与命中几何，再执行完整上述56项全部通过，未改拖动断言。安全/隐私验证公共缓存不含token；可靠性验证慢网立即显示本地节日、无缓存/坏缓存/磁盘失败和重新联网恢复。
- 未进行本轮后端全量回归、APK重建、真实上游/实体Android断网重启、TalkBack或正式部署；仍须按D04/D05人工签收。工作区含本轮前已有大量混合改动，依据AGENTS自动推送前置规则，不自动提交或推送整个工作区，保留原有改动。

## 任务表格、表单对齐与消息摘要（2026-11-05，未发布）

工作区沿用 `fix/53-app-acceptance-alignment` / HEAD `e5bc215`，保留已有混合改动。参与人改用主题浅色胶囊、标签未选中即可预览服务端背景色、共用派发表单字段名按图标高度居中。检查共用SectionHeader、通用表单、事项编辑及日志标题后，其他既有居中行/标准label布局未发现相同顶部字段名问题。消息副标题优先已有内容，否则复用授权详情读取及itemProvider缓存刷新，失败明确提示，不新增接口/迁移。

用户中途明确要求停止测试，仅确认编译，由用户自行验收。此后未继续执行测试；先前测试过程不作为本轮完整签收结论。`flutter build apk --debug --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://127.0.0.1:8080/api` 实际退出0，Gradle assembleDebug成功，产物 `mobile/build/app/outputs/flutter-apk/app-debug.apk`，220308865字节；日志 `output/app-acceptance/ui-details-build.log`。API需模拟器 `adb reverse tcp:8080 tcp:8080`。本轮没有安装/人工操作验证、发布、提交或推送；真实界面、读屏和消息名称由用户安装签收。

### 标签颜色覆盖及节日标题位置补修

随后按用户截图修复Material3全局ChipTheme.color覆盖单个标签背景的问题：FilterChip显式设置各状态为目录颜色，文字及勾选按底色明暗显示，去除表面染色。节日本日名称移至日期数字右侧同排加粗，窄格缩放，休/班独立放到下方；任务行及折叠计算不变。继续遵循用户只编译、不测试的要求。同一真实HTTP/本地8080参数执行 `flutter build apk --debug --no-pub`，退出0、assembleDebug成功；日志 `output/app-acceptance/label-colors-calendar-header-build.log`。当前同路径APK为258263674字节，替代上一包；未执行测试或安装签收。混合工作区不自动提交/推送。

后续按用户截图将休/班固定于日期格右上角，并按系统字号为日期/加粗节日名称预留标记宽度，禁止换到下一行；上段“下方”布局为已替代版本。仍只执行同参数Debug APK编译，退出0，日志 `output/app-acceptance/calendar-corner-badge-build.log`；同路径APK已更新，未执行测试或安装验收。

## 五个 PR 集成与发布（2026-11-04）

本批次整合 #55/#57/#59/#61/#62，基线 main `afbdfce`，独立工作区 `chore/integrate-five-prs-20261104`；保留原工作区未提交改动，用户授权本次 Agent 审阅后合并。#59 日历已由 #65/#67 接入，保留 main 的 V27、完整任务行、落点及限流修复，整合原分支祖先关系和管理后台依赖。

- 升级选择追加 V28 创始人互审、V29 个人置顶、V30 多标签，不采用 Flyway out-of-order、不改已发布迁移。年度场景 V2 为第二创始人，V3 为多创始人协作；正式部署保持场景初始化关闭。
- 普通任务列表支持本人置顶排序；日历继续使用原日期顺序和快照，保留权限判断。多标签兼容旧零/单标签幂等摘要，异内容仍拒绝；管理后台审核接入当前 expectedVersion 校验。
- 节假日独立占行，故障不阻塞任务。#61 旧五行折叠设计由本日已发布的完整任务行要求替代。原日历设备性能、TalkBack 与人工矩阵缺口继续保留。
- 线上运行 systemd JAR；旧 Compose CI 部署仅在 workflow_dispatch 且 DEPLOYMENT_MODE=compose 时显式启用，避免合并时启动第二套 API。
- Windows PowerShell、Java 21、Maven 3.9.9、Flutter 3.38.7；真实隔离 Docker PostgreSQL/Redis/Neo4j。Docker 遗留通信目录改名保留，未重置数据卷。另建本机临时 PostgreSQL 仅用于预备诊断，未用于当前 Docker 验收。
- 最终验证（2026-11-05，Issue #69）：`scripts/test-backend.ps1` 退出 0，511 项、0 失败、0 错误、1 跳过，Maven clean verify / Spring Boot JAR 打包成功；`scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat` 退出 0，HTTP 50 项、Mock 373 项通过，5 项需要真实服务的 opt-in 测试跳过。`flutter analyze --no-pub` 无问题、退出 0；`npm ci` / `npm run build` 退出 0；`openspec.cmd validate --all --strict` 52 项通过、退出 0。
- 首轮失败已修复：审核测试补齐 expectedVersion、多标签扩展返回契约、去除重复关系夹具；AI 依赖失败测试在构造事项/步骤/回执期间暂停调度，避免夹具尚未构造完即被后台结算。月历保留完整任务行，测试点击日期空白位置；选择人员测试按新版组织搜索操作；日期筛选夹具跟随当前月份；外部测试容器在组件卸载时释放，避免遗留定时器。无屏幕尺寸的月历容器增加有效高度兜底，原卡住的组件测试及全量回归通过。
- JAR：`server/target/collaboration-server-1.0.0.jar`，SHA-256 `d3b002875e0f893a4d13d8cb83ac467d6aabb1cbdf098a17f913ac7631713183`。过程日志与界面截图保存在忽略的 `output/`；外部 DeepSeek/OCR、实体设备、TalkBack 和性能人工矩阵仍未补验，不能用本轮自动测试替代。
- 安全验收关注跨公司、待确认账号、自审、版本和个人置顶隔离；可靠性关注并发一次生效、同键重放、V27 向前升级及节假日故障降级。
- 已取得用户授权的服务器会话。部署须先核对实际数据库、保存并验证备份、逐字节比对已发布迁移，再替换 JAR、重启及检查健康和业务数据摘要；实际部署回执在执行后补录。

## 验证方式

在仓库根目录执行；需要 Java 21、Maven 与 Docker，环境和参数以脚本为准：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1
# 本机资源受限时使用 Docker Maven
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -DockerMaven
```

脚本使用隔离资源，不应将实际业务数据库作为测试目标。镜像冒烟、真实 HTTP 场景、专项验证和灾备工具见 [脚本索引](../scripts/README.md)。需要维护 OpenSpec 时执行规范校验；简单修改按 [开发流程](development-workflow.md) 选择受影响检查，不为验证过程单独创建文档或 change。

## 前批验证与遗留设备范围

### 前批草稿 PR 验证记录（2026-11-06，69f6c60）

工作分支 `fix/53-app-acceptance-alignment`，比较基线 `e5bc21557618a8c1d331eea3ab5578b8661d70f0`；包含上述验收修复及随后首页、人员目录UI修改。前文APK及旧批次通过记录不能代表最新工作树已通过完整验收。

- 最新 `scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat`：HTTP56项通过、退出0；Mock447项通过、6项opt-in跳过、4项失败、退出1。证据 `output/flutter-regression/{http.log,mock.log,exit-codes.json}`；人员目录旧平铺与部门下拉两项断言已按批准的目录交互更新，随后定向复验通过；另两项 `member_d_calendar_test` 的联网/缓存离线布局仍有右侧14px溢出，未解决。
- `flutter test --no-pub --dart-define=USE_MOCK=true test/personnel_directory_test.dart test/management_analytics_http_test.dart test/week5_ui_acceptance_test.dart --reporter expanded`：24项通过、退出0，覆盖原记录条/资料路由、目录身份分组和搜索、失败重试、320dp/大字号及选择清空。证据 `output/home-prototype/people-implementation/affected-regression.log`。上述旧断言修正后未重跑完整回归，不能将原全量结果改写为全通过。
- 人员目录定向分析无问题、退出0，规划阶段OpenSpec严格校验46项通过、退出0；证据 `output/home-prototype/people-implementation/{analyze.log,openspec-plan.log}`。最新整批静态及规范检查以PR补充的实际结果为准。
- PR整理时再次严格校验：46项通过、退出0，证据 `output/pr-openspec.log`。全项目分析首轮退出1，仅发现首页及其测试3处缺少if花括号的info；已补充花括号，不改变分支行为。`flutter analyze --no-pub` 复验无问题、退出0，证据 `output/pr-flutter-analyze-final.log`；该纯样式补修后未重跑业务测试或重建APK。
- 人员展示保留原记录条与导航，选择器沿用服务端授权分页和资格筛选；没有新增数据库迁移。此次最新UI未重新构建安装APK、未完成设备人工验收；后端95项重点复验、年度初始化#73、真实Android拖动阻塞仍按前文范围记录。

2026-10-30 的 442 项、49 失败、1 错误，以及此前整合批次的511项、零失败零错误均为历史结果。当前整合的完整回归以文首“全分支整合”为准，年度初始化#73已通过新增B1和真实PostgreSQL回归修复；历史Android月历链路、目标设备、外部DeepSeek/OCR、性能与无障碍仍有未验收范围，保留对应记录中的具体限制。

历史测试 JVM 等待退出后被强制结束的诊断见专项安全回归（Git `8f69d2f:docs/member-b-security-regression.md`）；构建成功不能据此宣称优雅退出已验证。旧数据库转换只允许按工具支持的已知历史先备份、恢复副本再校验，不改写已发布 Flyway 脚本或直接 repair 业务库。

后续结果更新现有主题文档或 Issue/PR，必须提供代码基线、环境、命令、明确退出码、结果及限制。过程日志与截图放被忽略的 `output/`。此前仓库文档清理没有运行功能测试、部署或修改数据库；本批修复的测试范围见文首，不继承清理批次的状态。

### 黄色主题与年度增量：当前编译和数据库核对（2026-11-06）

沿用 PR #74，previous head `69f6c60f1b4eb6182f3ca89056bd1a563d7cfcad`。本次按用户要求不运行测试套件，历史测试失败记录不能改写为通过。

- `mvn.cmd -B -f server/pom.xml '-Dmaven.test.skip=true' package`：退出 0，JAR 已生成；证据 `output/yellow-theme/member-enrichment-backend-build.log`。
- `flutter.bat build apk --debug --no-pub --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51/api`：退出 0；证据 `output/yellow-theme/public-mobile-build.log`。这是公网后端版本，设备运行未验收。
- 本地实际数据库 V4–V6、云端 V2–V6 已成功；两边主公司创始人均 4 名，场景成员未分配 0、在职个人资料缺失 0，每位在职普通员工有 8 条新增月历重叠计划（本地10人、云端9人，保留既有审批状态）。备份及执行证据见[年度场景](annual-scenario-rebuild.md)。
- 原月历折叠/拖动逻辑保持；统计页、黄色主题、各子页及历史 14px 溢出等仍需用户设备验收，未将编译当作功能验收。PR #74 已合并，云端 API 重启后内网/公网健康检查 UP，公网 APK 已覆盖安装模拟器；云端 raw 网络故障及双入口修复另按实际发布记录跟踪。
- 后续双入口修复：`mvn.cmd -B -f server/pom.xml '-Dmaven.test.skip=true' package` 退出0；`openspec.cmd validate --all --strict` 46项通过、退出0，证据 `output/yellow-theme/holiday-fallback-{build,spec}.log`。部署诊断在云端用相同 Java HTTP 设置读取 Contents 返回200、2026年39条安排，raw入口超时；没有把探测程序当作测试套件或完整功能验收。最终公网接口结果以修复PR发布记录为准。


## 个人资料与首页修正（Issue #84）

2026-11-12，Windows、Flutter/Dart（D:/flutter）、Java21、Maven3.9.9。实现验证提交 `94a5e9d29643954d7c4832f75d35a38a6bb929d3`，基于 OSS 分支 `f21e812a7c9bf9acccd933f380b9050f8ae3ebc8`，本段后续提交仅同步规格与验证记录。性别为男/女选填，非法写入拒绝，历史非标准值资料接口显示为空但保留数据库原值；任务预览三条真实数据；删除重复可见性提示；工龄按上海业务日期显示年月天。无新接口、迁移或部署。

- `flutter test test/profile_choice_test.dart test/tenure_test.dart test/home_summary_navigation_test.dart test/home_prototype_layout_test.dart test/home_daily_todos_visual_test.dart test/week6_client_contract_test.dart`：46项通过，退出0。覆盖选择/取消/保存、请求条数、0至4条实际数据、320px及1.6倍字体、完整首页布局、空态与重试、日期边界。日志 `output/profile-final-flutter.log`。
- `MAVEN_ARGS=-Dtest=MobileDataContractIntegrationTest,TaskPinIntegrationTest,MobileP0MigrationUpgradeTest` 后执行 `powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1`：13项通过，退出0，JAR构建成功；隔离容器与真实PostgreSQL，日志 `output/profile-backend-scoped.log`。性别男女回读/空值/缺席保留、非法值不改变版本、历史值保留，以及既有组织权限与版本冲突通过。
- 受影响的工龄、资料页、预览卡片、每日事项及新增/修改测试执行 `dart analyze <paths>`：无告警，退出0；全项目 `dart analyze` 退出2，剩余16项既有问题（2 warning、14 info），没有 error，见 `output/profile-final-analysis.log`。基线无关告警未扩展修复。
- `openspec.cmd validate --all --strict`：47项通过，退出0；`git diff --check` 通过。
- 正式默认模式中 `profile_dog_ui_test.dart` 访问未配置服务导致旧断言失败；按该演示测试所需 `--dart-define=USE_MOCK=true` 重跑通过。临时截图脚本及该测试合计3项通过，证据 `output/profile-capture.log`、`output/profile-verified.png`；截图使用本机中文字体替代测试字体，未启动OSS资源加载，仅验证资料布局，不能作为生产素材/设备验收。
- 全量后端首轮在年度数据迁移夹具出现2个既有错误，随后进入无关AI等待，采集线程栈后主动中止（退出1），没有宣称全量通过。证据 `output/profile-backend.log`、`output/profile-threads.log`；受影响测试另行通过如上。
- 非功能：安全验证资料读取范围、非法请求不写入与版本控制；易用性验证窄屏/大字/独立详情入口，无溢出。
- 尚未验证：Android真机、线上发布及完整后端套件成功；本轮未创建或部署APK。保留既有OSS资源加载方式，PR依赖OSS分支 #81。

## 阿里云 Android 必要通知（Issue #86）

以下为2026-11-12历史验证，初始化及R8阻塞已由文首2026-11-13整合修复；5.1/5.2外部验收仍未完成。

2026-11-12，实现提交 `bb017df1f3e1cefee33c934f14caffb66f44533c`，基于 `31f2df2cafe362d56ac446cd64f8f20d5d24f787`；草稿PR #87，本段记录同批实现的本地验收，后续提交仅同步交付状态。提案、范围及外部未完成项由 [android-essential-push](../openspec/changes/android-essential-push/tasks.md) 维护。未提供EMAS/RAM/厂商/正式签名配置，本轮不部署、不发真实云推送；ACCEPTED只表示供应商受理。

- Windows、Java21/Maven3.9、隔离Docker PostgreSQL16，`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests PushRulesTest,AliyunPushGatewayTest,EssentialPushIntegrationTest,TaskRevisionServiceTest,TaskLifecycleServiceTest,TaskDispatchServiceTest,TaskComponentsTest,TaskDispatchIntegrationTest,ReviewIntegrationTest,MultiFounderReviewIntegrationTest,BackendIntegrationTest`：119项通过、退出0，JAR构建成功；`output/push-backend-final.log`。随后仅扩展测试覆盖24h/1h/逾期各阶段及真实HTTP撤回入口，`-Tests EssentialPushIntegrationTest` 11项通过、退出0（`output/push-backend-scenarios.log`）；厂商参数更正为官方OPPO分类/Honor通道后，`-Tests AliyunPushGatewayTest` 2项通过、退出0（`output/push-provider-final.log`）。上述测试总计120个不同用例；受影响既有资料/置顶测试此前同批8项也通过，非全量后端验收。
- 真实任务HTTP入口→审核生效→outbox→站内通知/推送队列→受控gateway→点击授权通过；额外覆盖事务回滚无部分通知、重复处理、会话撤销、换号lease、他人/他司拒绝、待确认仅本人入职结果、旧审核步骤取消、过期/分类关闭、静音延后、任务版本变化和最多5次重试。供应商层另以真实官方Java SDK向本机HTTP服务签名发送并检查通用摘要/参数，未调用阿里云；两层测试不等于云端端到端送达。
- Flutter3.38.7/Dart3.10.7，`flutter test --no-pub --concurrency=1 test/push_notifications_test.dart test/week6_client_contract_test.dart test/review_notification_display_test.dart --reporter expanded`：22项通过、退出0（`output/push-flutter-final.log`）。覆盖冷启动点击等待绑定、换号/同账号并发、退出、销毁后回调、拒绝权限、缺配置、保存失败、白名单目标及320px设置布局。受影响6组路径的 `dart analyze` 无问题、退出0（`output/push-dart-analysis.log`）。
- `flutter build apk --debug --no-pub --dart-define=USE_MOCK=false`：退出0，原生SDK/receiver/PopupActivity/权限与channel编译成功（`output/push-android-build-final.log`）；产物 `mobile/build/app/outputs/flutter-apk/app-debug.apk`。无真实配置，安装包不代表离线推送可用，不调整既有素材打包配置。
- 扩展运行calendar_notification_refresh/live_notifications_contract/notification_preview三组测试失败，其中8项在未修改的基线副本可复现（`output/push-baseline-tests.log`）；旧预览测试仍期望已移除的逐条详情读取，SSE断言仍期望旧刷新语义。此次新增的一处post-frame读取已销毁provider问题已修复，对应 `actual recovery inbox renders` 单项通过、退出0（`output/push-lifecycle-recheck.log`）。最终重新运行这三组测试为8项通过、8项失败，失败用例与基线一致（`output/push-legacy-recheck.log`）；未宣称扩展套件或全项目全部通过。
- 窄屏设置页截图 `output/push-settings-unconfigured.png` 已目检无溢出；临时截图测试退出0（`output/push-capture.log`），使用本机中文字体，不是设备截图。安全/隐私证据为当前会话/组织范围再授权、仅发送通用摘要且签名请求不含RAM secret；可靠性证据为事务回滚、去重、时效和有限重试，云调用采用独立调度线程。
- OpenSpec严格校验48项通过、退出0（`output/push-spec-validation.log`）；差异检查通过。真实前台/后台/锁屏/进程回收/离线恢复、厂商通知分类和系统权限手动操作均未验收，任务5.1/5.2保持未完成。回滚先关PUSH_ENABLED并关闭App通知，保留V34及表；最终整合须先统一基线和并行分支既有V31–V33迁移。

2026-11-12 后端部署补充：用户要求先启动服务器后端，实际发布提交 `3fec52f65b0f02fec15d092526a302dfae54374d`，不再沿用上文本地实现阶段“本轮不部署”的范围。干净源码重新打包退出0（跳过测试套件），原systemd服务运行新JAR、启用开机启动且NRestarts=0；实际库V34成功，原迁移SQL、数据库连接及私有环境配置保持。公网16项部署检查退出0，覆盖健康、已有账号登录/本人资料/任务/站内消息、304、OSS图片大小与哈希、未认证401/非法400/关闭状态409，以及会话退出；未发送真实推送。备份、产物SHA、运行路径及回滚由 [systemd部署说明](cloud-systemd-deployment.md#当前运行版本必要通知后端2026-11-12issue-86) 唯一维护，证据在 `output/push-deploy-{build.log,receipt.json,public-result.json}`。EMAS/RAM/华为/正式签名和真机仍未验收；官方文档核对发现Android SDK仍在MainActivity初始化，3.1重新打开，需迁移至Application并保持用户同意后才注册联网，不能以此前编译通过视为该项完成。

2026-11-12 APK补充：源提交 `cdd03ede07a6692a8e15decf6a3f54763d30f792`，产品代码未改。常规Release先遇到旧测试插件注册残留，重新生成工具文件后消除；随后R8因华为可选系统/分析类、org.android.netutil和BouncyCastle缺失而失败，未将其改写为通过。测试包通过直接Gradle `assembleRelease -Pshrink=false -Ptarget-platform=android-arm,android-arm64,android-x64 -Ptarget=lib/main.dart -Pdart-defines=VVNFX01PQ0s9ZmFsc2U=,QVBJX0JBU0VfVVJMPWh0dHA6Ly8zOS45Ni44NC41MS9hcGk= -Pdart-obfuscation=false -Ptrack-widget-creation=false -Ptree-shake-icons=true` 构建，退出0；Dart为Release AOT，Java压缩关闭，未新增压缩警告抑制规则。正式发布前仍须修正SDK初始化及压缩依赖/规则。

本次最终包 `output/apk/pandora-0.1.0-online-test.apk` 为81,778,042字节，SHA-256 `ca35a207757225106d7f978add1ae9db7596da50a29afb4d5fc0ee838148b970`，版本0.1.0+1、最低Android7/API24，支持arm64-v8a/armeabi-v7a/x86_64。核对已发布 `oss-20261112-ui` 清单后，后处理移除288个Flutter图片/字体（未压缩58,221,313字节），保留执行资源、安装清单、原生资源及许可证；重新zipalign并用现有Android Debug证书签名，apksigner v2/v3和16KB原生库对齐校验退出0。三种ABI的libapp.so均核对公网API地址，Mock关闭，后端健康200/UP。当前源码pubspec仍声明安装副本，只有这份后处理产物已剥离，不能外推到以后直接flutter build生成的包。首次加载素材需要联网，既有校验缓存逻辑沿用；无包内Flutter图片/字体回退。

过程命令、签名和文件清单证据在 `output/apk-gradle-release.log`、`output/apk/package-online-apk.py`、`output/apk/package-inspection.json`、`output/apk/signature-verification.log` 和 `output/apk/badging.txt`。本机API36模拟器系统镜像缺失、API37只读实例创建加密分区失败，均未启动成功；没有安装到手机，也未验证该剥离包的实际界面或首次远程字体渲染。该历史包手机推送关闭，当时3.1/5.1/5.2未完成；该次未运行测试套件或重新部署。当前3.1已修正且完整回归/R8构建通过，5.1/5.2仍未完成，以文首本批结果为准。


2026-11-13 华为接入补充（基于 main `70f97503dc4ee5dd0f5fac163baa61118b0b4782`，Issue #86，按用户要求不使用 OpenSpec）：服务端分别发送 `AndroidMessageHuaweiCategory=WORK` 和 `AndroidNotificationHuaweiChannel=NORMAL`；Android 构建将纯数字华为 App ID 转成 `appid=<id>`；Gradle `help -Ppandora.push.huawei_id=invalid` 按预期在配置阶段拒绝，退出1且错误文本匹配。沿用主分支已有 Application 同意门控与 R8 配置。

- Windows/Java21：`scripts/test-backend.ps1 -Tests PushRulesTest,AliyunPushGatewayTest,EssentialPushIntegrationTest`，17项通过、退出0，含真实官方 SDK 签名 HTTP、华为分类/级别独立字段、离线弹窗参数、未配置拒绝、事务与权限链路。`flutter analyze` 无问题；`flutter test test/push_notifications_test.dart` 12项通过，均退出0。安全/隐私覆盖签名请求不含 RAM Secret、通知仅通用摘要；可靠性覆盖事务、去重和有界重试，未外推为供应商可用性。
- `flutter build apk --release --build-number=2 --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://39.96.84.51/api`，R8 构建退出0；保留工具提示的 CupertinoIcons 字体族警告，没有作为零警告构建报告。私有环境注入 EMAS AppSecret 和华为 ID，不含 RAM 密钥。核对 OSS 清单后移除288项 Flutter 图片/字体，签名 v2/v3 验证成功，现有证书指纹匹配华为登记。最终 `output/apk/pandora-huawei-0.1.0-2.apk`，77,480,242字节，SHA-256 `3cdc96c95aa17c662fbd7e001ee780f66d5af3543c2f65338b9d7712422c7e03`；资源表中应用配置及 `appid=119784335`、Application、包名和版本核对通过。
- 在线库 V31 与主分支 V33 OSS 迁移冲突，未对在线库 repair。以线上源码 `3fec52f65b0f02fec15d092526a302dfae54374d` 仅加本次 gateway、测试及 YAML 参数构建发布，6项网关/规则用例通过，40份结构/场景迁移逐字节一致；实际 Flyway 历史、人员和任务总数不变。服务已启用推送、健康UP、NRestarts=0，原服务器工作区保持。部署路径、SHA、私有配置权限和回滚由 [systemd说明](cloud-systemd-deployment.md#华为通道配置与验收issue-86) 维护。
- 发布后公网检查在 OSS 图片读取失败：503 `STORAGE_UNAVAILABLE`；独立签名请求确认原 OSS 身份为403 `InvalidAccessKeyId`，原 OSS 环境未变化，用户说明变更过 AccessKey。此失败保留于证据，不以健康检查替代完整验收。随后通过私有文件更新有效 OSS 凭据，直接读取及后端图片大小/哈希均验证通过；公网14项检查退出0，包括健康、OSS、登录、资料/任务/站内消息、configured=true、非法设备400、未认证401、ETag304、核对会话退出。此前失败保留于 `output/huawei-deploy-public-result-before-oss.json`，恢复证据为 `output/huawei-oss-update.log`。截至核对设备绑定数及启用用户数均为0，尚待手动安装华为真机并验证注册、RAM权限、锁屏送达、后台/进程回收与点击。未实际收取前不能报告华为通知可用；用户自行安装配合测试。

证据：`output/huawei-backend-validation.log`、`output/huawei-flutter-{analyze,test}.log`、`output/huawei-apk-build.log`、`output/apk/huawei-{package-inspection,apk-verification}.json`、`output/huawei-server-release-build.log`、`output/huawei-deployment-receipt.json`、`output/huawei-deploy-public-result.json`。这些临时文件不入Git；私有配置不得复制进PR或日志。
