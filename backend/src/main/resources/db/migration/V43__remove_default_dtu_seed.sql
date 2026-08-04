-- 清理 V3 写入的演示 DTU。仅匹配从未完成 REGISTER 的完整内置种子特征，避免删除真实 DTU-001。
delete from dtu_controllers
where code = 'DTU-001'
  and name = '默认 DTU 控制器'
  and serial_no = 'DTU-DEMO-001'
  and ip_address = '192.168.1.200'
  and firmware_version = '1.0.0'
  and last_register_at is null
  and archived = true
  and record_source = 'ARCHIVED';
