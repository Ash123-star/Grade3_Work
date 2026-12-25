## Why

员工和公司事项由指定管理员直接维护，旧工作台将这些操作与业务审批、入职确认混在一起。

## What Changes

统一维护组织、账号和公司事项。直接操作记录原因及脱敏差异；业务审批回到移动端。

范围外：替员工审批、管理员自助提权、以关系维护替代签署件归档。

## Capabilities

- `web-admin-management`：[验收场景](specs/web-admin-management/spec.md)，对应[产品基线 v4.0](../../../方案.md) §3、US-03、US-31。

## Impact

管理入口和历史深链服从 admin-simple-console；员工信息取自统一档案，首页仍读取已发布公司事项。

优先级 P0。Web E、组织 B。本批增量 Issue、Sprint 与执行人待核对关联；历史编号仅用于追溯。需求已冻结，不代表已交付。
