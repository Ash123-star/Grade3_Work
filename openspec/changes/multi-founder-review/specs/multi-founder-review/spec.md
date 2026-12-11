## ADDED Requirements

### Requirement: Founder exemption without peer review
P0；创始人权限内非 MEMBERSHIP 新申请 SHALL 同事务校验权限和版本后以 APPROVED/FOUNDER_EXEMPT 生效，无论公司创始人数；MUST NOT 创建互审步骤。
#### Scenario: Multiple founders
- **WHEN** 公司有多位创始人且其中一位提交合法修改
- **THEN** 修改 SHALL 免审生效、留审计并通知本人，其他创始人不收到待审任务
#### Scenario: Unauthorized founder action
- **WHEN** 创始人提交越权或过期版本候选
- **THEN** 系统 MUST 拒绝且不产生部分生效数据

### Requirement: Direct superior reviews department manager requests
P0；部门经理等非创始人的申请 SHALL 只分配当前有效直属上级，禁止随机选择其他创始人或管理员兜底。MEMBERSHIP SHALL 仍由管理员确认。
#### Scenario: Multiple founders above organization
- **WHEN** 部门经理的直属上级是创始人A，公司另有创始人B
- **THEN** 只有A SHALL 能审核；B读取或决定 MUST 返回403；申请人不能更换审核人
#### Scenario: No valid direct superior
- **WHEN** 直属上级未配置、停用或关系成环
- **THEN** 申请 SHALL 保持待审并通知配置关系，不分配其他创始人
#### Scenario: Relation changes
- **WHEN** 当前直属关系经合法组织变更更新
- **THEN** 待审步骤 SHALL 在同一事务内按新关系更新，旧审核人失去决定权；组织变更失败不改派

### Requirement: Retire pending founder peer requests
P0；V32前向迁移 SHALL 将旧FOUNDER_PEER待审申请及其待审步骤设为SUPERSEDED，保留已决历史和候选，写审计和通知。MUST NOT 应用候选或修改目标业务对象。旧申请必须重新提交，不能继续或更换审核人。
#### Scenario: Upgrade pending and decided records
- **WHEN** 数据库包含互审待审、已批准和直属审核申请
- **THEN** 仅互审待审 SHALL 作废，已决和直属申请不变，业务版本不变
#### Scenario: Old client retries
- **WHEN** 旧客户端尝试决定、换人或reroute旧互审申请
- **THEN** 服务端 MUST 拒绝，不新增步骤、业务修改或成功通知

### Requirement: Concurrent direct decisions apply once
P0；决定 SHALL 锁定申请并校验PENDING、直属关系、版本和非自审；无效或重复决定 MUST 回滚。
#### Scenario: Parallel approval
- **WHEN** 直属上级并发批准同一申请
- **THEN** 仅一次 SHALL 生效、写审计和outbox，其他请求返回409

### Requirement: Explicit non-CRM fallback reviewer
P0；无有效直属上级的非 CRM 申请 SHALL 可由本公司 ADMIN 配置公司级后备审核人自动兜底，也可由申请人（尚未分配时）或 ADMIN 对单个待分派申请显式指派。后备人员 MUST 为同公司在职、已改密且具备管理/审核资格的人员；申请人本人 MUST 被拒绝（403 SELF_REVIEW）。直属上级存在时 MUST 优先于后备配置；配置变更或直属关系恢复 MUST 在同一事务内重新评估仍待审申请。无合格后备人员时 SHALL 保持待审并记录配置异常，不得静默生效。
#### Scenario: Fallback assigned and replaced
- **WHEN** ADMIN 配置后备审核人后，无直属员工提交申请
- **THEN** 申请 SHALL 分配给该后备人员并通知；ADMIN 更换配置后同一待审申请 SHALL 重新分配给新后备人员
#### Scenario: Self-review and invalid reviewer
- **WHEN** 申请人选择自己作为审核人，或选择无审核资格/已停用/跨公司人员
- **THEN** 系统 MUST 分别返回 403 或 400，且不创建审核步骤
#### Scenario: Direct manager restored
- **WHEN** 原待分派员工补齐正式直属上级
- **THEN** 同一申请 SHALL 由直属上级接管，旧后备步骤作废并通知

### Requirement: Client review display consistency
P1；真实和Mock客户端 SHALL 使用同一免审及直属规则；历史互审显示已停用，不提供换人入口，作废通知跳转审核详情。请求失败 MUST NOT 伪装成功。
#### Scenario: Retired request display
- **WHEN** 申请人查看旧互审作废记录
- **THEN** 客户端 SHALL 显示作废和重新提交提示，无批准或恢复入口
