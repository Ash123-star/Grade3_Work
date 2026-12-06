## ADDED Requirements

### Requirement: Maintained operating history
P0：年度增量 SHALL 为主场景公司新增至少36个完整客户，所有在职非创始员工 SHALL 拥有至少两个负责客户及显式条目授权。每个客户 SHALL 具有符合类型的档案、跨月跟进、会员权益/核销、订单与四类线下服务。岗位职责、可下载合同及版本 SHALL 覆盖在职年度人员；内容为虚构的经营场景，业务页面名称不得用“演示”替代业务描述。

#### Scenario: Existing annual database upgrades
- **WHEN** 在已有年度库执行 V7–V9
- **THEN** SHALL 保留已有密码和业务记录、补全指定旧场景客户，新增2026年11月至12月4日的任务与缺失日志，且重启不重复写入

#### Scenario: Data scope and chronology
- **WHEN** 普通员工、待确认用户或隔离公司用户查询数据
- **THEN** MUST 保留原权限边界；普通员工仅见获授权客户，待确认用户无公司业务数据，日志不早于入职或晚于12月4日，未来交付只能待开展，合同本地下载不等于OSS验证

### Requirement: Enrich existing fictional annual members
P0：年度增量迁移 SHALL 补齐场景成员空资料及同公司团队归属，保留已填资料、角色、状态和汇报关系。非场景维护账号 MUST 保持原样。

#### Scenario: Existing annual database
- **WHEN** 已有年度库升级到 V5
- **THEN** SHALL 在主公司拥有四名创始人，为无团队成员分配同公司同部门团队，并为每位在职普通员工追加八条重叠排期及参与关系，使月历可复现溢出折叠

#### Scenario: Pending member or conflicting ownership
- **WHEN** 成员仍待确认或已有团队与公司部门冲突
- **THEN** MUST 不激活待确认成员、不为其生成业务任务；归属冲突时整体拒绝迁移，不能跨公司分配或覆盖既有资料

### Requirement: Fresh annual scenario dataset
P0：系统 SHALL 在显式启用annual-2026数据集时，通过同一DataSource与独立Flyway历史在空业务库生成2026年6—11月数据。现有正式与旧场景迁移 MUST 保持原样，默认路径保持兼容。

#### Scenario: Fresh database and repeated startup
- **WHEN** 新库完成正式迁移并配置合格密码，随后启动两次
- **THEN** SHALL 首次生成关联场景，第二次跳过且不重复或重置密码

#### Scenario: Existing versioned history
- **WHEN** 已有年度 V1 或 V6 的历史库加载新增 B1
- **THEN** SHALL 校验原脚本并仅执行后续增量，不能执行 B1、修改历史校验和、重置密码或覆盖人工修改

#### Scenario: Reschedule examples need an independent reviewer
- **WHEN** 新库为年度场景生成待审及驳回的改期样本
- **THEN** SHALL 仅选择有效非创始人申请人与同公司有效非本人直属上级；不能把无上级创始人的免审操作伪造为待审或写入空审核人

#### Scenario: Nonempty or invalid target
- **WHEN** 已有业务/其他人员/旧场景或账号冲突，或者密码未满足12字符和72字节限制
- **THEN** MUST 拒绝场景初始化，不能删除或覆盖已有业务

### Requirement: Staggered tasks and truthful logs
P0：18名正常场景成员 SHALL 各有至少5条任务，任务有角色职责、多样起止日期、Mock五色标签与同事交接。公司 SHALL 有10条有效重点。日志 MUST 按人按日唯一并关联本人参与任务，不生成未来提交或入职前日志。

#### Scenario: June to November calendar
- **WHEN** 查询已入职成员6—11月排期
- **THEN** SHALL 呈现短任务、交叉任务、空白日期及少量跨周/跨月任务，11月未来任务无伪造完成事件

#### Scenario: Pending, disabled and other company
- **WHEN** 查询待确认、停用或其他公司成员
- **THEN** MUST 保留相应权限限制，待确认无业务任务、停用只留历史，隔离公司任务不关联主公司

### Requirement: Short usable test credentials and rebuild instructions
P0：账号 SHALL 使用至少3字符合法短名，密码 SHALL 从环境传入并满足现有正式策略。部署说明 MUST 保留原systemd/数据库实例，采用新空库切换并说明回滚和未验证边界。

#### Scenario: Cloud rebuild
- **WHEN** 运维按说明新建库并启动新版JAR
- **THEN** SHALL 可运行正式迁移与年度初始化，旧库保留；错误时可恢复原连接，不依赖旧场景账号密码
