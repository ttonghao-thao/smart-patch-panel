# 端口管理 SSE 断线错误收尾修复

- 日期：2026-08-13
- Issue：无
- Pull Request：待创建
- 状态：修复完成，待提交

## 背景与问题

客户端刷新、关闭页面或网络中断后，端口总览 SSE 心跳可能向已完成的连接写入失败。旧实现捕获发送异常后再次调用 `SseEmitter.completeWithError`，触发响应已提交后的异步错误分派，随后被 Spring Security 拒绝并产生 `AccessDeniedException` 与 `response is already committed` 错误日志。

## 修复内容

- SSE 发送异常只移除失效 emitter，并交由 Servlet 容器完成异步错误收尾，不再重复调用 `completeWithError`。
- Spring Security 放行 `ASYNC` 与已有的 `ERROR` 内部分派；SSE 初始 `REQUEST` 仍要求登录。
- 新增回归测试，模拟客户端断开并确认 emitter 被移除且不会再次发起异步错误分派。

## 影响范围

- Backend：`PortOverviewEventBroadcaster`、`SecurityConfig`。
- 测试：端口总览 SSE 广播器断线收尾。
- 不涉及 MQTT、端口状态、规划链路、数据库结构或权限边界。

## 验证

- `mvn -q -Dtest=PortOverviewEventBroadcasterTest,PortOverviewRealtimeControllerTest test` 通过。
- `mvn -q test` 完整 Backend 测试通过；部署环境浏览器断线/重连验收待继续执行。
