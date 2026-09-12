# 已确认基线决策回归

## 前置条件

- 使用空PostgreSQL执行唯一`final-schema/V1__final_schema.sql`重建；准备SUPER_ADMIN或ADMIN账号、两个客户及每个客户至少两台真实MQTT DTU。
- 准备一台可改变RS485地址和DTU归属的真实配线架，以及一份包含默认符号和项目特殊符号的真实DXF。
- MQTT验证必须连接真实Broker和设备；“发布成功”不能替代设备响应与参数实际生效。

## DTU配置范围

- [ ] 选择一台DTU下发配置，只产生该DTU的`APPLY_DTU_CONFIG`命令；同客户其他DTU不收到命令。
- [ ] 选择多台DTU时逐台显示命令号及发布结果；单台失败显示`PARTIAL_FAILED`，全部失败显示`FAILED`，页面不得提示全部成功。
- [ ] 选择当前租户全部时沿用CONFIG广播，并能刷新逐台响应、失败和超时。
- [ ] 混入其他客户、归档或非MQTT DTU时服务端拒绝整个请求，不向任何目标发布。

## 设备与配线架身份

- [ ] 创建跨客户、跨类型及手工/MQTT同名设备均被`devices.device_id`全局唯一约束拒绝。
- [ ] 配线架重启且DTU/address不变时复用同一设备资产；只改变机柜或U位仍保留该资产。
- [ ] 改变RS485 address或换DTU后创建新设备资产，旧资产不被静默改写或合并。
- [ ] 首次注册、状态上报和跳线状态顺序变化时，不因缺少address凭空创建另一台设备。

## 旧关系模型退役

- [ ] V17执行后不存在`nms_port_relations`、`nms_terminal_macs`、`nms_relation_status_view`和`actual_port_links`。
- [ ] 信息点operation-detail、规划链路核验、MAC监测和RS485拓扑仍可工作，运行SQL不引用已删除对象。
- [ ] 旧`/api/info-points/{id}/link`返回410并指向当前operation-detail入口。

## CAD定位与识别规则

- [ ] 无单位DXF可进入人工复核，页面明确坐标只用于图内查找房间和信息点，不能作为现场长度。
- [ ] 在楼栋A新增`WL# -> DATA`后，`WL1`和`WL02`命中，`WL-A`不命中；楼栋B不受影响。
- [ ] 修改或停用规则不会自动改写已有复核结果；点击“按当前规则重新识别”前明确提示会清除未发布候选和复核。
- [ ] 重新识别后仍需人工复核和发布；已发布任务不能通过该入口直接覆盖。
