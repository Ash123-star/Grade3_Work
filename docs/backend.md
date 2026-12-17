# 企业协作后端

后端实现位于 `server/`，Java 21 / Spring Boot 3.4。PostgreSQL 16 保存权威业务和记忆，Redis 7 处理会话与限流，Neo4j 5.26 Community 保存可重建图投影。AI 地图的 Flutter 真实模式与 Web 页面共用发展分析、记忆、RAG 证据接口；其他移动端页面仍依其原有仓库模式运行。

## 启动

v4.0 升级前备份 PostgreSQL 与私有对象，核对 [V68–V76](database-schema.md) 和待审数据。设置 `WEB_ADMIN_ACCOUNT` 为指定管理员账号（默认沿用 `ADMIN_ACCOUNT`）。旧令牌不自动获得 Web 权限，需从 `/api/auth/web-login` 重新登录。

商城确认需要 V76。先备份会员期、订单流水和幂等记录，再升级 API。Web 开发环境通过 `VITE_API_TARGET` 指向对应 API 根地址，页面使用同源 `/api`。请重新下载 G 列为“是否中奖”的模板。先用测试客户验证同一文件再次导入不扣款。若需回退，先停确认入口，保留 V76 数据与审计；旧服务无法区分实付与授权额度，不能直接用旧金额汇总核账。

合同 PDF 原件直接使用。PNG、JPEG 由 PDFBox 转换，DOCX、WebP 需要隔离转换程序、LibreOffice 及中文字体。容器使用 `/usr/local/bin/workpanel-parser-sandbox` 和 `/usr/bin/soffice`，宿主机可配置 `AI_PARSER_SANDBOX` 和 `APP_CONTRACT_OFFICE`。缺少转换环境时返回 503，不绕过隔离，不开户。批量入职应在批次过期前重试。已有员工专用上传若转换失败，须重新上传原件。V75 升级后先用两份不同扫描件验证换版、原件下载与 PDF 预览。旧服务不能识别专用上传的非 PDF 配对；回退前停写并保留配对表和私有文件。升级后验证签章、页序和历史下载，再启用清理任务。回滚须保留版本引用，不能直接让旧清理任务访问升级后的对象库。

云端 `39.96.84.51` 已确认使用宿主机 `collaboration-server.service` 运行JAR。该环境按 [systemd云端更新指南](cloud-systemd-deployment.md) 操作，保留原数据库连接。下面的Compose方式是另一种独立部署方式，不要在原服务占用8080时同时启动Compose api，也不要据此切换数据卷。

需要 Docker Desktop（Linux 容器）和 Compose v2。复制 `deploy/backend/.env.example` 为 `.env`，填写 `DB_PASSWORD`、`REDIS_PASSWORD`、`NEO4J_PASSWORD`、`ADMIN_ACCOUNT`、`ADMIN_PASSWORD`、`ADMIN_PHONE`。密码无默认值；管理员密码至少 12 个字符且 UTF-8 编码不超过 72 字节。手机号需满足大陆手机格式。

Redis 密码使用字母、数字、下划线或连字符，建议随机生成至少 32 字符。Neo4j 密码至少 16 字符。三个数据库运行在同一个 `data` 容器，各自拥有独立持久卷。

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-backend.ps1
```

首次运行缺少 `.env` 时，脚本创建空配置模板并提示填写。Flyway 按 `server/src/main/resources/db/migration/` 中的已发布脚本执行追加式迁移，当前结构迁移已到 V23；完整模型与约束见 `docs/database-schema.md`，不依据旧交付批次限制迁移版本。初始化管理员由环境变量创建并记录审计；重复启动不覆盖现有账号或密码。数据库已初始化后，更改环境变量不会更改既有数据库密码。旧实验分支已执行同名 V4/V5 记忆迁移的数据库不能直接升级，应使用备份和独立数据库迁移，禁止改写 Flyway 历史。

| 服务 | 本机地址 | 说明 |
| --- | --- | --- |
| API | http://127.0.0.1:8080/api | `SERVER_PORT` 可配置 |
| Swagger UI | http://127.0.0.1:8080/api/docs | 可查看请求模式并填写 Bearer 会话 |
| OpenAPI | http://127.0.0.1:8080/api/openapi | 双端共用机器契约 |
| PostgreSQL | 127.0.0.1:55435 | 数据库及用户 `workpanel` |
| Redis | 127.0.0.1:56382 | 请求限流、AI 预算 |
| Neo4j Bolt | 127.0.0.1:57688 | 授权关系投影；客户端不直连 |

部署使用独立 Compose 项目 `workpanel-backend` 和独立持久卷。已有 `deploy/compose.yaml` 数据基础包使用另一套 UUID 表结构；此后端的 Flyway 表不能直接应用到该已迁移数据库。现有数据基础环境保持独立，此服务用新的空库初始化。

```powershell
docker compose --env-file deploy/backend/.env -f deploy/backend/compose.yaml ps
docker compose --env-file deploy/backend/.env -f deploy/backend/compose.yaml logs --tail 50 api
docker compose --env-file deploy/backend/.env -f deploy/backend/compose.yaml down```

停止不带 `-v`，保留数据。正式 HTTPS 部署时设置 `API_DOMAIN` 为已指向服务器的域名、设置真实 `CORS_ORIGINS`，开放 80/443 后运行 `scripts/start-backend.ps1 -Https`。Caddy 自动申请证书并对 SSE 及时刷新；API 和三个数据库的宿主端口绑定回环地址。生产域名与证书签发需在实际部署环境验收。

如需本机 Java 调试，配置 `DB_URL`、`DB_USER`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` 及首次管理员变量，运行 `mvn.cmd -f server/pom.xml spring-boot:run`。数据库必须为空库或本后端 Flyway 管理的库。

## 管理员与员工入职

1. 指定管理员通过 `POST /api/auth/web-login` 登录 Web。首次登录只可读取本人、改密或登出；改密后须重新登录。移动端使用 `POST /api/auth/login`。
2. 新员工须先核对并归档签署材料，合同批次确认成功后才开通账号。不要通过公开注册或历史待确认申请开户。
3. 管理员在 Web 维护员工和公司事项，修改立即生效并记入审计。客户申请由创建人或明确接任的创始人审核；其他业务的直属审核和后备规则见[后端接口](backend-interface.md)。

管理角色：`ADMIN` 管理员、`FOUNDER` 创始人、`DIRECTOR` 部门老总、`LEADER` 团队长、`EMPLOYEE` 员工。`dispatchEnabled` 可撤销管理者派发资格；给员工开启该开关不会赋予派发角色。`companyReviewer` 只授予独立审核职责。调岗后的下一次请求重新计算范围，停用撤销会话。组织、团队部门组合与汇报循环由服务端验证，复合外键再次限制公司关联。

## 接口与并发

详细请求示例见 `docs/backend-interface.md`；机器契约由运行服务生成。分页 `{items,total,nextCursor}`，`cursor` 是从 0 开始的偏移量，`limit` 为 1–100。记录字段当前保留数据库的下划线命名，命令使用驼峰字段；前端须在 data 层映射，不能直接套用演示 command DTO。

每个 HTTP 响应含 `X-Trace-Id`，错误体 `{code,message,traceId}`。未授权对象通常返回 404，明确的人员筛选越权返回 403。请求拒绝未知字段；新增记录 `version:0`，后续修改提交当前版本，冲突返回 409。审核申请含生效前值、候选值和审核链，最终通过前旧版生效。驳回原因必填，修订重提使用原业务修订入口，已提交日报的原内容和历史保留。

任务派发、参与人、状态流转、改期和验收以[任务接口](backend-interface.md#任务-tasks)为准。检查任务交付成果与线下活动登记是不同业务，前者仍可用。

日志按本人 + 上海业务日期唯一。上级只读取已提交内容，草稿和私人备注不进入穿透、导出或 AI 输入。日/周/月查询统一计算本地边界再转 UTC，周一起算。报表显示分子、分母、区间和更新时间；日报分母当前按在职范围人数乘截至今天的自然日，未接入节假日与入职日历。CSV 最多 10000 条并处理公式注入字符。

新附件正文经统一存储端口保存在私有阿里云 OSS，最大 10MB；PostgreSQL 保存元数据、权限引用及状态，历史 bytea 在迁移前兼容读取。下载重新检查当前公司、任务参与范围或授权面板头像。已移出任务的旧附件不会因保留关联而继续对任务参与者开放。CSV 和模板预填产物也写入 OSS，并在每次下载时复核来源及24小时有效期；临时产物不能绑定为长期附件。静态素材使用版本清单和公开白名单网关，业务文件没有公开静态 URL。配置、迁移和回滚见 [OSS部署说明](oss-storage.md)；代码接入不代表远程环境已部署。

事务 outbox 与业务一起提交，每两秒投递通知并按事件键去重。每分钟产生 24 小时内截止提醒。消息流 `GET /api/notifications/stream` 使用 `Last-Event-ID` 递增序号重放，55 秒后重连；每次发送重新鉴权，撤销会话会结束流。首期为站内消息。

## DeepSeek

仅服务端持有 `DEEPSEEK_API_KEY`；配置 `DEEPSEEK_BASE_URL`（默认 https://api.deepseek.com）和 `DEEPSEEK_MODEL`（默认 deepseek-chat，部署时按 [官方文档](https://api-docs.deepseek.com/) 选择可用模型）。未配置密钥返回 503 `AI_NOT_CONFIGURED`，日志和任务照常工作。

`POST /api/ai/jobs` 保存范围内必要业务文本及来源；后台异步读取 DeepSeek SSE。支持查询、流式观察、取消和新 job 重试；尚无输出时最多重试一次。输入剔除用户凭据、手机号及私人备注，对业务文本中常见密码/手机号标记做隐藏；提示语作为数据处理。所有结果结构、来源和候选负责人再次校验，job 和地图只归生成者本人所有。调岗导致来源失权后，旧 job 也拒绝读取，地图过滤失权节点。

AI 作业与记忆模型调用分别限每用户每分钟 25 次，完整规则见 [产品需求文档 3.4 节](../方案.md#34-全局接口安全与频率限流规范)；每日每人 50000 tokens（UTC 日界），单次输出最多 2000 tokens。输入限制 60000 字符。调用前按文本长度与输出上限保守预留预算；收到供应商用量后结算。失败/取消且未收到用量时保留预留消耗；数据库记录与 Redis 限额共同防止清空缓存绕过预算。用量统计显示该保守口径。

成功输出均带 `draft:true`、来源和生成时间。用户可编辑摘要、节点、行动；修改检查版本并保留生成时间，增加编辑时间，重建该 job 节点时清理旧连接。用户确认完整任务后 `confirm-task` 才进入普通派发鉴权及幂等事务。模型自身不调用业务写接口。

当前 worker 为单实例。服务重启把中断的 `RUNNING` job 标为可重试失败；不要横向启动多个 API 副本，直到增加 worker 租约和跨实例取消路由。

## 验证与备份

```powershell
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1
openspec.cmd validate --all --strict
powershell -ExecutionPolicy Bypass -File scripts/backup-backend.ps1
```

测试脚本创建随机名称、随机本机端口和随机密码的三数据库统一容器，执行 Maven verify 后仅清理自己创建的容器；外部 DeepSeek 由本机 HTTP 模拟服务覆盖，不消耗真实供应商额度。报告在 `server/target/surefire-reports`。实际验证结果见 `docs/backend-validation.md`。

本机 Java 进程因 Windows 提交内存不足无法启动时，可以加 `-DockerMaven`，在限制为 1GB/2 核的 Java 21 容器内运行同一套测试，数据库连接使用 `host.docker.internal`。该方式复用用户 Maven 缓存，不需额外安装 Java；普通方式需要本机 Java 21 和 Maven 3.9。Docker 构建会在受限内存的 Maven 阶段打包，再生成非 root JRE 运行镜像。

备份为 PostgreSQL 自定义格式，包含账号、业务、记忆、遗忘排除规则、审计、通知、AI 和附件，默认位于被 Git 忽略的 `deploy/backend/backups/`。Neo4j 可由 PostgreSQL 重建；Redis 只存临时限流及预算，持久业务用量保存在 PostgreSQL。备份文件应按业务数据管理访问权限，并单独保存 `.env`。

恢复到全新隔离数据库时，保持目标库和 API 离线，`docker cp` 备份入数据库容器，通过 `pg_restore -U workpanel -d <新库> --no-owner --no-privileges <容器内路径>` 恢复。必须导入比备份更新的独立遗忘账本，并执行 `deploy/backend/replay-ai-forget.sql`，重建知识索引与 Neo4j 投影且核查遗忘内容不可见后才切换流量；详见 `docs/ai-map-operations.md`。不在现有业务库直接覆盖恢复。应用回滚保持数据库迁移向前，新增结构通过下一个 Flyway 版本调整。


## Android必要通知：阿里云移动推送

本功能不是短信。实现及验收进度以 [OpenSpec任务](../openspec/changes/android-essential-push/tasks.md) 为准；未配置云应用/厂商通道时不声称手机可收到。

服务端安全环境变量：`PUSH_ENABLED=false`（默认）；`PUSH_APP_KEY`（EMAS Android数字AppKey）；`PUSH_ACCESS_KEY_ID`、`PUSH_ACCESS_KEY_SECRET`、可选`PUSH_SECURITY_TOKEN`。RAM仅授权实际使用的移动推送Push动作和相应应用，勿复用OSS全权账号；STS需在到期前更新服务配置。本实现不自动签发/续期STS。按厂商后台创建并审核分类通道后填 `PUSH_HUAWEI_CHANNEL`、`PUSH_XIAOMI_CHANNEL`、`PUSH_VIVO_CHANNEL`、`PUSH_HONOR_CHANNEL`；OPPO使用经审核的消息分类 `PUSH_OPPO_CATEGORY`，映射官方 `AndroidMessageOppoCategory`。本批阿里云Java官方SDK固定HTTPS `cloudpush.aliyuncs.com`，不开放用户可控的供应商地址。

Android构建配置放在本机忽略的Gradle属性或安全构建环境，禁止提交真实值：`pandora.push.app_key` / `pandora.push.app_secret`（EMAS SDK应用标识，与服务端RAM凭据不同）；也支持 `PANDORA_PUSH_APP_KEY` / `PANDORA_PUSH_APP_SECRET` 环境变量。厂商键为同前缀 `huawei_id`、`honor_id`、`vivo_id`/`vivo_key`、`oppo_key`/`oppo_secret`、`xiaomi_id`/`xiaomi_key`、`meizu_id`/`meizu_key`；环境变量取大写。按官方SDK格式华为ID填`appid=实际ID`，小米ID/Key长数字填`id=实际值`。厂商应用须匹配正式包名 `cn.pandora.pandora_mobile`、签名和控制台配置；签名/证书未提供时不能宣称厂商离线通道完成。

先部署新增迁移和默认关闭的后端，配置EMAS应用及服务器凭据，核对后打开PUSH_ENABLED，再用配置好的APK在本人“通知设置”中阅读用途并开启；Android13申请系统权限，注册成功后续租绑定。支持任务/截止/审批三个类别，用户可在系统中进一步关闭类别。总开关、分类和免打扰在服务端按用户保存；只有授权可用的当前设备才排队。本变更不调整现有素材加载和打包配置。

官方Flutter插件1.2.0的initPush会强制开启LOG_DEBUG，因此本应用使用该依赖提供的官方Android SDK，在原生桥接中先设置LOG_OFF再注册；不调用插件的调试初始化方法。点击由自定义receiver和厂商PopupActivity缓存不透明ID，避免依赖Flutter单例在冷启动时已经存在。供应商投递使用独立pushDeliveryScheduler，网络等待不占用站内消息和截止事件的业务调度线程。

云受理失败不影响业务保存或站内消息。检查push_deliveries状态、attempts/error_code/provider_id即可诊断，勿输出RAM凭据、设备原始标识或完整供应商请求。ACCEPTED不是送达回执。供应商网络超时可能导致重复受理，稳定notifyId及只由SDK展示减少重复，不能承诺跨网络exactly-once。

锁屏仅通用摘要，打开/恢复/退出会清除系统已展示通知，点击再次服务端鉴权；系统已展示的通知无法由服务端即时撤销。用户强制停止、关闭通知、厂商限制和网络异常影响送达。验收需覆盖真实锁屏/进程回收/离线恢复及冷启动，不以模拟测试或编译替代。关闭PUSH_ENABLED可止发；Android关闭总开关可解绑，站内消息继续可用。

官方依据：[Flutter接入](https://help.aliyun.com/document_detail/434552.html)、[厂商通道](https://help.aliyun.com/document_detail/434677.html)、官方`aliyun_push`1.2.0及`aliyun-java-sdk-push`3.13.21。隐私入口同步说明设备标识与通用摘要处理用途。
