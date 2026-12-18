# OpenSpec 使用与维护

先读 [核心规则](../AGENTS.md#核心规则最少必要文档与-git-差异依据) 与 [协作流程](development-workflow.md)。**只有实现具体的大功能才新建 change**，且须先确认已有主规格或活动变更不能承载；小修改、配置和文档维护不创建 OpenSpec。不得为调用工具而虚构产品能力。

## 目录职责

- `config.yaml`：共享上下文和写作约束。
- `specs/`：已同步规格；不能单凭规格存在宣称实现完成。
- `changes/<change-id>/`：一个具体大功能的 proposal、design、specs、tasks；修复及后续调整复用该功能范围。
- `changes/archive/`：历史变更；仅在对应交付范围验收、规格同步后归档，不以清理目录为由归档未完成工作。

每个主题保留一个入口。设计写入 design，验收条件写入 specs，进度和未完成项写入 tasks；运行与发布方式链接已有 `docs/` 主题，不再按日期、批次新建 tracking、handoff、deployment、verification 系列。过程证据放 `output/` 或 PR 附件。

## 操作流程

1. 核对产品、代码、现有规格及 Issue，明确范围、权限、边界、优先级和验收。
2. 大功能优先复用已有 change；确需新增时编写 proposal/design/specs/tasks。规格使用 SHALL/MUST、WHEN/THEN，覆盖正常和异常场景。
3. 规划校验后实施，完成批准批次再统一验收。没有实际运行证据的任务保持未勾选，记录限制。
4. 按 Git 实际差异提交和更新 PR；验收、审阅及规格同步完成后才归档。详见 [PR 比较流程](development-workflow.md#pr-的-git-比较基线)。

```powershell
openspec.cmd list
openspec.cmd status --change <已有变更名> --json
openspec.cmd validate --all --strict
# 仅在确需为大功能新建时：
openspec.cmd new change <change-id>
```

安装或版本不匹配时参考仓库技能的 compatibility/generatedBy，核对 CLI 后再操作；Windows 可用 `npm.cmd prefix -g` 定位 `openspec.cmd`，不依赖个人机器路径。

## 范围查找

2026-12-16 冻结批次按[方案 v4.0 顶部索引](../方案.md)进入九个既有专题及双端组件规范。旧 `openspec/specs/` 为已归档基线，未实现前不抢先同步主规格。旧 change 的过程记录与历史里程碑不能覆盖当前专题，尤其是自行注册、管理员全量读取、客户团队审核、线下交付和未签入职。

用 `openspec.cmd list` 查看活动变更及记录中的进度，再读对应 proposal/specs/tasks。不要把目录名、已勾任务数或历史通过数当作当前完成度。按业务进入：

| 主题 | 活动与归档入口 |
| --- | --- |
| 阶段归档（14 个） | `openspec/changes/archive/`（涵一期架构、数据基建、AI 记忆、任务派发幂等、任务置顶与工龄、路由与客户端弹性等完整开发里程碑） |
| v4.0 冻结核心（10 个） | 见 [方案 v4.0 顶部索引](../方案.md)（管理端、客户工作区、会员与宴请、多创始人审核、商城原表、任务标签、员工档案、合同入职、双端组件） |
| 持续演进能力（6 个） | `ai-work-assistant`、`android-essential-push`、`unified-oss-resource-storage`、`calendar-task-drag-quick-create`、`flutter-secure-local-state`、`annual-scenario-dataset` |

旧的小改动 change 暂保留其有效验收和未完成任务，不作为新建先例；后续若并入大功能，必须迁移唯一要求、保留未完成状态、更新引用后再删除，不假称已完成归档。

## 配置维护说明

原 `configure-project-workflow` 配置型变更已并入本指南、[AGENTS.md](../AGENTS.md) 与 `openspec/config.yaml`。历史 26 个已合并或被 v4.0 替代的小粒度/成员周变更已移除以保持清单清晰，原文均留存于 Git 历史。
