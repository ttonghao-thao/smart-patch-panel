# 交换机 SNMP 采集失败诊断

归属 [SPP-02](../TASK_BOARD.md#operations)。现场的 `POST /api/switches/{id}/poll` 在“立即采集”时返回应用 JSON 502。随后成功的 GET 读取已保存的设备及端口数据。立即采集、定时轮询与批量 MAC 扫描共用 SNMP 采集器。

## 现场根因

从 Backend 容器网络空间读取 H3C 交换机。6 列接口数据各 28 行，桥端口映射 26 行，均正常结束。`dot1dTpFdbAddress` 和 `dot1dTpFdbPort` 的第二条回包 OID 小于第一条，默认 `snmpwalk` 报 `OID not increasing`。原采集器在同一位置抛出异常，手动请求收到了通用 HTTP 502。数据库查询确认资产和采集投影的管理 IP、SNMP v2c 版本及团体字一致。

## 修复

- 两列 BRIDGE-MIB 转发表允许不同 OID 乱序出现，按 MAC 索引关联地址和转发表端口。通过桥端口映射获取观测 `ifIndex`。重复 OID 会终止采集并报告原因，以保留上次成功快照。接口和桥端口映射校验 OID 递增。
- `sysName.0` 正常响应里的空字符串允许进入接口表和 MAC 表采集。[RFC 3418](https://www.rfc-editor.org/rfc/rfc3418.html)
- 采集失败记录系统标量无回复、标量不可读、UDP 通信异常或表遍历失败等具体阶段。表遍历失败时提供表 OID 和当次已读取行数。立即采集返回 HTTP 502 的 `message`，批量扫描将相同原因保存在该目标的 `error_message`，后端日志记录交换机 ID 和诊断。团体字和原始异常不进入这些输出。

## 验证

- 隔离验证通过 20 项。加入乱序回包用例后，旧逻辑在两列 MAC 转发表各复现 `OID 未递增`。修复后的验证覆盖两列乱序、重复 OID、接口列乱序、MAC 与桥端口关联、立即采集 HTTP 502、批量失败记录与定向重试。PostgreSQL 16.9 的空库执行了 Flyway V1–V10，Backend 正常启动。该环境的 MQTT Broker 未接入。
- 用 SNMP4J 回环 UDP 验证实际协议编解码，管理端收到两个乱序 OID 和正常的 `endOfMibView`。
- 后端全量 512 项，507 通过、4 跳过、1 失败。`Rj45PortDetectorTest.detectsPortsFromBundledDevicePanelImages` 的 DTU 样张期望 18 个端口，实际识别 16 个。后端 JAR 与前端生产构建通过，前端 153 项测试通过。
- 一次允许乱序的现场复测，两列均在首个请求超时，读取 0 行。随后从 Backend 容器网络空间以同样的 v2c 参数单查 `sysName.0` 也超时。先通过宿主机与容器对照、UDP 161 回包确认当前连通性，再使用目标部署验收“立即采集”和原批次失败目标重试，核对 MAC 数、采集时间和成功状态。

## 2026-12-13 现场状态补记

用户确认 H3C 超时已消除。此前记录的乱序 OID 导致 502 与 UDP 无响应需分开诊断。本轮隔离测试覆盖乱序、重复 OID、正常应答、缺少接口状态列、连续超时及恢复。云端访问指定生产页面仍返回 HTTP 403，未传输登录凭据，未独立读取当前容器或现场交换机。现场消除来自用户反馈，不计入 MON-01 实机验收。
