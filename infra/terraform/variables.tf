variable "account_id" {
  description = "阿里云主账号 UID（用于构造 RAM Policy 的 ARN）"
  type        = string
  default     = "1661369865313947"
}

variable "resource_group_id" {
  description = "阿里云默认资源组 ID"
  type        = string
  default     = "rg-acfm2cqglkiz5gy"
}

variable "beijing_region" {
  description = "北京地域（承载 OSS 与生产轻量应用服务器 SWAS）"
  type        = string
  default     = "cn-beijing"
}

variable "hangzhou_region" {
  description = "杭州地域（承载 VPC、交换机、安全组与 ECS）"
  type        = string
  default     = "cn-hangzhou"
}

variable "oss_bucket_name" {
  description = "项目私有 OSS Bucket 名称"
  type        = string
  default     = "panduola-work"
}

variable "domain_name" {
  description = "AliDNS 托管主域名"
  type        = string
  default     = "panduolawork.asia"
}

variable "www_record_ip" {
  description = "www A 记录指向的生产服务器公网 IP（北京轻量应用服务器）"
  type        = string
  default     = "39.96.84.51"
}

variable "expand_oss_policy_to_workpanel_prefix" {
  description = "将 workpanel-oss-server 的自定义策略覆盖 workpanel/* 与 attachments/*（与运行时 OSS_PREFIX=workpanel 对齐）"
  type        = bool
  default     = true
}

variable "swas_instance_name" {
  description = "北京轻量应用服务器名称"
  type        = string
  default     = "Ubuntu-sjzc"
}

variable "swas_plan_id" {
  description = "北京轻量应用服务器套餐 ID（2C4G 50G ESSD 200M）"
  type        = string
  default     = "swas.s.c2m4s50b1.linux"
}

variable "swas_image_id" {
  description = "北京轻量应用服务器镜像 ID（Ubuntu 24.04）"
  type        = string
  default     = "3e8eea0c00a04ff0b34a3ad8f1df455a"
}

variable "ecs_instance_name" {
  description = "杭州 ECS 实例名称"
  type        = string
  default     = "launch-advisor-20261026"
}

variable "ecs_instance_type" {
  description = "杭州 ECS 实例规格（2C2G）"
  type        = string
  default     = "ecs.e-c1m1.large"
}

variable "ecs_image_id" {
  description = "杭州 ECS 系统镜像 ID（Alibaba Cloud Linux 3）"
  type        = string
  default     = "aliyun_3_x64_20G_alibase_20260828.vhd"
}
