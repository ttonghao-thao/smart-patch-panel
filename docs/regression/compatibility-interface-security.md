# 兼容接口与实时认证回归

## 前置数据与账号

- 准备SUPER_ADMIN、ADMIN、OPERATOR及无运维角色账号；准备MQTT与SMTP配置、DTU、命令、告警和工单记录。
- 使用真实Backend与PostgreSQL；需要验证实时通道时通过与生产一致的Nginx或Vite代理访问。

## 通用资源与凭据

- [ ] 读取phase2 mqtt-configs、notification-configs列表和详情，响应不含`password`、`smtp_password`，仅含对应`*_configured`布尔值。
- [ ] 以空值、null或`********`更新SMTP密码，原密码保持；提交新密码后仍不回显明文。
- [ ] 对DTU、心跳、命令、MQTT消息、配线架状态、告警、通知事件、工单及日志执行通用POST/PUT/DELETE，服务端返回405且数据库不变。
- [ ] 使用错误phase访问资源键，请求被拒绝；OPERATOR不能写phase2可写资源，ADMIN可按白名单写入。

## 关闭的兼容动作

- [ ] 以O角色调用`POST /api/commands/{id}/run`、`/cancel`及`POST /api/dtus/{id}/heartbeat`，均返回410，数据库、MQTT发布和告警数量不变。
- [ ] 控制接口测试、DTU查询/OTA、映射同步等正式入口仍按原角色和准备流程工作；发布成功不显示为设备执行成功。

## 告警、工单与事务

- [ ] 无运维角色调用告警ack/ignore/recover和工单转单/process/close被拒绝；assign只允许SUPER_ADMIN/ADMIN。
- [ ] 请求体伪造operator不会进入告警事件或工单日志，日志使用当前登录用户名；assign仍保存请求中的assignee。
- [ ] 并发将同一告警转工单只产生一张工单；在状态更新或日志插入处注入SQL失败，整个工单动作回滚。

## WebSocket

- [ ] 未登录不能取得`POST /api/realtime/tickets`票据；有效账号取得默认30秒票据后可连接`/ws/alerts`和带rackId的`/ws/racks`。
- [ ] 缺少、伪造、过期或第二次使用同一票据的握手返回401；有效连接具有认证Principal。
- [ ] 页面退出或切换机柜后旧连接关闭；迟到的旧连接不会覆盖当前连接，断线重连会申请新票据。

## 外部边界

- [ ] 在真实Broker不可用、账号禁用和代理重启场景验证错误可见且无假成功。
- [ ] 若部署多个Backend实例，先完成共享/可验证票据设计；当前进程内票据不能作为多实例验收结果。

## MR-01

- [ ] VIEWER 可浏览三视图，写入和全量映射拒绝。批量快照不返回 SNMP 团体字。错误响应无凭据或堆栈，客户冲突不可配置。
