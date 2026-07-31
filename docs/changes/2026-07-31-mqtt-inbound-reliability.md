# MQTT 入站可靠性、未知 DTU 重放与发现闭环

- 日期：2026-07-31
- Issue：无
- Pull Request：无
- 状态：实施完成，待真实 Broker/DTU 验收

## 背景与问题

旧日志显示 DTU 未注册时先上报 status/env/panel 会触发 `EmptyResultDataAccessException`。原始消息与业务处理共用事务，异常回滚后 Gateway 只打印日志，消息可能被 MQTT 确认但没有任何可重试记录。订阅覆盖所有租户，上行入口也缺少运行配置租户白名单。

## 最终行为

- V36 新增 `mqtt_inbound_inbox`，原始 Topic/Payload、QoS、retained、duplicate 和处理结果先独立提交。
- 未注册 DTU 消息进入 `WAITING_DTU`；相同 `customer_id + dtu_id` 的 REGISTER 成功后按接收顺序重放，身份匹配保持大小写敏感。
- 协议/业务失败进入 `FAILED` 并保留错误原因；成功和重复消息分别标记 `PROCESSED/DUPLICATE`。
- 已绑定租户的 MQTT 运行配置只接受启用租户上行；未绑定租户继续允许全租户上行。
- `dtu_id` 不强制大写，但 Topic 与 Payload 必须完全一致；REGISTER、status、env、panel、response 不能混用不同大小写。
- 发现广播持久化请求及响应，新增 `GET /api/mqtt/broadcast/discover/{requestId}`；页面在 5 秒窗口后展示响应数量或明确超时。

## 权限与操作结果

发现发布和状态查询继续要求 `SUPER_ADMIN/ADMIN/OPERATOR`。页面不再把 Broker 接收广播提示成 DTU 已响应，最终结果来自 REGISTER 统计。

## 验证

- Backend `mvn test`：229 项通过。
- Frontend `npm test -- --run`：11 个文件、68 项通过。
- `npx vue-tsc --noEmit`：通过。
- `npm run build`：通过，保留既有 PURE 注释与大包体积警告。
- 待部署后验证 V36、真实未知 DTU 暂存/REGISTER 重放及发现响应计数。
