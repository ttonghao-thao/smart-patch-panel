# 设备管理配线架上架修复

## 复现与原因

在设备管理编辑一台已有活动控制 DTU 的未上架配线架，选择空闲 U 位并保存，旧版返回 HTTP 400。设备管理的安装位置表单提交机柜和 U 位，机柜管理的上架表单还提交 `dtuControllerId`。后端首次上架校验只读取请求中的 `dtuControllerId`，漏查了 `dtu_panels` 中的现有关系。

## 修复

- `PUT /api/devices/{id}` 首次上架 MQTT 配线架时，若请求省略 `dtuControllerId`，服务端按资产主键核对活动控制关系、控制 DTU 的有效状态和租户匹配。缺少有效关系时返回 400。
- 通过校验后按型号高度检查机柜容量与 U 位占用，同步资产与 `nms_patch_panels` 的安装位置，沿用原设备 ID、控制 DTU、RS485 地址和端口。保存权限为 `SUPER_ADMIN`、`ADMIN`。

## 验证

- 在 PostgreSQL 16.9 隔离库中应用现行 Flyway Schema，以测试资产在 Chrome 复现旧版 `Bad Request`。修复后从设备管理首次上架配线架到 U16，刷新后仍显示 U16，机柜管理显示相同设备和 U 位。跨机柜移动、DTU 上架及机柜管理显式选择 DTU 上架到 U24 均成功。
- 占用或超出容量的 U 位保存失败，原安装位置保留。省略控制 DTU 且关联缺失、非活动、归档或租户不符时返回 400，未认证写入返回 401。数据库核对了安装位置、MQTT 关系和端口主键。
- 后端 `mvn -q verify` 通过 493 项测试，前端 `npm test` 通过 145 项测试，`npm run build` 通过。现场验收在目标云端更新 Backend 后按[配线架身份回归](../regression/confirmed-baseline-decisions.md#设备与配线架身份)执行。
