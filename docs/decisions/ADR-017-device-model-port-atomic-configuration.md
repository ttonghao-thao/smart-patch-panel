# ADR-017：设备型号与型号端口原子配置

## 状态

已接受。

## 背景

设备品牌、设备型号和型号端口原由两个系统菜单维护。型号可在没有样张或完整端口的情况下被设备管理、机柜上架等下游选中，型号资料与端口又由两次独立保存完成，失败时可能留下半成品。多次页面和传输方式调整还使端口识别成为高风险回归点。

## 决定

- 一个品牌可以关联多种设备类型和多个型号；一个类型可以有多个型号，型号只能属于一个品牌和 `SWITCH`、`ELECTRONIC_PATCH_PANEL`、`DTU` 三种类型之一。
- 原【设备端口管理】并入【设备型号管理】。新增型号先写入 `DRAFT`，页面随后完成样张上传、端口识别、名称/类型/坐标确认。
- 识别在型号页面用于预览，页面固定传 `save=false`。上传目录图片以受限 `imageUrl` JSON 读取，内置图片使用受限 Data URL JSON，超时为 120 秒。
- 最终保存通过专用事务接口一次校验并写入型号和全部端口。新增型号填写的端口数量是识别前预设；保存完成时以已确认端口列表为权威更新型号端口数量，样张非空且端口名称、顺序和坐标合法后转为 `READY`；使用 `version` 拒绝覆盖并发编辑。
- 设备创建、型号分配和机柜候选只允许引用 `READY` 型号。通用 CRUD 不再允许写 `device_models` 或 `device_model_ports`。
- 重复识别按已校准的同名端口或明确重叠的框更新坐标。候选未覆盖的原端口留待人工处理；删除须显式提交。同步设备实例时保留 `ports.id`。端口顺序变化先在事务内临时脱离设备唯一键，再统一写入新顺序，避免交换顺序时发生唯一键冲突。
- `/system/device-ports`、`/phase2/device-models` 和 `/phase2/device-templates` 仅作兼容重定向，统一进入 `/system/device-info`。

## 影响

- 最终 Schema 追加 V6，为 `device_models` 增加 `configuration_status`、`version`、`configured_at`；已有数据按样张和实际型号端口完整性回填状态。
- `DeviceModelManagementController/Service` 处理型号配置。样张和端口的运维权限由 [ADR-026](ADR-026-device-panel-sample-height-and-operator-boundary.md) 规定。
- `DeviceTemplateActionController` 承担样张上传、识别预览和 visual editor 读取。像素标准与内置样张校准见 [ADR-026](ADR-026-device-panel-sample-height-and-operator-boundary.md)。
- 浏览器、真实 PostgreSQL 和现场设备仍需部署环境验收；自动测试必须覆盖两条 JSON 识别路径、预览不写库、120 秒超时、原子保存及稳定端口身份。
