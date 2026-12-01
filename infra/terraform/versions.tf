terraform {
  required_version = ">= 1.5.0"

  required_providers {
    alicloud = {
      source  = "aliyun/alicloud"
      version = "~> 1.230"
    }
  }

  # OSS 远端状态存储（供团队协作与 GitHub Actions CI/CD 共享状态，已开启服务端加密）。
  # 认证复用环境变量 ALICLOUD_ACCESS_KEY 与 ALICLOUD_SECRET_KEY，不将密钥写入本文件。
  backend "oss" {
    bucket  = "panduola-work"
    prefix  = "workpanel/terraform/state"
    key     = "terraform.tfstate"
    region  = "cn-beijing"
    encrypt = true
  }
}
