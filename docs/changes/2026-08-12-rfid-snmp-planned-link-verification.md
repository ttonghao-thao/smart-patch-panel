# RFID + SNMP 规划链路联合核验

## 变更原因

快速创建两条规划后页面显示“错误 4”，根因是旧实现把两个端点分别计数，并把“没有精确实际对端”直接判错。现场拓扑只存在交换机端口到配线架端口的跳线，而交换机端口没有 RFID，旧实现通过两个配线架端口 UID 构造实际链路不符合现场能力。

## 当前行为

- 每条规划链路维护一条 `planned_link_verifications` 核验记录。
- 创建或移动后显示 `PENDING/核验中`，提交后异步采集规划交换机端口 SNMP。
- 配线架 MQTT 状态和周期/即时 SNMP 采集都会重新计算状态。
- `CORRECT` 需要新鲜 RFID `CONNECTED + UID` 与新鲜 SNMP `operStatus=UP` 同时成立。
- 明确断开/非法或交换机管理关闭判 `ERROR`；证据缺失、过期、未绑定及 `operStatus=DOWN` 判 `UNKNOWN`。
- 机柜状态条按链路统计核验状态，并移除“实际链路”数量；端口与楼栋信息点详情显示联合核验原因和时间。
- 旧 MQTT 实际链路协调服务和模拟实际链路接口已移除。

## 已知限制

交换机侧没有跳线 UID，无法识别两条已占用跳线是否交叉。因此“核验通过”是双端口使用证据，不是精确实际链路证明。

## 配置

- `APP_LINK_VERIFICATION_PANEL_STALE_AFTER`：RFID 证据有效期，默认 `5m`。
- `APP_LINK_VERIFICATION_SNMP_STALE_AFTER`：SNMP 证据有效期，默认 `5m`。
