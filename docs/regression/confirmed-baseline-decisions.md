# 已确认基线决策回归

## 前置条件

- 使用空PostgreSQL执行唯一`final-schema/V1__final_schema.sql`重建；准备SUPER_ADMIN或ADMIN账号、两个客户及每个客户至少两台真实MQTT DTU。
- 准备一台可改变RS485地址和DTU归属的真实配线架，以及一份包含默认符号和项目特殊符号的真实DXF。
- MQTT验证必须连接真实Broker和设备；“发布成功”不能替代设备响应与参数实际生效。

## DTU配置范围

v3 没有对单台 DTU 下发配置的指令，原“选择一台或多台 DTU 逐台下发 APPLY_DTU_CONFIG”的验收项自 2026-12-24 起由 [ADR-036](../decisions/ADR-036-mqtt-protocol-v3.md) 替代。

- [ ] `POST /api/dtu-config/tasks` 省略 `scope` 或传 `ALL` 时沿用 CONFIG 广播，能刷新逐台响应、失败和超时；目标只取该租户满足条件的 MQTT DTU。
- [ ] `scope=SELECTED`（含旧 `/api/mqtt/broadcast/config`）返回 400 并提示当前固件不支持指定设备下发，不向任何目标发布；页面“下发对象”只有“全部 DTU（按租户广播）”。
- [ ] `retry-preview` 和 `retry` 返回 409 并提示按租户重新下发配置，页面重试入口置灰且有提示。
- [ ] 历史指定范围的任务、命令号及原发布结果仍可查看，不被改写或删除。

## 设备与配线架身份

- [ ] 创建跨客户、跨类型及手工/MQTT同名设备均被`devices.device_id`全局唯一约束拒绝。
- [ ] 配线架重启且DTU/address不变时复用同一设备资产；只改变机柜或U位仍保留该资产。
- [ ] 在设备管理编辑一台已有活动控制 DTU 的未上架配线架，选择空闲 U 位并保存。刷新后在设备管理和机柜管理核对同一设备 ID、DTU 和 U 位。尝试保存到已占用的 U 位时提交失败，原位置保留。
- [ ] 改变RS485 address或换DTU后创建新设备资产，旧资产不被静默改写或合并。
- [ ] 首次注册、状态上报和跳线状态顺序变化时，不因缺少address凭空创建另一台设备。
- [ ] v3 DTU 以 `network_type=cellular` 注册、`address=247` 或自定义 `panel_id` 时被接受并按 DTU + address 建档；`address=248`，或 panel_id 含 `/`、`+`、`#`、空白的报文被拒收并保留原报文。
- [ ] 期望 UID 录入 12 位卡号后，DTU 上报同卡号、不同 DTU 前缀的 16 位 UID 时核验为一致；卡号不同，或无卡而仍有已应用期望时，告警保持。

## 旧关系模型退役

- [ ] V17执行后不存在`nms_port_relations`、`nms_terminal_macs`、`nms_relation_status_view`和`actual_port_links`。
- [ ] 信息点operation-detail、规划链路核验、MAC监测和RS485拓扑仍可工作，运行SQL不引用已删除对象。
- [ ] 旧`/api/info-points/{id}/link`返回410并指向当前operation-detail入口。

## CAD定位与识别规则

- [ ] 无单位DXF可进入人工复核，页面明确坐标只用于图内查找房间和信息点，不能作为现场长度。
- [ ] 在楼栋A新增`WL# -> DATA`后，`WL1`和`WL02`命中，`WL-A`不命中；楼栋B不受影响。
- [ ] 修改或停用规则不会自动改写已有复核结果；已有图纸按当前规则重新识别只提供差异，采纳前保留原复核结果。
- [ ] 首层改名后后续层入库不覆盖。中断后按层重试，新增图框待采纳。
- [ ] 房间分配可取消或转移，删除房间保留点。低置信度可人工确认，缺号和未归属仍阻止发布。
- [ ] 原图默认保留，版本变化和既有定位坐标不兼容均阻断。重复提交不重复发布。
- [ ] 重新识别后仍需人工复核和发布；已发布任务不能通过该入口直接覆盖。
