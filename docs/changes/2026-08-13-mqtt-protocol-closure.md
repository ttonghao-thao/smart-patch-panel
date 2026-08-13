# MQTT 协议闭环修正

## 背景

协议审计发现 7.15 配置广播响应没有进入后端关联链路，OTA 首个接受响应会阻断后续最终响应，命令超时依赖前端访问，7.6 告警没有随现场恢复自动清除。

## 变更

- 新增 `V46__mqtt_command_and_broadcast_lifecycle.sql`，保存命令 deadline、OTA 响应阶段、配置广播任务和每台 DTU 的响应明细。
- `BROADCAST_CONFIG` 纳入 7.11 response 校验、入库和 `/api/mqtt/broadcast/config/{messageId}` 状态查询；系统配置页面展示发布状态和响应统计。
- OTA 支持接受、处理中、写入完成等待 REGISTER、失败等阶段；最终 REGISTER 固件版本仍是升级成功依据。
- 新增后台命令超时扫描，映射同步超时自动落为 `FAILED`。
- 7.5/7.7/7.8 发现实际 UID 恢复期望值时，自动恢复端口告警并广播告警状态。
- 环境消息缺失 `sensor_update_time` 时不保存读数，但仍完成查询命令关联。

## 验证

- 后端 `mvn test` 通过。
- 前端 `npm run build` 通过。
- 真实 MQTT Broker、DTU 固件、数据库部署迁移和浏览器现场验收待部署环境执行。
