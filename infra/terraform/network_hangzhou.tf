# 杭州地域 VPC、交换机与安全组配置

resource "alicloud_vpc" "hangzhou_default" {
  provider          = alicloud.hangzhou
  cidr_block        = "172.16.0.0/12"
  description       = "System created default VPC."
  resource_group_id = var.resource_group_id

  lifecycle {
    prevent_destroy = true
  }
}

resource "alicloud_vswitch" "hangzhou_b" {
  provider    = alicloud.hangzhou
  vpc_id      = alicloud_vpc.hangzhou_default.id
  cidr_block  = "172.27.64.0/20"
  zone_id     = "cn-hangzhou-b"
  description = "System created default virtual switch."

  lifecycle {
    prevent_destroy = true
  }
}

resource "alicloud_security_group" "hangzhou_default" {
  provider            = alicloud.hangzhou
  vpc_id              = alicloud_vpc.hangzhou_default.id
  security_group_name = "sg-bp1f55e51icmypju8fjz"
  description         = "System created security group."
  inner_access_policy = "Accept"

  lifecycle {
    prevent_destroy = true
  }
}

resource "alicloud_security_group_rule" "hangzhou_ingress_ssh" {
  provider          = alicloud.hangzhou
  type              = "ingress"
  ip_protocol       = "tcp"
  nic_type          = "intranet"
  policy            = "accept"
  port_range        = "22/22"
  priority          = 100
  security_group_id = alicloud_security_group.hangzhou_default.id
  cidr_ip           = "0.0.0.0/0"
  description       = "System created rule."
}

resource "alicloud_security_group_rule" "hangzhou_ingress_http" {
  provider          = alicloud.hangzhou
  type              = "ingress"
  ip_protocol       = "tcp"
  nic_type          = "intranet"
  policy            = "accept"
  port_range        = "80/80"
  priority          = 100
  security_group_id = alicloud_security_group.hangzhou_default.id
  cidr_ip           = "0.0.0.0/0"
  description       = "System created rule."
}

resource "alicloud_security_group_rule" "hangzhou_ingress_https" {
  provider          = alicloud.hangzhou
  type              = "ingress"
  ip_protocol       = "tcp"
  nic_type          = "intranet"
  policy            = "accept"
  port_range        = "443/443"
  priority          = 100
  security_group_id = alicloud_security_group.hangzhou_default.id
  cidr_ip           = "0.0.0.0/0"
  description       = "System created rule."
}

resource "alicloud_security_group_rule" "hangzhou_ingress_rdp" {
  provider          = alicloud.hangzhou
  type              = "ingress"
  ip_protocol       = "tcp"
  nic_type          = "intranet"
  policy            = "accept"
  port_range        = "3389/3389"
  priority          = 100
  security_group_id = alicloud_security_group.hangzhou_default.id
  cidr_ip           = "0.0.0.0/0"
  description       = "System created rule."
}

resource "alicloud_security_group_rule" "hangzhou_ingress_icmp" {
  provider          = alicloud.hangzhou
  type              = "ingress"
  ip_protocol       = "icmp"
  nic_type          = "intranet"
  policy            = "accept"
  port_range        = "-1/-1"
  priority          = 100
  security_group_id = alicloud_security_group.hangzhou_default.id
  cidr_ip           = "0.0.0.0/0"
  description       = "System created rule."
}
