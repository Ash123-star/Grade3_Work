output "oss_bucket" {
  description = "私有 OSS 存储桶与访问端点"
  value = {
    bucket            = alicloud_oss_bucket.workpanel.bucket
    extranet_endpoint = alicloud_oss_bucket.workpanel.extranet_endpoint
    intranet_endpoint = alicloud_oss_bucket.workpanel.intranet_endpoint
    prefixes = {
      business      = "workpanel/business/"
      static        = "workpanel/static/"
      asset_sources = "workpanel/asset-sources/"
      repo_archive  = "workpanel/repo-archive/"
    }
  }
}

output "beijing_swas" {
  description = "北京生产轻量应用服务器信息"
  value = {
    instance_id   = alicloud_simple_application_server_instance.production.id
    instance_name = alicloud_simple_application_server_instance.production.instance_name
    plan_id       = alicloud_simple_application_server_instance.production.plan_id
    public_ip     = var.www_record_ip
  }
}

output "hangzhou_ecs" {
  description = "杭州 ECS 及网络资源 ID"
  value = {
    vpc_id            = alicloud_vpc.hangzhou_default.id
    vswitch_id        = alicloud_vswitch.hangzhou_b.id
    security_group_id = alicloud_security_group.hangzhou_default.id
    instance_id       = alicloud_instance.hangzhou_ecs.id
    private_ip        = alicloud_instance.hangzhou_ecs.private_ip
    public_ip         = alicloud_instance.hangzhou_ecs.public_ip
  }
}

output "dns_www" {
  description = "主站域名与解析记录"
  value = {
    fqdn      = "${alicloud_alidns_record.www.rr}.${alicloud_alidns_record.www.domain_name}"
    record_id = alicloud_alidns_record.www.id
    value     = alicloud_alidns_record.www.value
  }
}

output "ram_oss_user" {
  description = "后端 OSS RAM 用户与策略名"
  value = {
    user_name   = alicloud_ram_user.oss_server.name
    policy_name = alicloud_ram_policy.workpanel_attachments.policy_name
  }
}
