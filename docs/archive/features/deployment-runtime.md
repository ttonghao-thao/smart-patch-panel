# 容器运行时与时区

## 当前行为

- Docker Compose 中的 PostgreSQL、Redis、Mosquitto、Backend、cad-converter 和 Frontend 均读取 `APP_TIME_ZONE`，默认值为 `Asia/Shanghai`。
- Backend 同时通过 `JAVA_TOOL_OPTIONS=-Duser.timezone=...` 设置 JVM 默认时区，Spring Boot 日志使用与容器一致的本地时区。
- Backend 与 Frontend 的 Alpine 运行时镜像安装 `tzdata`，容器内系统命令能够解析 IANA 时区。
- `APP_TIME_ZONE` 只改变日期时间的解释与显示。容器与宿主机共享系统时钟，不需要也不允许在容器内校时。
- MQTT 和业务字段中的 `timestamp` 继续使用 UTC Unix 毫秒值，不附加八小时时差。

## 部署约束

- 中国大陆部署保持 `APP_TIME_ZONE=Asia/Shanghai`；其他地区必须填写有效 IANA 时区名称。
- 修改时区后应重新构建 Backend/Frontend 镜像并重新创建全部 Compose 服务。
- 以日志偏移 `+08:00`、容器 `date` 输出和 JVM `user.timezone` 三项共同验收，不能通过人工修改业务时间戳实现。

## 相关记录

- [Compose 容器与宿主机时区统一](../../changes/2026-08-02-container-timezone.md)
- [容器时区回归](../../regression/container-timezone.md)
- [ADR-007](../../decisions/ADR-007-compose-runtime-timezone.md)
