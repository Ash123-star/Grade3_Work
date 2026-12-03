# 北京生产轻量应用服务器（SWAS）及防火墙规则（承载 www.panduolawork.asia）

resource "alicloud_simple_application_server_instance" "production" {
  instance_name = var.swas_instance_name
  plan_id       = var.swas_plan_id
  image_id      = var.swas_image_id
  payment_type  = "Subscription"
  period        = 1
  status        = "Running"

  lifecycle {
    prevent_destroy = true
    ignore_changes = [
      period,
      password,
      auto_renew,
      auto_renew_period,
    ]
  }
}

resource "alicloud_simple_application_server_firewall_rule" "tcp_80" {
  instance_id   = alicloud_simple_application_server_instance.production.id
  rule_protocol = "Tcp"
  port          = "80"
}

resource "alicloud_simple_application_server_firewall_rule" "tcp_443" {
  instance_id   = alicloud_simple_application_server_instance.production.id
  rule_protocol = "Tcp"
  port          = "443"
}

resource "alicloud_simple_application_server_firewall_rule" "tcp_22" {
  instance_id   = alicloud_simple_application_server_instance.production.id
  rule_protocol = "Tcp"
  port          = "22"
}

# 注：线上 SWAS 另有一条系统默认 ICMP 放行规则（RuleId: 131bb2775624414194d3ca7cb4fc51fc），
# alicloud provider 当前仅支持 Tcp / Udp / TcpAndUdp，故该默认 ICMP 规则由控制台托管。
