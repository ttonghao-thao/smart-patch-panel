# 2026-08-02 Compose 容器与宿主机时区统一

## 原因

云主机使用中国标准时间，但 Backend 容器和 Spring Boot 日志以 UTC `Z` 显示。两者代表同一时刻，却给日志核对和现场排障带来八小时的显示差异。

## 修改

- `.env.example` 新增 `APP_TIME_ZONE=Asia/Shanghai`。
- Compose 全部服务统一注入该值为 `TZ`。
- Backend 额外设置 JVM `user.timezone`，确保 Java 日志使用相同时区。
- Backend 和 Frontend Alpine 镜像安装 `tzdata`。
- README 补充重建、重建容器和验收命令。
- 保持 MQTT/业务 Unix 毫秒时间戳的 UTC 语义，不改变协议。

## 验证

- 静态检查 Compose，确认六个服务均配置相同 `TZ`，Backend JVM 时区取自同一变量。
- 检查 Dockerfile，确认两个自有 Alpine 运行时镜像包含 `tzdata`。
- 执行仓库治理检查及 `git diff --check`。
- Linux 部署机仍需重新构建并创建容器后，按回归文档核对容器和 JVM 输出。
