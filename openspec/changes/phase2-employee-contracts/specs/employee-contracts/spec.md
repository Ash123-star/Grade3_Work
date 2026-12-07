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
