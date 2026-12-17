## ADDED Requirements

### Requirement: Provisioning and scoped access
系统 SHALL 关闭自行注册，由指定管理员核对签署件并归档后开通员工；初始化管理员无公开默认密码并首次改密。服务端 MUST 校验角色、公司、组织、对象及实时授权。

#### Scenario: Reject privilege escalation
- **WHEN** 员工注册请求携带管理员角色或请求他人私有日志
- **THEN** 服务端拒绝越权，不因客户端传参扩大范围

#### Scenario: Respect hierarchy
- **WHEN** 团队长查询下属日志、任务、报表或候选接收人
- **THEN** 仅返回当前组织范围内数据；调岗或停用后重新校验访问资格

### Requirement: Versioned review by business scope
系统 SHALL 按 multi-founder-review 区分客户创建人和非 CRM 直属审核。管理员维护员工和事项直接生效并审计，审批不得自审。

#### Scenario: Await independent reviewer
- **WHEN** 修改提交且没有独立复核人
- **THEN** 保持待审且旧版本有效，不自动通过

#### Scenario: Reject stale approval
- **WHEN** 另一修改已使对象版本变更
- **THEN** 阻止过期版本覆盖并要求重新复核
