# 设备管理

## 范围与入口

入口为【资源台账 > 设备管理】。页面管理交换机、DTU、电子配线架和理线架四类统一设备资产，分别从“设备关系”和“机柜位置”查看。

交换机必须配置 SNMP 版本和团体字；团体字保存在 `devices.snmp_community`，设备管理读模型返回该值，保存并刷新后编辑弹窗必须完整回显，供后续 SNMP 绑定和采集使用。

## 用户与权限

所有已登录用户可查询。`SUPER_ADMIN`、`ADMIN` 可新增、编辑、删除手工交换机和理线架，维护 MQTT 设备资料，及执行 DTU 配线架型号批量更新；前端隐藏写操作，后端 `@PreAuthorize` 再次校验。

## 业务对象和字段

- `devices`：四类设备共同的设备ID、型号、机柜与起始 U 位资产资料；可选 IP 仅用于DTU、配线架和交换机。
- `dtu_controllers`：DTU 的 MQTT 身份、在线状态及 `default_panel_model_id` 配线架型号策略。
- `dtu_panels`：DTU 与配线架归属、RS485 `address`、物理 `position`、活动与在线状态。
- `device_models`：型号、品牌、端口数量和 U 高度主数据。

## 当前规则

- 理线架（`CABLE_MANAGER`）由管理员手工新增、编辑、删除，设备关系视图提供独立“理线架”标签页和数量摘要，机柜位置视图计入占位。型号支持1U/2U，端口数为0，无IP/SNMP/控制DTU和在线状态；型号高度为占位唯一来源。
- 交换机由运维人员手工新增、可删除，必须填写 SNMP 版本和团体字。
- DTU、配线架仅由 MQTT REGISTER、状态或跳线状态同步建档；`device_id`、类型和 `customer_id` 只读，删除被拒绝。
- 默认关系视图按租户和 DTU 分组，子配线架按 MQTT `position` 排序并显示 Modbus `address`、在线状态和安装位置。无 DTU 归属的配线架显式显示为异常，不能静默丢弃。
- 同一 DTU 的活动配线架统一使用一个型号。通过 DTU 行的“统一配线架型号”选择配线架型号，后端事务更新所有活动子设备；后续 MQTT 新同步的配线架自动继承该型号。
- 型号批量更新会预检型号类型、U 位容量和冲突；若目标端口数缩减且既有端口参与活动规划链路，则拒绝更新。任何一项失败都不保留部分更新。
- “机柜位置”按楼栋、楼层、配线间、机柜分组并按 U 位排序；未上架设备单独分组。详情跳转现有机柜管理页面。
- 单台 DTU、配线架编辑可维护型号（DTU）、可选 IP 和位置；配线架型号只读，必须从所属 DTU 的批量入口改变。
- 设备关系表中 DTU 的设备ID与租户按“`device_id · customer_id`”单行展示，配线架子行只展示配线架设备ID；所属 DTU 由树形折叠关系表达。
- 主表单元格均限制为单行，超长内容省略并可悬浮查看完整值；操作列固定在右侧并按当前视图最大操作组合预留完整宽度，操作按钮不换行、不收缩、不裁剪。安装位置的 `locationLabel` 已包含 U 位，不再追加第二个 U 位文案。

## 操作与结果

- 顶部可按设备ID、型号、租户、机柜、配置状态和在线状态筛选。
- 新增、保存、删除及批量更新均调用真实 Backend 接口；批量成功返回实际影响设备数量。
- 清除机柜可将设备设为未上架；选择机柜后必须选择起始 U，后端继续执行配线间、U 高度、容量和冲突校验。

## API、数据表和代码入口

- `GET /api/devices/management-overview`：关系和机柜视图的专用读模型。
- `PUT /api/devices/dtu-groups/{dtuDeviceId}/panel-model`：设置组级策略并批量更新活动配线架。
- `POST/PUT/DELETE /api/devices`：交换机/理线架创建、删除和单资产资料更新；MQTT 身份不允许改写。
- 前端：`frontend/src/pages/DeviceManagePage.vue`。
- 后端：`DeviceController`、`DeviceManagementService`、`MqttMessageProcessor`。

## 边界与异常

设备管理不发送 MQTT 控制命令，也不把 Broker 发布成功显示为设备执行成功；设备控制继续在【控制接口测试】和【固件升级】完成。机柜页面仍是完整端口可视化和链路规划入口。

## 验收与回归

按 [系统设备与 OTA 回归](../../regression/system-device-and-ota.md) 和 [机柜与端口链路回归](../../regression/rack-and-port-link.md) 执行，重点核对真实 MQTT 归属、组级型号继承、U 位冲突回滚和写权限。

## 相关变更和 ADR

- [DTU 配线架统一型号策略与双视图设备管理](../../changes/2026-08-10-device-management-dtu-panel-topology.md)
- [ADR-010](../../decisions/ADR-010-mqtt-managed-device-assets.md)
- [ADR-012](../../decisions/ADR-012-dtu-panel-model-policy-and-device-views.md)

- [理线架设备类型与机柜占位](../../changes/2026-09-06-cable-manager-device-type.md)
