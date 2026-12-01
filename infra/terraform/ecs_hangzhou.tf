# 杭州地域 ECS 实例（2C2G Alibaba Cloud Linux 3，40G cloud_essd_entry）

resource "alicloud_instance" "hangzhou_ecs" {
  provider                   = alicloud.hangzhou
  instance_name              = var.ecs_instance_name
  host_name                  = "iZbp1et31v0kxalh8toh2dZ"
  availability_zone          = "cn-hangzhou-b"
  instance_type              = var.ecs_instance_type
  image_id                   = var.ecs_image_id
  system_disk_category       = "cloud_essd_entry"
  system_disk_size           = 40
  instance_charge_type       = "PrePaid"
  internet_charge_type       = "PayByTraffic"
  internet_max_bandwidth_out = 1
  vswitch_id                 = alicloud_vswitch.hangzhou_b.id
  security_groups            = [alicloud_security_group.hangzhou_default.id]
  private_ip                 = "172.27.70.87"
  status                     = "Running"

  lifecycle {
    prevent_destroy = true
    ignore_changes = [
      period,
      period_unit,
      password,
      key_name,
      auto_renew_period,
      renewal_status,
      allocate_public_ip,
      resource_group_id,
      dry_run,
      force_delete,
      include_data_disks,
    ]
  }
}
