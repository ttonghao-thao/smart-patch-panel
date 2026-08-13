# SPP 运维与 SNMP MAC 扫描

## 页面边界

【运维闭环】下的【SPP 运维】包含交换机运维、SNMP MAC 扫描、MAC 监控和 VCT 检测。运维健康不再作为产品页面或菜单入口；交换机运维按当前交换机同时展示端口状态表和 MAC 地址表。原核心闭环和底层高级台账不再作为产品页面；统一设备、端口和关系分别由设备管理、端口管理及机柜规划承接。

## SNMP MAC 扫描

- 运维人员输入起始和结束 IPv4，区间包含两个端点。
- 后端只从【设备管理】选择状态为 `ACTIVE`、类型为 `SWITCH`、IP 位于区间内，并明确配置 SNMP `v1/v2c` 和团体字的交换机。
- 系统不 Ping/ARP 枚举整个网段，不读取独立 SNMP Profile 的默认值，也不会为未配置设备或不存在 IP 创建扫描结果。
- 创建任务后由独立线程池顺序采集已筛选交换机。页面每 2 秒读取任务状态，展示目标、成功、失败和 MAC 数量。
- 交换机无 SNMP 响应时只计任务失败，不创建结果行；成功响应但 MAC 表为空时交换机计成功，结果数为 0。
- MAC 结果记录设备编号、交换机、管理 IP、ifIndex、端口、MAC、VLAN、SNMP 版本、采集时间和任务来源，同时进入 `nms_mac_snapshots` 供 MAC 监控使用。

## 权限

- 已登录账号可查看任务和结果。
- `SUPER_ADMIN/ADMIN/OPERATOR` 可启动扫描；前端按钮和 `POST /api/scan-jobs` 后端权限同时校验。
- 扫描是否成功以任务最终状态和持久化结果为准，不以按钮点击或任务创建成功代替。

## 保留的数据闭环

- 交换机运维与周期采集继续复用 `NmsSnmpPollingService` 和统一 Collector。
- 规划链路仍由配线架 RFID 与绑定交换机端口 SNMP 联合核验；扫描不会制造精确实际链路，也不会替代 `planned_link_verifications`。
- 楼栋管理继续维护楼层底图与信息点定位，快速查询会携带 `floorId + pointId` 打开楼栋管理并定位信息点。

## 相关记录

- [P2 菜单清理与真实 SNMP MAC 扫描](../changes/2026-08-13-p2-cleanup-real-snmp-mac-scan.md)
- [ADR-019](../decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md)
