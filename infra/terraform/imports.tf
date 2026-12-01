# Terraform 1.5+ 原生导入块：无损纳管阿里云现有全部生产资源，不触发重建。
# 首次接管执行：
#   terraform init
#   terraform plan   # 核对全量为 import、0 destroy
#   terraform apply  # 写入状态文件后，可保留或按需移除本文件中的 import 块

import {
  to = alicloud_oss_bucket.workpanel
  id = "panduola-work"
}

import {
  to = alicloud_oss_bucket_acl.workpanel
  id = "panduola-work"
}

import {
  to = alicloud_oss_bucket_public_access_block.workpanel
  id = "panduola-work"
}

import {
  to = alicloud_simple_application_server_instance.production
  id = "057cb8deecea496cb3cb3b81ba395767"
}

import {
  to = alicloud_simple_application_server_firewall_rule.tcp_80
  id = "057cb8deecea496cb3cb3b81ba395767:f1ab2e3d4cb94f518b5df6e27bc54111"
}

import {
  to = alicloud_simple_application_server_firewall_rule.tcp_443
  id = "057cb8deecea496cb3cb3b81ba395767:06dce6e72a064baea6d73a594499c84f"
}

import {
  to = alicloud_simple_application_server_firewall_rule.tcp_22
  id = "057cb8deecea496cb3cb3b81ba395767:3849ed3d59344f8abbdcc4dea29e4541"
}

import {
  to = alicloud_vpc.hangzhou_default
  id = "vpc-bp1mr4q0w1yp1soghs9jv"
}

import {
  to = alicloud_vswitch.hangzhou_b
  id = "vsw-bp1qs72fazamx0rzobqs1"
}

import {
  to = alicloud_security_group.hangzhou_default
  id = "sg-bp1f55e51icmypju8fjz"
}

import {
  to = alicloud_security_group_rule.hangzhou_ingress_ssh
  id = "sg-bp1f55e51icmypju8fjz:ingress:tcp:22/22:intranet:0.0.0.0/0:accept:100"
}

import {
  to = alicloud_security_group_rule.hangzhou_ingress_http
  id = "sg-bp1f55e51icmypju8fjz:ingress:tcp:80/80:intranet:0.0.0.0/0:accept:100"
}

import {
  to = alicloud_security_group_rule.hangzhou_ingress_https
  id = "sg-bp1f55e51icmypju8fjz:ingress:tcp:443/443:intranet:0.0.0.0/0:accept:100"
}

import {
  to = alicloud_security_group_rule.hangzhou_ingress_rdp
  id = "sg-bp1f55e51icmypju8fjz:ingress:tcp:3389/3389:intranet:0.0.0.0/0:accept:100"
}

import {
  to = alicloud_security_group_rule.hangzhou_ingress_icmp
  id = "sg-bp1f55e51icmypju8fjz:ingress:icmp:-1/-1:intranet:0.0.0.0/0:accept:100"
}

import {
  to = alicloud_instance.hangzhou_ecs
  id = "i-bp1et31v0kxalh8toh2d"
}

import {
  to = alicloud_alidns_domain.main
  id = "panduolawork.asia"
}

import {
  to = alicloud_alidns_record.www
  id = "2114600994960414720"
}

import {
  to = alicloud_ram_user.oss_server
  id = "201254794299633361"
}

import {
  to = alicloud_ram_policy.workpanel_attachments
  id = "WorkpanelAttachmentsOnly"
}

import {
  to = alicloud_ram_user_policy_attachment.oss_server
  id = "user:WorkpanelAttachmentsOnly:Custom:workpanel-oss-server"
}
