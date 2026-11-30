# AliDNS 域名解析配置

resource "alicloud_alidns_domain" "main" {
  domain_name       = var.domain_name
  resource_group_id = var.resource_group_id

  lifecycle {
    prevent_destroy = true
  }
}

resource "alicloud_alidns_record" "www" {
  domain_name = alicloud_alidns_domain.main.domain_name
  rr          = "www"
  type        = "A"
  value       = var.www_record_ip
  ttl         = 600
  line        = "default"
  status      = "ENABLE"
}
