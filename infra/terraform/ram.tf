# RAM 访问控制：Java 后端 OSS 专用子账号与最小权限自定义策略

resource "alicloud_ram_user" "oss_server" {
  name         = "workpanel-oss-server"
  display_name = "Java backend private attachment storage"

  lifecycle {
    prevent_destroy = true
  }
}

locals {
  oss_policy_resources = var.expand_oss_policy_to_workpanel_prefix ? [
    "acs:oss:*:${var.account_id}:${var.oss_bucket_name}/attachments/*",
    "acs:oss:*:${var.account_id}:${var.oss_bucket_name}/workpanel/*",
    ] : [
    "acs:oss:*:${var.account_id}:${var.oss_bucket_name}/attachments/*",
  ]
}

resource "alicloud_ram_policy" "workpanel_attachments" {
  policy_name = "WorkpanelAttachmentsOnly"
  description = "Only private attachment objects for the Java backend"

  policy_document = jsonencode({
    Version = "1"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "oss:PutObject",
          "oss:GetObject",
          "oss:DeleteObject",
        ]
        Resource = local.oss_policy_resources
      }
    ]
  })
}

resource "alicloud_ram_user_policy_attachment" "oss_server" {
  policy_name = alicloud_ram_policy.workpanel_attachments.policy_name
  policy_type = "Custom"
  user_name   = alicloud_ram_user.oss_server.name
}
