# 认证统一使用环境变量 ALICLOUD_ACCESS_KEY / ALICLOUD_SECRET_KEY（或 ALICLOUD_SECURITY_TOKEN），
# 禁止在任何 .tf / .tfvars 文件中写入密钥。

# 默认 Provider：北京（OSS、轻量应用服务器）
provider "alicloud" {
  region = var.beijing_region
}

# 杭州：VPC、交换机、安全组、ECS
provider "alicloud" {
  alias  = "hangzhou"
  region = var.hangzhou_region
}
