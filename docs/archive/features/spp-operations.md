# SPP 运维与 SNMP MAC 扫描

## 页面边界

【运维闭环】下的【SPP 运维】包含交换机运维、SNMP MAC 扫描、MAC 监控和 VCT 检测。运维健康不再作为产品页面或菜单入口；交换机运维按当前交换机同时展示端口状态表和 MAC 地址表。原核心闭环和底层高级台账不再作为产品页面；统一设备、端口和关系分别由设备管理、端口管理及机柜规划承接。

交换机运维以实例 `ports` 展示配置端口，并分别统计SNMP已采集接口、已唯一绑定端口和未匹配接口。交换机离线时配置端口仍可见，管理/运行状态为未知；采集接口数不得命名为面板端口总数。SNMP绑定读取 `ifType`，不再使用 `ifIndex=端口号`，逻辑接口、堆叠重复编号和未知命名保持未绑定。

## SNMP MAC 扫描

- 运维人员输入起始和结束 IPv4，区间包含两个端点。
- 后端只从【设备管理】选择状态为 `ACTIVE`、类型为 `SWITCH`、IP 位于区间内，并明确配置 SNMP `v1/v2c` 和团体字的交换机。
- 系统不 Ping/ARP 枚举整个网段，不读取独立 SNMP Profile 的默认值，也不会为未配置设备或不存在 IP 创建扫描结果。
- 创建任务后由独立线程池顺序采集已筛选交换机。页面每 2 秒读取任务状态，展示目标、成功、失败和 MAC 数量。
- 交换机无 SNMP 响应时只计任务失败，不创建结果行；成功响应但 MAC 表为空时交换机计成功，结果数为 0。
- MAC 结果记录设备编号、交换机、管理 IP、ifIndex、端口、MAC、VLAN、SNMP 版本、采集时间和任务来源，同时进入 `nms_mac_snapshots` 供 MAC 监控使用。

## MAC 监控

- MAC 监控只把最近 30 分钟的真实 `nms_mac_snapshots` 作为当前观测，不把扫描按钮成功或旧快照直接当作活跃状态。
- 新分析以启用的 `planned_port_links` 为端口基线，并读取 `info_point_profiles.mac_address` 作为信息点登记 MAC；不会自动用一次 SNMP 结果覆盖人工登记基线。
- 分析记录 `MAC_NEW`、`MAC_CHANGE`、`MAC_MOVED`、`MAC_DRIFT`、`MAC_FLAPPING`、`MAC_OVER_LIMIT` 和 `MAC_LOST`，事件详情保存规划链路、信息点、期望 MAC、观测时间或端口集合等证据。
- `MAC_MOVED` 表示登记 MAC 出现在其规划基线之外的交换机端口；`MAC_DRIFT` 表示同一 MAC 在观测窗口同时出现在多个端口；`MAC_FLAPPING` 需要 5 分钟内至少 5 次观测且涉及多个端口。
- `MAC_OVER_LIMIT` 使用当前交换机端口的活动策略，未配置策略的规划接入口默认上限为 1；上联、未规划端口不凭默认值生成超限事件。
- MAC策略关联稳定的实例 `ports.id`，交换机离线或尚未采集时仍可配置；只有唯一绑定后的SNMP观测才参与MAC分析。
- 仅在交换机在线且最近轮询新鲜时生成 `MAC_LOST`，避免交换机离线或采集失败造成批量误报。条件消失后事件自动标记 `RECOVERED`，运维人员也可将未关闭事件手工关闭。
- 看板的“漂移类事件”汇总未关闭的 `MAC_DRIFT`、`MAC_MOVED`、`MAC_FLAPPING`；同时显示监控交换机在线数/配置数、基线端口数、最近快照时间和最近分析时间。基线端口按已生效规划链路及信息点登记 MAC 统计，交换机离线或尚未完成 SNMP 绑定时仍保留该配置事实；只有 MAC 观测和事件分析依赖有效接口绑定。六项汇总使用独立状态卡片展示：宽屏六列，中屏三列，小屏两列或单列；标题、数值和左侧状态色保持一致层级。`活跃 MAC=0` 只说明近 30 分钟没有观测到 MAC，不能单独证明现场没有终端或网络正常。

## VCT CLI/SSH 检测

- VCT 页面按交换机展示全部实例配置端口；只有已采集、唯一绑定、确认为物理电口且有真实CLI接口名的端口可执行，其他端口显示不可用原因。检测不生成固定模拟结果。
- 首批支持 Huawei VRP、H3C Comware、Cisco IOS 三种固定适配器。Backend 只把经过严格字符校验的接口名填入内置命令，不接受页面自定义命令。
- 每台交换机独立保存 CLI 适配器、SSH 端口、用户、加密密码、SHA-256 主机指纹和超时。密码使用部署环境密钥 AES-256-GCM 加密；查询接口只返回“已配置”状态。
- SSH 账号必须直接具备厂商 VCT/TDR 命令所需的管理权限；系统不自动进入 `enable` 或使用第二套特权密码。
- 主机指纹探测只帮助管理员取得候选值，必须通过交换机控制台或现场资料独立核对后保存。每次 SSH 连接都固定校验该指纹，变更时拒绝连接。
- 检测任务持久化为 `PENDING/RUNNING/COMPLETED/FAILED/UNSUPPORTED`；同一交换机只允许一个等待中或执行中的任务。应用重启或执行线程异常中断后，超时任务由恢复调度重新派发。
- 解析结果区分 `NORMAL`、`FAULT`、`FAILED`、`UNSUPPORTED` 和 `UNKNOWN`，并保存四线对状态、正常线缆平均长度、最近故障距离及截断后的 CLI 原始回显。任务受理不等于执行完成。
- VCT/TDR 可能使目标电口短暂掉线，前端和后端都要求显式影响确认。检测结果仅供故障定位参考，不替代专业线缆认证。

## 权限

- 已登录账号可查看任务和结果。
- `SUPER_ADMIN/ADMIN/OPERATOR` 可启动扫描；前端按钮和 `POST /api/scan-jobs` 后端权限同时校验。
- `SUPER_ADMIN/ADMIN` 可维护和测试 VCT CLI/SSH 配置；`SUPER_ADMIN/ADMIN/OPERATOR` 可在确认端口影响后创建 VCT 任务。
- 扫描是否成功以任务最终状态和持久化结果为准，不以按钮点击或任务创建成功代替。

## 保留的数据闭环

- 交换机运维与周期采集继续复用 `NmsSnmpPollingService` 和统一 Collector。
- SNMP 扫描任务完成且至少有一台交换机采集成功后自动触发 MAC 分析；周期分析仍由后台任务执行。
- 规划链路仍由配线架 RFID 与绑定交换机端口 SNMP 联合核验；扫描不会制造精确实际链路，也不会替代 `planned_link_verifications`。
- 楼栋管理继续维护楼层底图与信息点定位，快速查询会携带 `floorId + pointId` 打开楼栋管理并定位信息点。

## 相关记录

- [P2 菜单清理与真实 SNMP MAC 扫描](../../changes/2026-08-13-p2-cleanup-real-snmp-mac-scan.md)
- [ADR-019](../../decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md)
- [VCT CLI/SSH 真实检测](../../changes/2026-08-14-vct-cli-ssh-execution.md)
- [MAC 监控汇总卡片布局](../../changes/2026-08-19-mac-monitor-summary-cards.md)
- [ADR-025](../../decisions/ADR-025-vct-cli-ssh-execution.md)
- [交换机配置端口与SNMP观测接口边界](../../changes/2026-08-19-switch-port-boundary-and-system-manual.md)
- [ADR-027](../../decisions/ADR-027-switch-configured-observed-port-boundary.md)
