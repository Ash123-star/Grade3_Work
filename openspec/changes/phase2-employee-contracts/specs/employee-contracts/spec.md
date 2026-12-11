## ADDED Requirements
### Requirement: Explicit personnel permissions
P0。系统 SHALL 仅允许同公司、在职、已改初始密码且账号与配置精确匹配的 ADMIN 访问档案、合同及附件。旧 READ/MANAGE 授权和原上传者身份不得放行。
#### Scenario: Unauthorized request
- **WHEN** 未授权员工或其他公司人员请求合同或附件
- **THEN** 系统拒绝访问且不返回敏感字段
#### Scenario: Revoked access
- **WHEN** 原管理员账号变更、停用或不再符合条件
- **THEN** 旧会话后续请求立即失去合同访问权限
### Requirement: Employee contract archive
P0。系统 SHALL 复用员工ID和岗位，支持职责、合同日期及私有附件归档；修改必须检查版本并记录审计。
#### Scenario: Valid archive
- **WHEN** 指定管理账号提交有效日期和本人上传的独立附件
- **THEN** 合同保存并仅可由同公司指定管理账号查看
#### Scenario: Invalid revision
- **WHEN** 日期无效、员工跨公司、附件被其他业务占用或版本过期
- **THEN** 请求拒绝且不部分修改
### Requirement: Idempotent expiry reminder
P0。系统 SHALL 按北京时间在到期前30天、7天、当天仅向当前符合条件的公司管理账号发送站内提醒；历史合同接收人不作为投递依据，合同版本、节点、人员组合不得重复发送。
#### Scenario: Repeated scan
- **WHEN** 同一节点被重复或并发扫描
- **THEN** 每位接收者仅生成一条事务消息
#### Scenario: Ineligible recipient
- **WHEN** 接收者已停用或撤权
- **THEN** 不发送提醒且不能读取合同或通过通知列表、未读数、SSE 获取旧提醒
### Requirement: Unified employee management
P0。系统 SHALL 将档案与合同放在 Web 员工管理下，旧 `/hr` 地址兼容跳转，不提供授权或指定提醒接收人控件。
#### Scenario: Initial password change
- **WHEN** 首次登录的账号需要更换初始密码
- **THEN** 人事入口先允许改密并要求以新密码重新登录，在授权确认前不加载人事数据；原密码错误时保留改密入口并显示错误
#### Scenario: Historical grant
- **WHEN** 有旧权限的员工或非指定 ADMIN 使用旧链接或直接请求
- **THEN** 页面拒绝加载私有数据，服务端拒绝读写及授予权限

### Requirement: Initial unsigned employee draft
P0。系统 SHALL 为入职员工及存量在职且无归档的员工建立唯一初始未签草稿，仅带入可核对的双方名称。系统 MUST NOT 自动填写金额、期限或签署日期。
#### Scenario: Activation or migration replay
- **WHEN** 在职员工缺少合同，或其有效状态被重复保存
- **THEN** 仅保留一份初始草稿；不覆盖已有草稿或归档，停用及待确认员工不补建。
#### Scenario: Partial and conflicting edits
- **WHEN** 指定管理员保存草稿，但尚未填写工资、期限或上传附件
- **THEN** SHALL 允许以当前版本部分保存；旧版本写入拒绝，不覆盖已保存内容，不产生归档或提醒。

### Requirement: 合同归属员工组织树选择
管理网页归档合同选择员工 SHALL 使用部门→团队→员工组织树，支持姓名及组织路径搜索，保留已选员工；历史停用员工仍可按既有规则归档，不扩大人事访问权限。
#### Scenario: 组织筛选后归档
- **WHEN** 指定管理员从组织树选中员工后更换搜索词并提交归档
- **THEN** SHALL 使用原已选员工ID且不被搜索结果覆盖；未选员工 MUST 阻止保存。

### Requirement: Versioned contract files and signing lifecycle
P0 / Issue #130。系统 SHALL 采用general-draft-v1结构，对同一不可变字段版本异步生成DOCX/PDF；不完整文本 MUST 标明草稿。生成任务 SHALL 持久化且同版本唯一，失败可显式重试，过期租约可恢复；两种文件同时完成才能下载。文件 MUST 使用现有私有存储并实时校验指定管理账号，不能通过上传者身份、其他业务绑定或旧会话绕过。
#### Scenario: Generation failure and replay
- **WHEN** 同版重复请求或对象存储暂时失败
- **THEN** SHALL 复用同一任务，不重复建员工或草稿，不返回半成品；重试成功后两种格式内容及版本一致，旧版文件继续对应旧快照。
#### Scenario: Ready and signed are different
- **WHEN** 管理账号将草稿转为待签
- **THEN** SHALL 验证主要条款、合同类型和期限；转为SIGNED MUST 另有独立签署附件、人工确认和非未来签署日期，生成文件不得自动签署。
#### Scenario: Signed revision and termination
- **WHEN** 已签合同被修改或终止
- **THEN** MUST 拒绝覆盖原文；终止保留新归档版本并停止后续提醒，只有显式newAgreement才能建立修订草稿，历史文本、签署附件与版本保持不变。
