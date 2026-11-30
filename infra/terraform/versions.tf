terraform {
  required_version = ">= 1.5.0"

  required_providers {
    alicloud = {
      source  = "aliyun/alicloud"
      version = "~> 1.230"
    }
  }

  # 如需启用 OSS 远端状态存储（团队协作或 CI/CD），取消下方注释后执行：
  #   terraform init -migrate-state
  # 认证同样复用环境变量 ALICLOUD_ACCESS_KEY 与 ALICLOUD_SECRET_KEY，请勿将密钥写入本文件。
  #
  # backend "oss" {
  #   bucket  = "panduola-work"
  #   prefix  = "workpanel/terraform/state"
  #   key     = "terraform.tfstate"
  #   region  = "cn-beijing"
  #   encrypt = true
  # }
}
