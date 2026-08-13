# ADR-023：7.15 广播配置按已注册租户直接发布

## 状态

已接受。

## 背景

系统配置中的 7.15 广播页面混入了 7.10/控制接口测试式的“单台验证 DTU”流程，并允许直接输入 `customer_id`。这与 7.15 的批量配置广播契约不一致，也可能把配置发布到不存在的租户范围。

## 决定

- 页面严格按“7.15 DTU 批量配置广播（下行/上行）”呈现，直接发布 `CONFIG` 广播，不提供单台验证 DTU 或 `APPLY_DTU_CONFIG` 旁路。
- “租户ID”使用 `GET /api/mqtt/broadcast/config/options` 提供的去重列表，来源为 DTU REGISTER 上报身份（REGISTER 主题中的 `customer_id`，入库为 `dtu_controllers.customer_id`）且仅限未归档 MQTT DTU；页面必选且后端再次拒绝空值和未注册租户。
- 保留 `config_version`、`force_apply`、六项 `items` 和 7.11 `BROADCAST_CONFIG` response 汇总/明细查询；发布只代表消息已发送，设备应用结果仍以 response 为准。
- 移除单台验证专用的 `/api/mqtt/broadcast/config/dtus/{dtuId}` 接口及其控制命令依赖。
- MQTT 客户端配置的测试、编辑、删除操作列使用单行不可换行布局，并为三项操作预留足够宽度。

## 影响

7.15 广播入口只覆盖实际注册租户，降低误广播风险；7.11 response 状态追踪、MQTT 配置 CRUD 和其他 7.10 控制测试入口不受影响。

## 验证要求

- 后端测试覆盖租户选项、空租户、未注册租户拒绝及 Controller 委托。
- 前端类型检查、测试和生产构建通过。
- 协议源文档与 `frontend/public/docs/mqtt-protocol.md` 保持一致；真实 Broker/DTU 和浏览器视觉验收在部署环境执行。
