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
  description = "Least-privilege private OSS access for the Java backend and OSS tooling"

  policy_document = jsonencode({
    Version = "1"
    Statement = concat(
      [
        {
          Effect = "Allow"
          Action = [
            "oss:PutObject",
            "oss:GetObject",
            "oss:DeleteObject",
          ]
          Resource = local.oss_policy_resources
        },
        {
          # 业务和发布工具不得读写同桶的 Terraform 远程状态。
          Effect   = "Deny"
          Action   = ["oss:GetObject", "oss:PutObject", "oss:DeleteObject"]
          Resource = ["acs:oss:*:${var.account_id}:${var.oss_bucket_name}/workpanel/terraform/*"]
        }
      ],
      var.expand_oss_policy_to_workpanel_prefix ? [
        {
          Effect = "Allow"
          Action = [
            "oss:ListObjects",
          ]
          Resource = [
            "acs:oss:*:${var.account_id}:${var.oss_bucket_name}",
          ]
          Condition = {
            StringLike = {
              "oss:Prefix" = [
                "workpanel/*",
                "attachments/*",
              ]
            }
          }
        }
      ] : []
    )
  })
}

resource "alicloud_ram_user_policy_attachment" "oss_server" {
  policy_name = alicloud_ram_policy.workpanel_attachments.policy_name
  policy_type = "Custom"
  user_name   = alicloud_ram_user.oss_server.name
}

# GitHub Actions 专用最小权限只读 RAM 账号：仅用于 CI 执行 terraform plan 及读写 OSS Terraform State。
resource "alicloud_ram_user" "terraform_ci_readonly" {
  name         = "workpanel-terraform-ci-readonly"
  display_name = "GitHub Actions read-only Terraform plan and state"
}

resource "alicloud_ram_policy" "terraform_state_only" {
  policy_name = "WorkpanelTerraformStateOnly"
  description = "Read/write only the Terraform remote state prefix in panduola-work OSS bucket"

  policy_document = jsonencode({
    Version = "1"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "oss:GetObject",
          "oss:PutObject",
          "oss:DeleteObject",
        ]
        Resource = [
          "acs:oss:*:${var.account_id}:${var.oss_bucket_name}/workpanel/terraform/state/*",
        ]
      },
      {
        Effect = "Allow"
        Action = [
          "oss:ListObjects",
          "oss:GetBucketInfo",
        ]
        Resource = [
          "acs:oss:*:${var.account_id}:${var.oss_bucket_name}",
        ]
      }
    ]
  })
}

resource "alicloud_ram_user_policy_attachment" "terraform_ci_readonly_system" {
  policy_name = "ReadOnlyAccess"
  policy_type = "System"
  user_name   = alicloud_ram_user.terraform_ci_readonly.name
}

resource "alicloud_ram_user_policy_attachment" "terraform_ci_state_only" {
  policy_name = alicloud_ram_policy.terraform_state_only.policy_name
  policy_type = "Custom"
  user_name   = alicloud_ram_user.terraform_ci_readonly.name
}
