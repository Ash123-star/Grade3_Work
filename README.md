# 企业协作智能面板

> [产品需求 v4.0 与 OpenSpec 索引](方案.md)已冻结。下文为已有运行入口，不是新目标；后续前端须先讨论 UI、生成高保真原型并取得用户确认。

企业内部协作系统，目标包含 Flutter Android 客户端、Web 管理端、Spring Boot 后端、PostgreSQL、Redis 和服务端 AI 助手。

产品基线见 [方案.md](方案.md)。仓库包含 Spring Boot、Flutter 客户端和独立 Web 工作台；实际接入范围、部署版本与验收结论须分别核对源码、目标环境及最新验证记录，不能将规划或历史通过结果当作当前交付状态。

Web 端为指定管理员专用工作台（客户经营 `/customer-operations` 含会员查询与 20 列商城原表导入、公司重要事项 `/items`、员工管理 `/employees` 含组织架构与劳动合同、以及操作记录 `/audit`），已移除旧版独立商城、线下活动、客户交接、Web 审批及 `/legacy` 入口。运行与部署见 [Web 运行与部署配置](docs/remote-backend-connection.md)，功能规范见 [统一产品需求文档](方案.md)，实际验收范围见 [统一验证入口](docs/backend-validation.md)。

## 当前状态

- 后端：Spring Boot 3.4、Java 21，使用 PostgreSQL Flyway 模型和 Redis。
- 接口：认证、组织、任务、日报、审核、通知、统计、附件、仪表盘和 AI 已有实现入口。
- 架构：按 `module/<feature>/{api,application,controller,domain,infrastructure,dto}` 分模块，公共契约位于 `contract` 和 `shared`。
- 权限：管理员/创始人全公司，部门负责人本部门，团队长本团队，员工本人；查询、导出、附件和 AI 输入均由服务端校验范围。
- 客户端：`mobile/` 为 Flutter 工程，部分页面仍使用演示数据。
- 验证：按各次验收记录区分通过、失败和未验证项；完整集成测试需要 Docker、PostgreSQL、Redis 和 Maven 依赖环境。

## 仓库结构

`server/` Spring Boot 后端、Flyway 迁移和集成测试
`web/` Vue 3 + TypeScript + Tailwind/shadcn-vue 管理员工作台
`mobile/` Flutter Android 客户端（纯 OSS 静态素材 + 本地许可证）
`infra/terraform/` 阿里云全量云资源 Terraform IaC（OSS / SWAS / ECS / VPC / DNS / RAM）
`deploy/backend/` 后端 API、PostgreSQL、Redis 的 Compose 部署
`deploy/runtime/` PostgreSQL 16 + Redis 7 + Neo4j 5.26 + Java 21 联合运行镜像
`deploy/redis/` Redis 配置与健康检查脚本
`docs/` 后端运行、架构、接口、数据库和验证文档
`openspec/` 需求变更、规格、设计和任务清单
`scripts/` 启动、测试、OSS 资产准备/发布和运维脚本

后端模块位于 `server/src/main/java/cn/workpanel/module/`，包括 `auth`、`organization`、`task`、`calendar`、`log`、`review`、`message`、`analytics`、`ai`、`memory`、`attachment`、`commerce`、`crm`、`dashboard`、`personal`、`profile`、`admin` 和 `development`。根包仅保留 `Application.java`，公共基础设施位于 `core/`（含 `core/openapi/`）、`shared/`、`contract/`、`bootstrap/` 和 `tools/`。

## 文档入口

日常开发先从 [统一文档索引](docs/README.md) 和 [移动端入口](mobile/README.md) 阅读。历史交付记录、旧截图、旧方案与被替代原型已归档至私有 OSS（`workpanel/repo-archive/docs/`）并保留于 Git 历史，最新验证状态统一见 [docs/backend-validation.md](docs/backend-validation.md)。

| 内容 | 文档 |
| --- | --- |
| 产品需求和导航基线 | [方案.md](方案.md) |
| 后端运行、部署和配置 | [docs/backend.md](docs/backend.md) |
| 云端现有 systemd 部署、更新与回滚 | [docs/cloud-systemd-deployment.md](docs/cloud-systemd-deployment.md) |
| 6—11月新数据集、短账号与空库重建 | [docs/annual-scenario-rebuild.md](docs/annual-scenario-rebuild.md) |
| 后端分层、模块职责和依赖 | [docs/backend-architecture.md](docs/backend-architecture.md) |
| REST、SSE、附件和 AI 接口 | [docs/backend-interface.md](docs/backend-interface.md) |
| 数据库表和迁移说明 | [docs/database-schema.md](docs/database-schema.md) |
| 最新前后端验证与限制 | [docs/backend-validation.md](docs/backend-validation.md) |
| 组员开发流程和 PR 约定 | [docs/development-workflow.md](docs/development-workflow.md) |
| OpenSpec 变更列表 | [openspec/changes](openspec/changes) |

## 后端快速启动

需要 Docker Desktop、Compose v2、Java 21 和 Maven 3.9：

```powershell
Copy-Item deploy/backend/.env.example deploy/backend/.env
# 编辑 deploy/backend/.env，填写数据库、Redis 和初始管理员配置
powershell -ExecutionPolicy Bypass -File scripts/start-backend.ps1
```

默认地址：`http://127.0.0.1:8080/api`；Swagger：`http://127.0.0.1:8080/api/docs`；OpenAPI：`http://127.0.0.1:8080/api/openapi`。

后端统一使用 `server/src/main/resources/db/migration/` 的 Flyway 模型（历史独立 `deploy/postgresql/` 模板已移除）。

## 验证命令

```powershell
openspec.cmd validate --all --strict
mvn.cmd -f server/pom.xml -DskipTests compile
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1
```

测试脚本会创建独立的随机容器和端口，并清理自己创建的资源。Docker 不可用时，不能把测试报告为通过，应在 [docs/backend-validation.md](docs/backend-validation.md) 记录阻塞原因。

## 核心维护规则

不要随意创建文档：先复用已有主题，只有必要且有长期独立价值时才新建并加入 [总索引](docs/README.md)。小修改不创建OpenSpec；PR描述依据Git目标分支到HEAD的完整差异，更新时核对上次提交到HEAD的增量，禁止依赖会话历史。执行步骤见 [协作流程](docs/development-workflow.md)。

## 开发约束

- 新能力先澄清需求、权限、数据、状态、异常、非目标和验收条件，仅具体大功能且无合适现有 change 时新建 OpenSpec，小修改不创建。
- Controller 只负责协议映射和输入校验；应用层负责事务和用例编排；领域层负责规则；基础设施层负责数据库、缓存、消息和外部服务。
- 数据库变更只能新增 Flyway 迁移，不能修改已发布迁移。
- 派发页面不得出现完成情况字段或替代状态字段（任务管理列表在开始时间前展示服务端只读 `phase`）；日志页不保留右上角下属日志入口，既有服务端日志权限继续校验。
- CRM 客户新建与全量查看权仅限本公司在职已改密 `FOUNDER`，员工仅见自己跟踪且获逐条目授权的客户，可追加跟进备注、不可直接修改主档（须提交修改经上级审核生效）。
- AI 只能由服务端调用 DeepSeek，API Key 使用环境变量，结果必须人工确认后才能创建任务。
- 未通过测试或可重复检查不得标记功能完成。

详细规则见 [AGENTS.md](AGENTS.md) 和 [docs/development-workflow.md](docs/development-workflow.md)。

## OpenSpec 常用命令

```powershell
openspec.cmd list
openspec.cmd status --change unified-oss-resource-storage
openspec.cmd validate --all --strict
```

Codex、Claude Code 和 CodeBuddy 共用 `openspec/config.yaml` 和变更目录。已归档变更位于 `openspec/changes/archive/`，未完成变更必须保留 proposal、design、specs 和 tasks。
