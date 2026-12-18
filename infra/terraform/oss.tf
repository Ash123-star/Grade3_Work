# 北京私有 OSS 存储桶（承载业务附件 workpanel/business/、静态发布 workpanel/static/、
# 运行时源资产 workpanel/asset-sources/、备份 workpanel/backups/、发布制品 workpanel/releases/ 及文档归档 workpanel/repo-archive/）

resource "alicloud_oss_bucket" "workpanel" {
  bucket            = var.oss_bucket_name
  storage_class     = "Standard"
  redundancy_type   = "ZRS"
  resource_group_id = var.resource_group_id

  # 清理 7 天未完成的分片上传，防止孤儿碎片持续计费
  lifecycle_rule {
    id      = "abort-incomplete-multipart-uploads"
    prefix  = "workpanel/"
    enabled = true
    abort_multipart_upload {
      days = 7
    }
  }

  # 开启版本控制后，历史非当前版本保留 90 天防误删/误覆盖，到期自动清理
  lifecycle_rule {
    id      = "expire-noncurrent-versions"
    prefix  = "workpanel/"
    enabled = true
    noncurrent_version_expiration {
      days = 90
    }
  }

  # 数据库备份与遗忘账本：30 天转低频访问（IA），180 天后到期
  lifecycle_rule {
    id      = "archive-and-expire-db-backups"
    prefix  = "workpanel/backups/"
    enabled = true
    transitions {
      days          = 30
      storage_class = "IA"
    }
    expiration {
      days = 180
    }
  }

  lifecycle {
    prevent_destroy = true
    ignore_changes = [
      versioning,
    ]
  }
}

resource "alicloud_oss_bucket_acl" "workpanel" {
  bucket = alicloud_oss_bucket.workpanel.bucket
  acl    = "private"
}

resource "alicloud_oss_bucket_public_access_block" "workpanel" {
  bucket              = alicloud_oss_bucket.workpanel.bucket
  block_public_access = true
}

resource "alicloud_oss_bucket_versioning" "workpanel" {
  bucket = alicloud_oss_bucket.workpanel.bucket
  status = "Enabled"
}
