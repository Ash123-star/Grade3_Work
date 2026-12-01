# 北京私有 OSS 存储桶（承载业务附件 workpanel/business/、静态发布 workpanel/static/、
# 运行时源资产 workpanel/asset-sources/ 及文档归档 workpanel/repo-archive/）

resource "alicloud_oss_bucket" "workpanel" {
  bucket            = var.oss_bucket_name
  storage_class     = "Standard"
  redundancy_type   = "ZRS"
  resource_group_id = var.resource_group_id

  lifecycle {
    prevent_destroy = true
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
