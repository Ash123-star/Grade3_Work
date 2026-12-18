# 移动端文档索引

先读 [产品基线](../../方案.md)、[核心规则](../../AGENTS.md)、[运行说明](../README.md)。这里只索引客户端专题，全仓范围见 [总索引](../../docs/README.md)。文档优先原位维护，小修改不新建 OpenSpec 或会话交接。

## 现行设计与接入

| 主题 | 入口 |
| --- | --- |
| 产品需求与验收总基准 | [统一产品需求文档](../../方案.md)（整合全部一期/二期移动端布局、首页每日事项、7 列任务表、人员树、月历五行折叠、CRM 逐条目权限与端到端验收用例） |
| 视觉与素材 | [团团设计系统](tuantuan-ui-design-system.md)、[品牌开屏/图标](brand-splash-design.md) |
| HTTP 与权限 | [接入原则](API_CONTRACT.md)、[页面请求矩阵](api-surface-coverage.md)、[后端契约](../../docs/backend-interface.md)、[OpenAPI 快照](../../docs/openapi.json) |
| 当前验证 | [统一验证入口](../../docs/backend-validation.md)；不外推到未验设备或供应商 |
| 活动需求 | [OpenSpec](../../openspec/changes/) 中相关大功能的 design/specs/tasks |

源码和实际接口优先用于核对实现，设计存在、Mock/夹具通过或截图不能证明真实链路。新日志/截图放忽略的 `output/` 或 PR 附件，不按批次增加另一套验证报告。
