## ADDED Requirements
### Requirement: Explicit personnel permissions
P0。系统 SHALL 仅允许同公司、在职、已改初始密码的 ADMIN 访问档案、合同及附件。旧 READ/MANAGE 授权和原上传者身份不得放行。
#### Scenario: Unauthorized request
- **WHEN** 未授权员工或其他公司人员请求合同或附件
- **THEN** 系统拒绝访问且不返回敏感字段
#### Scenario: Revoked access
- **WHEN** 原管理员角色被撤销、停用或不再符合条件
- **THEN** 旧会话后续请求立即失去合同访问权限
### Requirement: Employee contract archive
P0。系统 SHALL 复用员工ID和岗位，支持职责、合同日期及私有附件归档；修改必须检查版本并记录审计。
#### Scenario: Valid archive
- **WHEN** 有效管理员提交有效日期和本人上传的独立附件
- **THEN** 合同保存并仅可由同公司有效管理员查看
#### Scenario: Invalid revision
- **WHEN** 日期无效、员工跨公司、附件被其他业务占用或版本过期
- **THEN** 请求拒绝且不部分修改
### Requirement: Idempotent expiry reminder
P0。系统 SHALL 按北京时间在到期前30天、7天、当天向本公司每位符合条件的管理员发送站内提醒；历史合同接收人不作为投递依据，合同版本、节点、人员组合不得重复发送。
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
- **WHEN** 有旧权限的员工或已失权的 ADMIN 使用旧链接或直接请求
- **THEN** 页面拒绝加载私有数据，服务端拒绝读写及授予权限

### Requirement: Initial unsigned employee draft
P0。系统 SHALL 为入职员工及存量在职且无归档的员工建立唯一初始未签草稿，仅带入可核对的双方名称。系统 MUST NOT 自动填写金额、期限或签署日期。
#### Scenario: Activation or migration replay
- **WHEN** 在职员工缺少合同，或其有效状态被重复保存
- **THEN** 仅保留一份初始草稿；不覆盖已有草稿或归档，停用及待确认员工不补建。
#### Scenario: Partial and conflicting edits
- **WHEN** 有效管理员保存草稿，但尚未填写工资、期限或上传附件
- **THEN** SHALL 允许以当前版本部分保存；旧版本写入拒绝，不覆盖已保存内容，不产生归档或提醒。

### Requirement: Signed contract lifecycle
P0。系统 SHALL 支持 `DRAFT → PENDING_SIGNATURE → SIGNED → TERMINATED`，仅有效管理员可推进。转待签 MUST 校验合同名称、起止日期和必填条款，锁定同一内容版本并生成 DOCX/PDF；生成或存储失败 MUST 保持 DRAFT、记录尝试次数与错误并允许同版本重试。确认签署 MUST 以签署件或生成 PDF 建立正式归档、写签署日期与审计；终止 MUST 记录原因和生效日期并停止后续到期提醒。已锁定或已签署合同 MUST 拒绝草稿修改。
#### Scenario: Successful signing and termination
- **WHEN** 管理账号提交完整草稿、生成文件并确认签署，随后终止合同
- **THEN** 合同 SHALL 先进入待签并锁定，再以同一版本归档为已签署；终止后状态为已终止且不再产生新的到期提醒
#### Scenario: Generation failure retry
- **WHEN** DOCX/PDF 生成或私有存储失败
- **THEN** 草稿 SHALL 保持 DRAFT，记录失败信息，旧版本冲突仍返回 409；同一版本重试成功后只生成一份待签版本
#### Scenario: Unauthorized lifecycle write
- **WHEN** 非有效管理员、停用或未改密账号尝试提交、签署或终止
- **THEN** 系统 MUST 返回 403 且不改变合同状态

### Requirement: 独立合同录入和统一档案
P0。系统 SHALL 限本公司有效管理员逐文件私有解析图片、PDF、DOCX，拒绝 DOC、宏及加密文件；合同原文与证据独立核对，人工勾选后幂等原子建档或关联已有员工，树和列表共用资料与文件抽屉。

#### Scenario: 多份原件
- **WHEN** 管理员上传两张合同图片和一张小票
- **THEN** MUST 分别识别、忽略小票，确认后复用各自的原件并支持鉴权预览下载。

#### Scenario: 无有效资料和冲突
- **WHEN** 全部无关、证据无法验证或人工确认发生身份冲突
- **THEN** SHALL 分别提示未解析出有效信息、剔除无依据字段或按项报告冲突并回滚整批。

#### Scenario: 分批上传后恢复审核
- **WHEN** 有效管理员重新打开录入窗口
- **THEN** 系统 SHALL 仅列出本人本公司最近 20 个未过期的排队、解析中和待审核批次，重新读取服务端结果，不重复上传、不恢复未提交的编辑或勾选；其他管理员或已过期批次 MUST 不可见。

### Requirement: 合同归属员工组织树选择
管理网页归档合同选择员工 SHALL 使用部门→团队→员工组织树，支持姓名及组织路径搜索，保留已选员工；历史停用员工仍可按既有规则归档，不扩大人事访问权限。
#### Scenario: 组织筛选后归档
- **WHEN** 有效管理员从组织树选中员工后更换搜索词并提交归档
- **THEN** SHALL 使用原已选员工ID且不被搜索结果覆盖；未选员工 MUST 阻止保存。
