# 移动端文档索引

先读 [产品基线](../../方案.md)、[核心规则](../../AGENTS.md)、[运行说明](../README.md)。这里只索引客户端专题，全仓范围见 [总索引](../../docs/README.md)。文档优先原位维护，小修改不新建OpenSpec或会话交接。

## 现行设计与接入

| 主题 | 入口 |
| --- | --- |
| 产品需求与验收总基准 | [统一产品需求文档](../../方案.md)（整合全部一期/二期移动端布局、首页每日事项、7 列任务表、人员树、月历五行折叠、CRM 逐条目权限与端到端验收用例） |
| 视觉与素材 | [团团设计系统](tuantuan-ui-design-system.md)、[品牌开屏/图标](brand-splash-design.md) |
| 交互原型参考 | [奶油黄工作台](../prototypes/sunshine-workspace.html)、[二期客户手帐原型](../prototypes/crm-customer-workspace.html) |
| HTTP与权限 | [接入原则](API_CONTRACT.md)、[页面请求矩阵](api-surface-coverage.md)、[接口状态/待验收](../../docs/backend-interface-gaps.md) |
| 当前验证 | [统一验证入口](../../docs/backend-validation.md)；不外推到未验设备或供应商 |
| 活动需求 | [OpenSpec](../../openspec/changes/)中相关大功能的design/specs/tasks；旧小变更不作为新建先例 |

## 历史验收与限制

| 主题 | 记录及适用边界 |
| --- | --- |
| 草稿加密/身份恢复 | [本地状态验收](secure-local-state-verification.md)；真实设备Keystore、跨端等依记录限制核对 |
| Windows依赖 | [启动修复](windows-startup-repair-verification.md)；保留Android Studio实际启动待验项，操作命令在移动端README |
| 旧日历发布历史 | [月历发布与回滚历史](../../docs/calendar-task-drag-release.md)；已由 [产品需求文档 5.3 节](../../方案.md#53-公司页与日周月任务月历) 的五行折叠要求覆盖，不继承旧布局通过结论 |

源码和实际接口优先用于核对实现，设计存在、Mock/夹具通过或截图不能证明真实链路。新日志/截图放忽略的`output/`或PR附件，现有必要证据保留其提交和环境限制，不按批次增加另一套验证报告。

奶油黄主题的当前设计与验收范围统一维护在[设计基线](tuantuan-ui-design-system.md)，可直接打开[交互原型](../prototypes/sunshine-workspace.html)。
