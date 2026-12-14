# 仓库文档总索引

产品从 [方案](../方案.md) 开始，协作以 [AGENTS核心规则](../AGENTS.md) 和 [开发流程](development-workflow.md) 为准。**先找主题、原位更新；只有必要才新建文档，只有具体大功能才新建OpenSpec。** 一个主题一个维护入口；单次交付写Issue/PR，过程日志/截图放忽略的`output/`。目录职责、更新和删除流程见 [管理框架](development-workflow.md#文档管理框架核心)。

## 需求、协作与规格

| 内容 | 入口与定位 |
| --- | --- |
| **唯一产品需求文档（PRD）** | **[统一产品需求规格说明书](../方案.md)**（v3.0，2026-12-01 对齐）：唯一且完整的产品需求、冲突决议、真实 CRM 调研与模型、全角色/逐条目权限矩阵、32 个用户故事及全端验收用例入口；原分散需求文档已整合移除，原始 `Pandora_PRD.docx` 归档于 OSS（`oss://panduola-work/workpanel/repo-archive/docs/Pandora_PRD.docx`） |
| 课程实训原要求 | [实训要求](<2026-2027-1 软件开发与测试综合实训 项目要求.md>)（保留课程原始要求） |
| 核心规则及协作 | [AGENTS](../AGENTS.md)、[开发流程与Git比较](development-workflow.md)、[PR模板](../.github/pull_request_template.md) |
| OpenSpec 与变更追踪 | [OpenSpec指南](openspec-guide.md)、[活动变更](../openspec/changes/)、[同步规格](../openspec/specs/) |
| 二期全链路闭环开发方案 | [二期全链路闭环与管理端重构详细开发方案](phase2-closure-development-plan.md)（含 Web 统一左侧导航、去 JSON、活动库导入、Android 选择器化及六大业务链修复） |
| 二期客户交互重构与跟进审批 | [客户管理交互重构、多负责人派发与跟进审批技术开发详细文档](crm-refinement-technical-design.md)（客户等级二分化、信息块分享、去委派、员工职务、删业务/任务标签、多选负责人与跟进审批中心闭环） |
| 二期 CRM 移动原型 | [任务 A 设计](../openspec/changes/crm-customer-workspace/design.md)、[移动 HTML 原型](../mobile/prototypes/crm-customer-workspace.html) |
| 客户端入口 | [Flutter运行](../mobile/README.md)、[移动端专题索引](../mobile/docs/README.md) |
| 脚本 | [脚本索引](../scripts/README.md)；运行参数以脚本为准 |

## 运行、架构与数据

| 主题 | 唯一入口及补充材料 |
| --- | --- |
| 后端启动与架构 | [运行配置](backend.md)、[模块边界](backend-architecture.md) |
| Web 运行与部署 | [Web 运行、远程 API 配置与静态部署](remote-backend-connection.md)、[管理员后台验证](admin-console-validation.md) |
| 接口 | [后端契约](backend-interface.md)（含认证/限流、组织、任务/日历、日志、审核、商城 `/commerce`、客户 `/customers`、线下交付 `/offline-deliveries`、人事 `/hr`）、[OpenAPI快照](openapi.json)、[客户端接入与待验收](backend-interface-gaps.md)；Controller/运行时SpringDoc为核对来源 |
| 数据库 | [server Flyway结构](database-schema.md)；[数据运行环境说明](data-infrastructure.md)（历史独立 `deploy/postgresql/` 已清理） |
| 初始化与场景 | [年度场景重建](annual-scenario-rebuild.md)、[本地种子](local-scenario-data.md)；不可当真实业务数据 |
| 云端运维与 IaC | [systemd部署/备份/回滚](cloud-systemd-deployment.md)、[阿里云 Terraform IaC](../infra/terraform/README.md)；旧Compose环境须明确隔离 |
| OSS资源 | [私有文件、静态素材发布、历史迁移与回滚](oss-storage.md) |
| 个人事项接口 | [个人每日事项接口与幂等契约](personal-todos-interface.md) |
| 任务与月历发布 | [任务生命周期](task-lifecycle-release.md)、[月历移动/完整行/证据/回滚](calendar-task-drag-release.md)；不再分散维护批次发布文件 |

## AI专题

| 主题 | 入口 |
| --- | --- |
| 办事工作台 | [API](ai-work-assistant-api.md)、[部署/迁移/专项验收](ai-work-assistant-deployment.md)、[需求和未完成项](../openspec/changes/ai-work-assistant/tasks.md) |
| 地图与长期记忆 | [运维](ai-map-operations.md)、[验证](ai-map-validation.md)；产品需求已并入 [产品需求文档第 6 章](../方案.md#6-ai-能力需求ai-办事工作台与-ai-地图长期记忆) |
| 检索实验 | [检索评估](ai-map-retrieval-evaluation.md)、[指标数据](ai-map-retrieval-metrics.json) |
| 四路线实验 | [对照评估](ai-map-four-way-evaluation.md)、[评估数据](ai-map-four-way-evaluation.json)；与检索实验不是同一基准 |

## 验证与历史材料

[二期四人真机测试手册](phase2-device-testing.md)：按商城、客户授权、员工手机、审批与人事分工，包含操作路径、跨端交接、预期结果和记录模板。

当前修复批次和历史完整自动化结果统一见 [验证入口](backend-validation.md)，其中记录完成情况列、五行折叠、同页人员树及todo并发分页的实际复验结果与剩余项；年度场景初始化缺陷见Issue #73。设备性能、TalkBack、合并后安装包签收和人工矩阵仍须按 [产品需求文档第 10 章](../方案.md#10-端到端验收用例总表与发版门槛) 完成，不能用历史通过或源码实现代替。

以下保留独立验收价值，**只适用于所记录提交和环境**，不可当作最新失败数或对当前环境的健康承诺：

| 历史主题 | 材料 |
| --- | --- |
| 2026-10-29/30接口整合 | [数据库契约验证](database-contract-verification-2026-10-29.md)、[合并前验证](premerge-verification-2026-10-29.md)、[前后端联调](frontend-backend-integration-validation-2026-10-30.md) |
| 权限、安全、管理端 | [安全回归](member-b-security-regression.md)、[week6真实联调](member-b-week6-live-validation.md)、[管理端验收](web-admin-management-validation.md)、[week7验收](zhw-week7-validation.md) |
| 课程阶段材料 | [课程周报2026-10-23](weekly-report-2026-10-23.md) |
| 客户端限定批次 | [移动端历史与设备限制](../mobile/docs/README.md#历史验收与限制) |
| 移动端补充快照 | [历史补充YAML](mobile-openapi-contract.yaml)；不是运行时能力，不据此猜接口 |

其他重复状态表、分散旧需求文档、本地Issue副本、过期handoff与批次报告已合并到 [统一产品需求文档](../方案.md) 及以上主题入口；需要旧原文时从Git历史查询。活动OpenSpec的未完成项和必要机器证据保留，不能为减少目录而伪造完成或归档。素材许可证与署名随各素材目录维护，不属于清理对象。
