## Why
二期员工合同需私密归档并可靠提醒到期。Issue #130 修订：员工管理统一入口，只有指定 Web 管理账号可查档案和合同。
## What Changes
- 员工职责与现有岗位关联，在员工管理下维护合同。
- 不再使用 READ/MANAGE；合同附件实时校验指定管理账号。
- 到期提醒仅发送给本公司有效管理账号，事务 outbox 去重。
- 非目标：绩效奖金、联网实名认证、客户业务模型和第三方推送。
## Capabilities
### New Capabilities
- `employee-contracts`: 员工合同档案、授权及到期提醒。
### Modified Capabilities
无。
## Impact
organization、人事Web入口、附件授权及清理、通知outbox；新增前向迁移，不修改历史迁移。客户敏感字段依赖C/E接口，默认拒绝，不宣称已完成CRM联调。
