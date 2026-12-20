# 仓库文档总索引

产品从 [方案](../方案.md) 开始，协作以 [AGENTS核心规则](../AGENTS.md) 和 [开发流程](development-workflow.md) 为准。**先找主题、原位更新；只有必要才新建文档，只有具体大功能才新建OpenSpec。** 一个主题一个维护入口；单次交付写Issue/PR，过程日志/截图放忽略的`output/`。目录职责、更新和删除流程见 [管理框架](development-workflow.md#文档管理框架核心)。

## 需求、协作与规格

| 内容 | 入口与定位 |
| --- | --- |
| **唯一产品需求文档（PRD）** | [方案 v4.0 与活动规格索引](../方案.md)（2026-12-16 冻结）。原始 `Pandora_PRD.docx` 与历史方案/周报/旧验收归档于私有 OSS（`oss://panduola-work/workpanel/repo-archive/docs/`） |
| 课程实训原要求 | [实训要求](<2026-2027-1 软件开发与测试综合实训 项目要求.md>)（保留课程原始要求） |
| 核心规则及协作 | [AGENTS](../AGENTS.md)、[开发流程与Git比较](development-workflow.md)、[PR模板](../.github/pull_request_template.md) |
| OpenSpec 与变更追踪 | [OpenSpec指南](openspec-guide.md)、[活动变更](../openspec/changes/)（16 个里程碑活动变更）、[归档变更](../openspec/changes/archive/)（14 个阶段归档）、[同步规格](../openspec/specs/) |
| 双端前端 | [先讨论、再出高保真原型、确认后实施](../openspec/changes/flutter-android-ui-shell/specs/cartoon-ui-kit/spec.md) |
| 客户端入口 | [Flutter运行](../mobile/README.md)、[移动端专题索引](../mobile/docs/README.md) |
| 脚本 | [脚本索引](../scripts/README.md)；运行参数以脚本为准 |

## 运行、架构与数据

| 主题 | 唯一入口及补充材料 |
| --- | --- |
| 后端启动与架构 | [运行配置](backend.md)、[模块边界](backend-architecture.md) |
| Web 运行与部署 | [Web 运行、远程 API 配置与静态部署](remote-backend-connection.md) |
| 接口 | [后端契约](backend-interface.md)（含认证/限流、组织、任务/日历、日志、审核、商城 `/commerce/imports/member-orders`、客户 `/customers`、人事 `/hr`）、[OpenAPI快照](openapi.json)；Controller/运行时SpringDoc为核对来源 |
| 数据库 | [server Flyway结构](database-schema.md)；[数据运行环境说明](data-infrastructure.md)（历史独立 `deploy/postgresql/` 已清理） |
| 初始化与场景 | [年度场景重建](annual-scenario-rebuild.md)；不可当真实业务数据 |
| 云端运维与 IaC | [systemd部署/备份/回滚](cloud-systemd-deployment.md)、[阿里云 Terraform IaC](../infra/terraform/README.md)；旧Compose环境须明确隔离 |
| OSS资源 | [私有文件、静态素材发布、历史迁移、备份归档与回滚](oss-storage.md) |
| 个人事项接口 | [个人每日事项接口与幂等契约](personal-todos-interface.md) |

## AI专题

| 主题 | 入口 |
| --- | --- |
| 办事工作台 | [API](ai-work-assistant-api.md)、[部署/迁移/专项验收](ai-work-assistant-deployment.md)、[需求和未完成项](../openspec/changes/ai-work-assistant/tasks.md) |
| 地图与长期记忆 | [运维](ai-map-operations.md)；产品需求已并入 [产品需求文档第 6 章](../方案.md#6-ai-能力需求ai-办事工作台与-ai-地图长期记忆) |
| 检索实验 | [检索评估](ai-map-retrieval-evaluation.md)、[指标数据](ai-map-retrieval-metrics.json) |
| 四路线实验 | [对照评估](ai-map-four-way-evaluation.md)、[评估数据](ai-map-four-way-evaluation.json)；与检索实验不是同一基准 |

## 验证与历史归档

当前修复批次和历史完整自动化结果统一见 [验证入口](backend-validation.md)。设备性能、TalkBack、合并后安装包签收和人工矩阵仍须按 [产品需求文档第 10 章](../方案.md#10-端到端验收用例总表与发版门槛) 完成，不能用历史通过或源码实现代替。

2026-12-20 批次的已完成功能、合同导入边界、云端补数步骤与演示素材见 [交接文档](handover-2026-12-20.md)。

18 份历史阶段文档（含 2026-10-23 周报、10 月联调验证记录、旧二期方案/旧 CRM 设计、旧真机测试手册与旧补充 OpenAPI YAML）均已归档至私有 OSS `oss://panduola-work/workpanel/repo-archive/docs/` 并保留于 Git 历史中。素材许可证与署名随各素材目录维护，不属于清理对象。
