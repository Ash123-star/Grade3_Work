# 2026年度场景：新建空库与云端切换

关联：OpenSpec `annual-scenario-dataset`，Issue #46。


## 客户名称标签维护（#170）

云端 `annual-cm` 已为 44 位客户补齐同名、公司级、有效的低饱和色标签，将 224 项可唯一识别的现有客户任务换成对应客户标签，涉及 16 位客户。其余 28 位客户已有标签但没有可对应的现有任务，不补造任务。通用标签仍供内部任务使用，不直接重命名共享标签。此次仅修复云端数据，不同步覆盖本地或其他公司。

维护脚本为 `scripts/repair-annual-customer-task-labels.sql`，用 `psql -X -v ON_ERROR_STOP=1 -U workpanel -d workpanel_annual2026 -f <脚本路径>` 执行。必须先备份，在隔离恢复库验证后再用于目标库；不是 Flyway 迁移，不在应用启动时自动执行。脚本限定演示公司和运维身份，以客户 ID 生成稳定标签 ID、显式写入 `customer_id`，同步任务 `labelIds` 与关联表，增加任务版本、追加修订事件、审计及事务 outbox；不覆盖历史事件，不改变组织、账号密码、合同、任务正文、日期、阶段和参与人。

客户名仅用于识别历史任务的完整名称前缀，不作最终关联键。一个任务匹配多个同名客户、有待审任务或标签冲突时，整批回滚，须人工核对客户 ID，不按第一条匹配结果自动归属。同名客户使用独立标签 ID 和客户 ID；选取界面若需显示公司或客户编号，应另行确认界面范围，本次未修改界面。

隔离副本验证：首次新增 44 标签、修订 224 任务；重放新增及修订均为 0，版本、事件、审计和 outbox 不重复；注入同名客户后歧义保护按预期中止且回滚。生产执行退出 0，受保护字段摘要与执行前一致。8 色灰绿、灰蓝、灰紫等配色的 HSL 饱和度均低于 35%。真实接口逐一验证四位创始人均能从 44 个客户详情页读到正确的 224 项任务；无任务的客户返回空列表，未登录 401、跨公司 404，标签查询和任务详情名称、颜色一致。

备份位于 `/root/workpanel-backups/customer-label-170-20261217/before-apply.dump`，已用 `pg_restore --list` 检查。过程与验收证据放忽略目录：`output/customer-label-dry-run.log`、`customer-label-apply.log`、`customer-label-http-verification.json`。回滚须根据审计恢复原标签关联并追加新修订，不能在已有新业务写入后直接用整库备份覆盖；整库备份仅用于隔离恢复或经确认的灾难恢复。

## 这次更新了什么

这套数据仅用于用户要求的整库重建，采用**原PostgreSQL实例内新建空库并切换连接**。旧库保留但不再供新版业务使用；不新建Docker数据库、不执行DROP DATABASE、不清表，也不混用deploy/postgresql独立模型。待新库确认可用后，再由运维按保留策略决定旧库是否删除。

正式结构使用 `server/src/main/resources/db/migration` 当前版本；场景选项为 `SCENARIO_DATASET=annual-2026`，使用独立 `flyway_annual2026_history`。新空库通过 `B1__annual_workplace.sql` 初始化后执行 V2–V9；已有年度历史继续按原脚本校验升级，已发布 V1 不改写。旧 `db/scenario` V1/V2/V3未修改。默认legacy保留旧行为；不能只把新选项用于非年度业务库，SQL会明确拒绝已有业务。

## 2026年11—12月持续经营数据（V7–V9）

本批次用于已启用年度场景的本地验收库，复用相同数据源和独立年度历史；正式表结构与公共接口不变。V7 新增36个客户（24家企业、12名个人），并按固定ID/外部编号补全此前8个本地夹具客户，不匹配其他人工客户。企业、人物及联系方式均为合成信息，邮箱和网站使用 `.example`；业务名称与跟进内容按正常经营场景书写，审计保留合成数据来源。

- 每个客户有匹配类型的主档、明确负责人、四份服务条目及至少八次跨月跟进；企业具备联系人。每位在职非创始年度成员至少负责两个客户，负责人和指定协作者获得必要字段/联系人/跟进授权，预算条目不公开。创始人保持全量读取，待确认、停用与隔离公司账号不获授权。
- 每个客户关联商城会员、四笔订单、三类当前权益及核销账本，覆盖演出、私宴、参访和沙龙。V9为新增客户补充已过期且用尽的历史权益，部分有停用权益及活动结束待交付状态；未来活动保留待开展/待交付，不生成未来完成记录。
- 在职年度成员补岗位职责、合同归档与两份版本快照（接收人维护形成版本差异），含7日、15日、30日到期场景。普通员工不获得全公司人事读取权限。合同和服务确认附件保存为可下载的UTF-8文本，走系统已有 `DATABASE` 历史附件读取分支；未伪造OSS对象，不代表OSS上传或下载已经验收。
- V8为每位在职年度成员追加8项11月任务、6项12月任务，关联参与人、阶段事件和交接评论。11月已有日志保留，只补工作日缺口；12月补至2026年12月4日，当天为草稿。保留已提交日志、原密码和人工修改，不把后续日期的计划当成已完成成果。
- V9只清理固定ID旧夹具中的“演示/验收”显示文案，并修正一条此前被提前推进完成的旧交付日期。原审核、事件和审计历史不改写，迁移审计记录修正来源。

启用方式与原年度流程一致：备份当前本地库后，以 `SCENARIO_DATA_ENABLED=true`、`SCENARIO_DATASET=annual-2026` 和已有合格场景密码启动新版API；确认年度历史到V9成功后关闭开关。重复启动由Flyway跳过，冲突整条版本事务回滚；不得repair历史、改写旧迁移或清库。新空库会由B1至V9完整初始化，但不会复制仅存在本机的8条旧夹具。

定向数据库验收：`powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1 -Tests AnnualOperatingHistoryMigrationTest`，覆盖保留人工资料/密码、全员负责人、完整关联、权限数据范围、核销计数、日期边界、合同附件完整性、重放与冲突回滚。实际部署结果和证据见本节后续核对记录；本批次不部署云端。

2026-12-04本地核对：上述命令退出0，2项真实PostgreSQL测试通过且无跳过，后端打包成功。`pandora-local` 的 API 实际执行年度 V7、V8、V9，随后关闭初始化开关并重建容器，API/Web/data均健康。当前主公司44客户、182补充条目、359跟进、44会员、178权益、294核销、177订单、9活动、196交付；20份职责、20合同、40合同版本。16位在职非创始人员每人至少2个负责客户；11月追加160任务、12月追加120任务，11月日志428条（保留原有17份草稿）、12月1—4日日志80条（4日20份草稿）。未来日期已完成交付为0。

备份：`output/local-docker/before-operating-history.dump`，已用`pg_restore --list`核对。迁移/构建/接口证据：同目录`operating-migration-test.log`、`operating-docker-migration.log`、`operating-live-verification.json`、`operating-data-counts.txt`、`operating-calendar-counts.txt`；实际Web页面截图`operating-crm.png`、`operating-customer-detail.png`、`operating-hr.png`。真实HTTP验收覆盖全部44客户关联数据、全部16位在职非创始人员客户/12月任务日志、人事合同版本与正文下载、越权拒绝；浏览器验证页面确实显示数据。未修改移动端或重建APK，移动端沿用同一本地API，设备页面由用户验收；未部署云端，未验证OSS上传。

## 新库初始化兼容修复（#73）

已发布 V1 的两条改期候选按机器当前日期挑选任务，可能选中无直属上级的创始人，导致 reviewer_id 非空约束失败。B1 保留原场景数据生成，仅为这两条候选选择同公司、当前有效且非本人的直属上级及非创始人申请人；不改变正式审核规则，不伪造创始人待审。

现有业务结构不为空，自动 baseline(0) 会使 Flyway 忽略 B1。年度入口先检查独立历史：没有任何应用记录时，以不加载任何脚本的仅元数据模式和 `target=0?` 创建空历史表，随后关闭跳过执行并正常运行 B1/V2–V6。此流程不登记虚假已执行版本，不删除、repair 或改写已有历史，legacy 数据集保持原初始化路径。B1 仍锁定用户表并拒绝已有业务，冲突事务回滚；重试只使用同一空历史，不重置密码。

旧库已有 V1 或 V6 时不会运行 B1；隔离迁移测试覆盖历史校验、人工修改保留及重复运行。若历史只有先前失败初始化遗留的 baseline(0)，不要手工删除历史或自动 repair；保留该库并在明确的新空库上初始化。本次未连接生产或重播种子，验证结果见[统一入口](backend-validation.md)。

## 数据清单和时间规则

- V1初始21个场景账号：17个主公司正常成员、1个隔离公司负责人、2个待确认成员、1个停用成员；V2/V3追加3位创始人后共24个场景账号，主公司共4位创始人。下述任务总量为V1初始化口径，后续增量见文末。默认公司的维护账号不参与场景公司业务。
- 642条个人任务（正常18人共624条，停用成员18条历史任务）。正常成员每月6条，林予安从10月入职后开始；其余正常成员覆盖6—11月，单人至少12条。另有跨人参与/交接，个人数量不靠重复协作记录凑数。
- 工期1—5天为主、少量8天，起点分散，含交叉和跨周/月任务。按角色生成标题与交付要求，前一阶段任务ID写入正文/交接评论，分组体现同一项目阶段；不是数据库约束型依赖图。
- 主公司10条有效置顶公司重点、正常人员个人重点、任务评论与回复、3份可下载附件、直属单级历史审核/创始人免审、管理员待确认申请、近期outbox通知。
- 一人一天一份日志、正文1—3项任务相关工作，taskIds与log_tasks一致；工作日为主，含少量周末记录与缺交。林予安不生成入职前日志，徐景行入职日保留UNKNOWN。停用成员只到8月28日留历史。
- 日志截止到初始化时的上海业务日，最晚2026-11-30；当天为草稿。不伪造未来工作日志、反馈、验收、归档事件。11月在未来时只提前派发计划任务。日期固定2026，不随重启平移。
- 初始化会触发正常记忆来源事件，但脚本暂时禁用外部记忆提取并清空Neo4j连接，避免对大量历史数据自动调用外部模型、或混用旧库图投影；后续启用须单独核对并重建投影，不删除原图数据。

标签直接使用Mock配色：公司重点 `#FFD9A8`、产品体验 `#CFE5FF`、研发质量 `#DCE8F7`、客户交付 `#F5DDC6`、运营计划 `#E7D4FF`。

## 新登录表

统一测试密码：`test12345678`（12字符）。账号满足3–64字符字母/数字/下划线/点/连字符规则。密码仍由SCENARIO_PASSWORD传入并BCrypt存储，不写入SQL或日志。旧scenario.*账号和旧密码不导入新库。

2026-11-06已按年度场景V1–V6及现有本地账号导出补齐下表，共24个场景账号。新增 `founder-product`、`founder-delivery` 已纳入；云端迁移执行时复用主创始人的既有密码摘要，没有重置已有密码。以下待确认/停用状态为场景初始化口径，后续审批可能改变状态，本地与云端以各自实际数据库为准；本次文档核对未逐个尝试登录。

| 新账号 | 姓名 | 身份 |
|---|---|---|
| boss | 顾明远 | 创始人 |
| boss2 | 钟以宁 | 联合创始人（年度场景V2，用于创始人互审） |
| founder-product | 林知衡 | 联合创始人，产品与资源协同（年度场景V3） |
| founder-delivery | 周予安 | 联合创始人，交付与试点验收（年度场景V3） |
| admin | 许安宁 | 场景管理员 |
| pdir | 沈嘉禾 | 产品总监 |
| rdir | 陆承宇 | 研发总监 |
| ddir | 宋知远 | 交付总监 |
| plead | 方亦宁 | 产品组长 |
| dlead | 程以晴 | 设计组长 |
| rlead | 蒋文博 | 研发组长 |
| tlead | 杜晓棠 | 实施组长 |
| chen | 陈知夏 | 产品经理 |
| lin | 林予安 | 产品助理，10月入职 |
| he01 | 何书瑶 | 交互设计师 |
| xu01 | 徐景行 | 体验设计师 |
| zhou | 周启航 | 后端工程师 |
| zhao | 赵星澜 | 客户端工程师 |
| tang | 唐可欣 | 实施顾问 |
| luo | 罗思齐 | 数据实施 |
| new1 | 叶知秋 | 待管理员确认，无公司业务权限 |
| new2 | 温言 | 待管理员确认，无公司业务权限 |
| off1 | 邵维 | 停用，禁止登录 |
| other | 江亦辰 | 隔离公司负责人，不能访问主公司 |

`sysadmin` 是空库首次引导所需的维护管理员，属于默认公司，首次登录需改密；体验数据请使用boss/admin/zhou，不用sysadmin看场景任务。

## 云端操作（systemd现有部署）

前提：当前服务为 `collaboration-server.service`，运行 `/opt/Grade3_Work/server/target/collaboration-server-1.0.0.jar`，数据库通过本机Docker映射端口访问。**先确保本次代码已合入/拉取，旧JAR不认识新数据集选项。** 本文不代表已在云端执行。

### 1. 拉取并准备新版JAR

```bash
cd /opt/Grade3_Work
git status --short
git switch main
git pull --ff-only origin main
```

若工作区有本地改动先保留，不reset。服务器具备Java21与Maven时，在独立目录打包，不覆盖在线JAR：

```bash
build_dir=$(mktemp -d /opt/Grade3_Work-build.XXXXXX)
git archive HEAD | tar -x -C "$build_dir"
mvn -B -f "$build_dir/server/pom.xml" -DskipTests package &&
install -m 0644 "$build_dir/server/target/collaboration-server-1.0.0.jar" \
  /opt/Grade3_Work/server/target/collaboration-server-1.0.0.jar.new
```

必须构建成功再继续。此命令跳过测试，不是验收通过。若使用Docker镜像提取JAR，参考 [systemd更新指南](cloud-systemd-deployment.md)，必须确认镜像含本次代码；不要启动Compose api抢占8080。

### 2. 一条命令备份原库、建空库并准备连接配置

```bash
sudo python3 scripts/prepare-annual-database.py --new-db workpanel_annual2026
```

脚本读取当前Java进程的DB_URL/SPRING_DATASOURCE_URL，按实际映射端口定位唯一PostgreSQL容器，不猜测55432还是55435；先以0600权限备份原库到/root，再使用原DB_USER创建新空库。数据库用户需有创建库权限；无权限则停止，不改用另一套数据库。

#### 报错“进程没有显式DB_URL/SPRING_DATASOURCE_URL”

此时报错发生在备份、建库、写配置之前，不用删除任何东西。旧服务可能使用JAR默认配置或外部application.yml；脚本不能从环境变量读出URL，所以要求运维明确指定。

先更新本分支脚本，然后查看当前Java到数据库的实际连接端口：

```bash
git pull --ff-only
pid=$(systemctl show collaboration-server --property=MainPID --value)
sudo ss -tnp | grep "pid=$pid,"
```

在服务器本地查看 `systemctl cat collaboration-server` 及其EnvironmentFile、Spring外部配置，核对库名和用户名，不分享包含密码的配置。仓库默认值为 `jdbc:postgresql://127.0.0.1:55432/workpanel` 和用户 `workpanel`；这些只是默认值，不足以证明云端实际使用它。若实际连接端口为55432，且配置确认库名/用户均为workpanel，执行：

```bash
sudo python3 scripts/prepare-annual-database.py \
  --new-db workpanel_annual2026 \
  --source-url jdbc:postgresql://127.0.0.1:55432/workpanel \
  --source-user workpanel
```

如果确认使用55435或其他库名/用户，将参数替换为确认值，不能只因另一套库存在就选择它。显式参数仅指出源库，不关闭备份、目标库已存在拒绝或未知Spring属性覆盖保护。

密码仍优先复用原进程环境/原Spring配置。若原密码只存在外部文件，或psql认证失败，可在服务器本地把该密码存入root持有的0600文件，附加 `--source-password-file /root/workpanel-source-password`；不要在命令行中写密码。脚本会将它写入新的0600环境文件供新服务使用。脚本完成后移除临时密码文件。若命令行/SPRING_APPLICATION_JSON强制指定了数据源，脚本仍拒绝操作，必须先由运维消除高优先级覆盖，避免重启后仍连旧库。

它写入root-only `/etc/collaboration-annual2026.env` 和drop-in `/etc/systemd/system/collaboration-server.service.d/zzzz-annual2026.conf`，保留原用户名、密码、Redis与其他配置。脚本不停止、不重启、不替换JAR，也不删除旧库。存在额外Spring配置、目标库/同名配置已存在或无法确定连接时拒绝执行；先检查输出，不盲目重复。失败后可能留下已备份文件或空库，保留供核对。

配置包含新DB_URL、`SCENARIO_DATA_ENABLED=true`、`SCENARIO_DATASET=annual-2026`、`SCENARIO_PASSWORD=test12345678`、`SESSION_HOURS=168`及默认维护管理员配置。存在别的更晚加载的drop-in或Spring属性覆盖时，须先在服务器本地核对统一；不要发送包含密码的完整配置。

### 3. 备份旧JAR、替换并重启

```bash
cd /opt/Grade3_Work
test -s server/target/collaboration-server-1.0.0.jar.new &&
cp -a server/target/collaboration-server-1.0.0.jar \
  "server/target/collaboration-server-$(date +%Y%m%d-%H%M%S).jar.bak" &&
sudo systemctl stop collaboration-server &&
mv server/target/collaboration-server-1.0.0.jar.new \
  server/target/collaboration-server-1.0.0.jar &&
sudo systemctl daemon-reload &&
sudo systemctl start collaboration-server

journalctl -u collaboration-server -n 150 --no-pager
```

仅systemd应用短暂停机，原数据库容器保持运行。新库会执行正式V1–V23和年度场景V1；查看日志确认两个过程均成功并且应用启动完成。旧客户端token在新库无效，需要重新登录；客户端旧草稿按账号ID隔离，不应作为新场景历史恢复。

### 4. 成功后关闭场景开关

若年度V1报 `42702: column reference "manager" is ambiguous`，正式V1–V23成功不代表场景初始化成功：该错误发生在ApplicationRunner阶段，可能晚于 `Started Application`。先停止systemd的失败重启，再将年度SQL中直属关系查询改为 `SELECT 'annual-'||p.key,'annual-'||p.manager,c FROM annual_people p WHERE p.manager IS NOT NULL;`。此处修复仅适用于年度V1尚未成功且事务已回滚的新库；不得修改其他库已成功应用的迁移或修复校验和来绕过历史。

仅改源SQL不会改变运行JAR，必须重新打包部署。若使用 `git archive HEAD` 构建，须额外将本地修复的SQL复制进构建目录，否则未提交的修复会被遗漏。复用已有新库、环境文件和drop-in，不重复运行建库脚本，不删表或Flyway历史。等待年度 `flyway_annual2026_history` 的V1为success=true、业务数据存在且服务稳定后，才关闭场景开关。仓库已修复SQL，云端执行结果待确认。

```bash
sudo sed -i 's/^SCENARIO_DATA_ENABLED=.*/SCENARIO_DATA_ENABLED=false/; /^SCENARIO_PASSWORD=/d; /^ADMIN_PASSWORD=/d' \
  /etc/collaboration-annual2026.env
sudo systemctl restart collaboration-server
```

保留新DB_URL和annual-2026选项，不删除整个drop-in；否则会切回旧库。账号/任务不删除。不要修改Flyway历史来重新初始化或重置密码。

## 可复现的结果检查（本轮未执行）

### 2026-10-30 云端恢复记录

SSH检查确认云端已修复manager歧义并成功执行年度V1，未再次修改迁移或重建数据库。实际库workpanel_annual2026内有642条任务、1816条日志、10条有效公司重点；正常成员各36条自有任务，10月入职成员12条，停用成员18条历史任务，待确认成员0条。

已备份年度环境文件到云端/root，关闭SCENARIO_DATA_ENABLED并移除一次性密码覆盖，重启systemd服务；检查时MainPID=743853、NRestarts=0、active/running。本机8080健康检查、zhou/boss登录/本人信息/退出均200；移动端公网地址的健康检查、zhou登录/本人信息/退出均200，登录返回有效期168小时。检查会话均已退出，未打印token。未重新编译、运行完整测试或验证移动端界面，其余验收仍待完成。

在新库内可运行：

```sql
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT version, description, success FROM flyway_annual2026_history ORDER BY installed_rank;
SELECT count(*) FROM tasks; -- 642
SELECT count(*) FROM dashboard_items WHERE company_id='annual-cm' AND kind='COMPANY' AND NOT archived; -- 10
SELECT u.account,count(t.id) FROM users u LEFT JOIN tasks t ON t.owner_id=u.id
 WHERE u.profile->>'seedSource'='annual-2026-v1' AND u.status='ACTIVE'
 GROUP BY u.account ORDER BY u.account; -- 每人至少12条
SELECT min(business_date),max(business_date),count(*) FROM daily_logs;
SELECT name,color FROM task_labels WHERE company_id='annual-cm';
```

另需验证新登录、待确认/停用/跨公司拒绝、月历错位、日志关联、附件、事务/幂等、公司重点10条等。本轮沿用用户跳过验收要求，未运行数据库初始化、编译或测试，不能报告上述数量已在云端实际落库。

## 场景文案增量迁移

`V4__readable_seed_references.sql` 将年度种子任务正文中的 `[annual-…]` 转换为同公司任务标题或员工姓名，并同步可编辑审核候选及前值。仅匹配年度种子文案，不全局清洗用户正文，不修改已发布 V1–V3。派发事件与历史评论保持只追加，不改写历史证据、不禁用保护触发器。

`V5__member_profiles_teams_calendar.sql` 补齐虚构成员的空资料；同部门成员进入现有团队，无部门创始人与管理员进入综合管理组，隔离公司使用本公司运营组。手机号为 000 前缀不可拨打示例，邮箱为 `.example`。已有资料、账号密码、角色、状态及汇报关系保留；待确认成员不激活、不生成任务、不伪造入职日期。非场景维护管理员保留原状。

每位在职普通员工追加 8 条 2026-11-06 开始、11 月 9—11 日结束的重叠排期，包含参与人、标签及派发事件，不生成未来完成记录或消息。用于验证原月历前四项加 `+N` 的折叠，界面行为未修改；用户设备验收仍待进行。

2026-11-06 本地已备份并通过既有 `flyway_local_annual2026_history` 执行 V4/V5，随后 V6 也已成功，历史到 V6 全部成功：主公司创始人 4 名、场景未分配成员 0、在职资料缺失 0、10 位在职普通员工各有 8 条新增重叠任务。证据 `output/yellow-theme/local-member-migration.log`，备份 `output/yellow-theme/before-member-enrichment-20261106-110213.dump`。初次 V4 试图更新历史事件，被只追加触发器拒绝并完整回滚；修正后成功，未 repair 或改写历史。

2026-11-06 云端已实际从 V1 升级到 V6，独立历史 `flyway_annual2026_history` 全部成功。主公司创始人 4 名，场景成员未分配、在职资料缺失、跨公司/部门归属错误及示例手机号格式错误均为 0；9 位在职普通员工各有 8 条新增重叠计划，待确认员工新增任务为 0。云端和本地在职人数不同，保留两边已有审批状态，不强行激活待确认账号。新增创始人复用主创始人的既有密码摘要，没有重置已有账号密码。

本次实际库为 `workpanel_annual2026`。部署前备份、旧 JAR、服务配置与远端未提交补丁保存在 `/root/workpanel-backups/20261106-member-enrichment`；停 API 后又保存 `pre-switch-database.dump`，用 `pg_restore --list` 核对成功。迁移由与应用同版本 Flyway 执行，读取现有连接和主创始人摘要，不记录明文凭据、不启用场景密码开关、不 repair 历史。证据为该目录 `annual-migration.log`、`deploy.log`；本机副本在 `output/yellow-theme/`。PR #74 已合并，用户明确豁免本次非作者审阅。设备上 `+N` 的显示仍由用户验收。

## 回滚连接

保留旧库不受影响。若要切回旧库，停止服务，将本次新建的drop-in移到systemd加载目录外，再恢复兼容旧库的JAR：

```bash
sudo systemctl stop collaboration-server
sudo mv /etc/systemd/system/collaboration-server.service.d/zzzz-annual2026.conf \
  /root/zzzz-annual2026.conf.disabled
# 如需要，按记录的具体备份路径恢复旧JAR；原环境文件保持原样。
sudo systemctl daemon-reload
sudo systemctl start collaboration-server
```

切回后新库创建的数据不会自动合并回旧库，客户端需要重新登录。切回前核对原场景初始化开关和JAR版本，避免意外运行旧种子增量；两边数据库都不删除。

## 已知不由本次换库解决的问题

用户随后授权将并行的移动端标签改动一并提交：创建/编辑选择器已改为读取 `/api/task-labels`，使用后端名称、颜色和真实ID，覆盖加载/空列表/失效标签反馈；仍未执行编译和联调，需安装新构建的APK后验证。旧APK不会因数据库更换自动修复。管理者的公司任务卡片当前仍查询授权范围，尚未改为仅本人参与任务，该项不由换库解决。
