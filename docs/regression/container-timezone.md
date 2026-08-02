# 容器时区回归

## 前置条件

- Linux 云主机时区为 `Asia/Shanghai`。
- `.env` 设置 `APP_TIME_ZONE=Asia/Shanghai`。
- 已重新构建 Backend/Frontend 镜像并重新创建全部 Compose 服务。

## 验收步骤

1. 在宿主机执行 `date`，记录当前日期、时间及时区。
2. 对所有正在运行的 Compose 服务执行 `date`，确认日期和小时与宿主机一致，允许命令执行造成的秒级差异。
3. 在 Backend 容器执行 `java -XshowSettings:properties -version`，确认 `user.timezone = Asia/Shanghai`。
4. 触发一条 Backend 日志，确认时间带 `+08:00` 或等价中国标准时间，不再带 UTC `Z`。
5. 检查 MQTT 报文中的 `timestamp`，确认仍为当前时刻对应的 Unix 毫秒值，没有人工增加八小时。

## 失败判定

- 容器或 Backend JVM 仍显示 UTC。
- 各服务使用不一致时区。
- 为匹配日志显示而修改 MQTT/业务时间戳数值。
