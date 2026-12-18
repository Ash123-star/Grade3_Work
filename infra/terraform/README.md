# 阿里云云资源 Terraform 维护指南

本目录维护当前阿里云账号下全部可纳管的业务云资源，通过 `imports.tf` 支持无损接管现有线上实例而不触发重建。

## 已纳管资源清单

| 地域 | 文件 | 资源 | 线上实例 / 标识 |
| --- | --- | --- | --- |
| `cn-beijing` | `oss.tf` | OSS Bucket、Private ACL、PublicAccessBlock | `panduola-work`（Standard / ZRS / 私有） |
| `cn-beijing` | `swas.tf` | 轻量应用服务器（SWAS）+ 4 条防火墙规则 | `Ubuntu-sjzc`（`39.96.84.51`，TCP 22/80/443, ICMP） |
| `cn-hangzhou` | `network_hangzhou.tf` | VPC、VSwitch、安全组 + 5 条入站规则 | `vpc-bp1mr4q0w1yp1soghs9jv` / `vsw-bp1qs72fazamx0rzobqs1` / `sg-bp1f55e51icmypju8fjz` |
| `cn-hangzhou` | `ecs_hangzhou.tf` | ECS 实例（2C2G, 40G ESSD Entry） | `launch-advisor-20261026`（`121.41.196.252`） |
| `global` | `dns.tf` | AliDNS 域名与 A 记录 | `panduolawork.asia` / `www -> 39.96.84.51` |
| `global` | `ram.tf` | RAM 用户、自定义策略与授权绑定 | `workpanel-oss-server` / `WorkpanelAttachmentsOnly` |

> **说明**：以下托管/系统自动创建资源无对应 Terraform 写资源或由平台自动维护，已盘点留档：
> - 域名注册商订单：`panduolawork.asia`（订单号 `S20268B13F373213`）
> - 移动推送 EMAS 应用：`潘多拉工作台`（`AppKey: 335763065`）
> - 阿里云默认资源组（`rg-acfm2cqglkiz5gy`）、百炼默认空间（`llm-96ld7tdmibh3dz66`）及 3 个系统服务关联角色（`AliyunServiceRoleForDNS`、`AliyunServiceRoleForSwas`、`AliyunServiceRoleForResourceMetaCenter`）。
> - `WorkpanelAttachmentsOnly` 策略默认放行 `panduola-work/workpanel/*` 与 `panduola-work/attachments/*`（含按前缀受限的 `oss:ListObjects`），显式拒绝业务账号读写和删除 `workpanel/terraform/*` 下的对象。配置声明私有读写、公共访问阻止、版本控制（非当前版本保留 90 天）及分片/备份生命周期规则；实际生效情况须由运维审核计划并应用后确认。

## 使用方法（不落盘密钥）

```powershell
# 1. 仅在当前进程内存中注入凭据（不写入代码或仓库）
$row = Import-Csv '<你的本地凭据路径>\aliyun-access-key.csv' | Select-Object -First 1
$env:ALICLOUD_ACCESS_KEY = $row.'AccessKey ID'.Trim()
$env:ALICLOUD_SECRET_KEY = $row.'AccessKey Secret'.Trim()

# 2. 初始化、格式化与校验
cd infra/terraform
terraform init
terraform validate

# 3. 预览无损导入计划（确认 0 destroy，仅 import / 无破坏性变更）
terraform plan

# 4. 确认无误后执行接管（仅将现有资源写入 state）
# terraform apply
```

> 状态文件 `*.tfstate*`、`.terraform/` 和 `terraform.tfvars` 均已在仓库 `.gitignore` 中忽略；`versions.tf` 已启用 OSS Remote Backend 托管共享状态（`panduola-work/workpanel/terraform/state/terraform.tfstate`）。
