# 端口管理回归

## 前置数据与账号

- [ ] 准备至少一个有型号和实例端口的交换机、一个 MQTT 注册且已设置型号的配线架，并将两者上架到配线间机柜。
- [ ] 准备 `MANUAL` 或 `STATIC` 规划、可选信息点、RFID 连接/断开/非法样本、SNMP UP/DOWN/不可用样本，以及在线和离线 DTU 样本。
- [ ] 使用管理员账号和无 LED 权限的只读/历史角色账号分别验证。

## 正常流程

- [ ] 直接进入【端口管理】时，位置和设备筛选选项正常加载；机柜存在多个设备或端口时仍只显示一条机柜选项，不因 PostgreSQL `DISTINCT/ORDER BY` 规则返回 500。
- [ ] 【端口管理】打开后按设备分组展示前面板矩阵；配线架卡显示端口号、信息点和规划交换机端口，交换机卡显示端口号和规划配线架端口。
- [ ] “楼栋 → 楼层 → 配线间 → 机柜”逐级联动；“设备类型 → 设备型号”逐级联动；页面不存在模板筛选。
- [ ] 关键词可查设备ID、端口、信息点；综合状态和“只看异常”过滤结果及统计一致。
- [ ] 刷新只重新读取数据库，不新增 `commands`，不产生 MQTT 下行和 SNMP 主动轮询。
- [ ] 型号端口行列或顺序调整并同步实例后，前面板位置随 `model_port_id` 更新；本页没有位置编辑入口。
- [ ] 点击端口卡显示基本信息、位置、规划、联合核验状态/原因/级别、原始 MQTT/SNMP、事件、告警和历史 LED 命令，不显示精确实际对端。

## 状态与数据边界

- [ ] 无规划端口显示 `IDLE`；有规划但尚未完成核验显示 `PENDING`。
- [ ] Panel/DTU 离线、MQTT 状态未知/过期、SNMP 未显式绑定/超过配置时间/不可用以及 `operStatus=DOWN` 显示 `UNKNOWN`。
- [ ] RFID `ILLEGAL/DISCONNECTED` 或交换机 `adminStatus=DOWN` 显示 `ERROR`；只有新鲜 RFID `CONNECTED+UID` 与新鲜 SNMP `operStatus=UP` 同时成立才显示 `CORRECT`。
- [ ] `MANUAL/STATIC` 只显示规划来源和联合核验证据，不补写实际对端；页面披露两条跳线交叉时可能仍同时核验通过。
- [ ] NMS 交换机和端口未通过 `device_id/device_port_id` 显式绑定时不合并 SNMP 状态，不按展示顺序或相似名称猜测。

## 权限与异常

- [ ] 所有账号均看不到端口新增、编辑、删除、关系修改、映射同步和 SNMP 配置按钮；直接 POST/PUT/DELETE `/api/ports` 返回 403。
- [ ] 无 LED 权限账号看不到可执行按钮，直接调用 LED 与命令状态接口返回 403。
- [ ] 管理员只能对配线架端口使用 `OFF/BLINK_RED/BLINK_GREEN/BLINK_BLUE`；交换机端口、非法模式、非真实端口、错误 DTU 归属、DTU/Panel 离线和未启用 MQTT 租户均拒绝且不发布。
- [ ] LED 命令记录中的 `issued_by` 和操作审计为真实登录名，不再写固定 `operator`。

## MQTT 结果闭环

- [ ] LED 发布后展示命令号、MQTT Msg ID、实际 Topic 和发布状态，同时明确“发布不等于执行成功”。
- [ ] 7.11 成功 response 后显示 `success`、结果和响应/完成时间；失败 response 显示 `failed`、`error_code` 和 `error_message`。
- [ ] 60 秒未收到匹配 response 时显示超时，可继续手动查询；不得用 7.7/7.8 状态主题替代 LED 的 7.11 response。

## 数据一致性与回滚

- [ ] 最终结构 V5 增加 SNMP 显式绑定和 `planned_link_verifications`；`actual_port_links` 仅作为废弃历史表保留，运行时不读写。
- [ ] 页面查询和详情打开不修改 `ports`、规划或模板记录；LED 只新增命令、日志和审计记录。
