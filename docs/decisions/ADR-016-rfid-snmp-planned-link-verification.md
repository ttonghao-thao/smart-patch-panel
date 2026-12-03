# ADR-016：RFID + SNMP 规划链路联合核验

> 2026-12-03 台账核验口径已由 [ADR-034](ADR-034-panel-rfid-ledger.md) 更新。


## 状态

已接受，替代 ADR-013 中“由两个配线架 RFID 端口推导 `actual_port_links`”及 ADR-014 中“静态链路与精确实际端口对比”的结论。

## 现场约束

系统管理的机柜跳线只允许“交换机端口 ↔ 配线架端口”。配线架端口具备 RFID 检测能力，交换机端口不具备 RFID，因此系统无法仅凭遥测识别跳线在交换机侧的精确身份。两个配线架端口上的相同 UID 不是本系统合法跳线拓扑，不能据此生成实际链路。

## 决定

- `planned_port_links` 是期望端点对，且始终规范化为 `port_a_id=交换机端口`、`port_b_id=配线架端口`。
- 配线架 MQTT/RFID 与交换机 SNMP 是相互独立的核验证据；结果写入 `planned_link_verifications`，不生成精确“实际链路”。
- 统一设备和 SNMP 设备/端口必须通过 `nms_switches.device_id`、`nms_switch_ports.device_port_id` 显式绑定。未唯一绑定不得使用 SNMP 结果。
- 新建或移动规划先进入 `PENDING`；事务提交后异步触发一次交换机 SNMP 采集。7.5、7.6、7.7、7.8 MQTT 上行以及周期 SNMP 采集都会刷新核验。
- `CORRECT/核验通过`：配线架在线、RFID 证据新鲜、状态为 `CONNECTED` 且 UID 有效，同时规划交换机端口 SNMP 证据新鲜且 `operStatus=UP`。
- `ERROR`：配线架明确 `DISCONNECTED/ILLEGAL`，或规划交换机端口 `adminStatus=DOWN`。
- `UNKNOWN`：配线架离线/缺失/过期、SNMP 不可用/过期/未绑定，或 `operStatus=DOWN`。`operStatus=DOWN` 可能只是终端关机，不能直接判错。
- `IDLE` 只用于没有活动规划的端口；机柜顶部的核验通过/错误/未知/核验中按“链路”计数，空闲按“端口”计数，避免一条链路被重复统计为两个错误。
- 信息点静态拓扑继续以静态链路为期望基线，但现场状态改读对应规划链路的联合核验结果。

## 能力边界

`CORRECT` 仅表示规划配线架端口检测到 RFID 占用，且规划交换机端口正在使用。由于交换机不识别跳线 UID，两条跳线交换接错时可能仍同时通过；该状态不得命名为“精确实际链路”，页面必须披露此限制。

`actual_port_links` 作为历史表保留但标记废弃，运行时不再读取、写入或展示，后续只在确认历史数据处置方案后删除。

## 影响

- 新增最终结构迁移 `V5__planned_link_combined_verification.sql`。
- 删除 MQTT 配线架端口对端协调和模拟实际链路入口。
- 机柜、端口管理、信息点拓扑统一展示规划链路及核验证据。
- 交换机需要 IP、SNMP 参数并成功绑定端口后才能提供肯定证据。
