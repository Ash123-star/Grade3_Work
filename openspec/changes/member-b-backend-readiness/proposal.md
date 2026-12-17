## Why

认证、组织和审核统一执行[方案 v4.0](../../../方案.md)，保留登录防护、实时权限与并发验收。

优先级 MVP。原认证 #3、组织 #4、审核 #5 仅供追溯，新增任务按主题变更关联。

## What Changes

- 按认证、组织、审核的依赖顺序规划，集中验收。
- 关闭公开注册，接入合同归档后开通、Web 指定身份、首次改密、登录失败防护、会话注销与实时状态检查。
- 将 B 模块的业务规则、事务与数据库访问移出 Controller，并补齐组织完整性、独立审核、版本冲突和审计验收。
- 按 multi-founder-review 区分客户审核与非 CRM 直属审核，禁止管理员凭角色代审。
- 建立单元、真实 PostgreSQL/Redis 集成、安全和性能证据，以及接口、迁移、贡献与 PR 追溯。

范围：auth、organization、review 及测试和迁移；产品基线 US-01 至 US-04 及客户申请。保留模块边界。

验收：合同归档入职、登录、组织权限变更、客户与非 CRM 业务审核；核对无效输入、越权、自审、并发冲突及性能。

## Capabilities

### New Capabilities

无。复用现有后端能力，避免重复规格。

### Modified Capabilities

- `collaboration-backend`: 细化认证与组织范围、候选版本与独立审核，增加登录失败防护、组织完整性及成员 B 交付验收要求。

## Impact

- 预计涉及 `server/src/main/java/cn/workpanel/module/{auth,organization,review}`、对应测试、`server/src/main/resources/db/migration` 和后端文档。
- 公共 Security、Actor、Db、Business、OpenApi 由 E 协调；任务/日志变更应用由 C 协调，事务 outbox/通知由 D 协调，客户端由 A/E 联调。
- 保留现有 PostgreSQL 会话和候选版本模型；登录防护可能新增 Flyway 迁移，不修改已发布迁移。契约变化与 E 同步 SpringDoc、接口文档和 OpenAPI 快照。
- 与 `initial-product` 2.1–2.4、`architecture-modularization`、`api-contract-unification` 和 `database-schema-hardening` 建立任务映射，不重复勾选已有任务。
- 当前回归 10 项中 9 项通过、1 项任务转交失败；C/E 测试夹具与范围规则核对列为最终回归依赖。规划完成不代表功能完成，不触发功能提交、推送或归档。
