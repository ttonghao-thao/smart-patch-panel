# CAD 资源隔离与 DTU 心跳恢复

## 实施计划

1. 核对当前分支与 `main`，追踪 CAD 调度、解析和成果回写，以及 MQTT 接收、入库和在线状态投影。
2. 限制 CAD 任务的资源占用和重启重跑次数，降低密集图纸识别的内存开销。让 Backend 随基础服务独立启动。
3. 分离 DTU 报文时间与平台接收时间，回归 MQTT 遗嘱、后续心跳和乱序处理。
4. 复验参考图、故障恢复及后端，记录目标主机需要采集的证据。

## 定位

- 现场 `10:34:15.840+08:00` 的 `MQTT inbound message received` 在收件箱写入和状态处理之前打印。心跳报文时间为 `10:34:12.684+08:00`，早于接收日志 3.156 秒。`10:34:49.570+08:00` 的 `UserMapper.selectList` 是 SQL DEBUG 日志。现有片段缺少内核、容器退出和状态投影记录，现场资源耗尽类型及 DTU 离线原因待核实。
- 在实际后端入站路径复现，接收无时间戳的 LWT 后，旧版本把平台当前时间写入 `last_status_timestamp`。紧接着收到的有效在线心跳因设备时间早于这个值被跳过。新版本保留设备报文的状态顺序，仅用 LWT 更新离线状态。身份过滤、状态报文验证和 180 秒无心跳判定沿用当前约定。
- CAD V2 原内存监测固定以默认 3,584 MiB 对比进程组 RSS，已有部署若沿用较小容器配额，内核可能先杀进程。转换器中断且缺少终态文件时，旧实现可反复执行同一令牌。密集符号与编号候选提前建立全部连接边，再跳过过大的连通分组，造成大量短期内存分配。

## 变更

- CAD 每约 200 ms 检查进程组 RSS 与容器工作集。当实际 cgroup 内存上限较低时自动下调停止阈值。Compose 对 CAD 保留 CPU 和内存硬限额，限制交换空间并降低 CPU 竞争权重。超限任务记录任务号、令牌、阶段、采样峰值和阈值。同一令牌仅允许一次中断恢复，已原子写完的结果可直接接续。转换器用镜像内 Python 探测健康、V2 协议和 DWG 能力，Backend 可独立启动。
- 仅保存符号与标签的连通关系，在可匹配的小分组里重建匹配成本。转换器以流式 JSON 写入报告。报告与几何 JSON 合计上限 64 MiB，Backend 读取大量几何前再次校验，并直接从文件解析 JSON。

## 本地验证

- Backend `mvn -B verify` 495 项和 CAD converter 单元回归 22 项通过。覆盖内存阈值、进程终止与文件锁、有限重跑、成果总量保护和密集符号匹配。
- 启动真实 Spring Boot 和隔离 PostgreSQL 16.9，从 Paho 回调入口注入原协议格式的 LWT、在线心跳和乱序 STATUS。旧版本收到恢复心跳后仍为 OFFLINE，修复版恢复 ONLINE、清除离线原因，后续旧报文未覆盖在线状态。触发 180 秒超时后，新心跳再次恢复在线。修复版四条入站记录均为 `PROCESSED`。此测试通过 Gateway 到库，现场 Broker 和实体 DTU 待复验。
- 23.66 MiB 参考 DXF 返回 10 张图、259 个房间候选、553 个点位候选。除耗时和内存统计外的报告内容一致，10 个几何 JSON 和 10 个 SVG 的 SHA-256 一致。密集构造样例的匹配阶段峰值 RSS 约 594 → 132 MiB，耗时 1.17 → 0.49 秒，独立小分组匹配结果一致。参考图整体峰值约 1,246 MiB，两版接近。
- FastAPI 与真实 LibreDWG 二进制通过 Compose 定义的健康探针。将超时下调至 3 秒后，参考图经实际 HTTP 返回 504 并记录终止，后续小图返回 200。该检查在本机进程中运行。
- 目标 Linux Compose 的真实 cgroup 限额、Docker OOM 历史、现场失败原图及设备复连仍待采证。

## 现场取证

在故障主机查询对应时段，主机日志与 Docker 事件的历史保留受部署设置影响。`docker inspect` 显示当前容器状态和累计重启次数。

```bash
journalctl -k --since '2026-12-01 10:25:00 +0800' --until '2026-12-01 10:40:00 +0800'
docker events --since '2026-12-01T10:25:00+08:00' --until '2026-12-01T10:40:00+08:00' --filter type=container
docker inspect --format '{{.Name}} restarts={{.RestartCount}} oom={{.State.OOMKilled}} exit={{.State.ExitCode}} memory={{.HostConfig.Memory}} memorySwap={{.HostConfig.MemorySwap}}' smart-patch-cad-converter smart-patch-backend smart-patch-postgres
docker compose logs --no-color --since '2026-12-01T10:25:00+08:00' --until '2026-12-01T10:40:00+08:00' backend cad-converter
```

在应用 PostgreSQL 数据库中核对这条心跳的处理结果和 DTU 当前状态。

```sql
select received_at, processing_status, last_error
from mqtt_inbound_inbox
where topic = '线架系统/default_customer/dtu/dtu_001/status'
  and position('hbt_1796092452684_0f02e5' in raw_payload) > 0;

select online_status, last_presence_at, heartbeat_time, last_status_timestamp, offline_at, offline_reason
from dtu_controllers
where customer_id = 'default_customer' and code = 'dtu_001';
```

先核对部署 `buildVersion` 和故障时限额，再在目标 Linux 环境用原图验证。重试时同步观察 CAD 报告的最后阶段、Backend 健康端点与 DTU 实际在线变化。

## 分支合并后的口径

合入 DTU 心跳恢复、Backend 独立启动、CAD CPU 调度降权与交换空间约束。CAD 容器默认运行上限为 4 CPU / 8 GiB，启动资源预留为零。内存保护使用识别进程组 RSS，读取较低 cgroup 内存上限时下调预算，避免共享 cgroup 的其他服务用量被计入 CAD 任务。执行延用 `attempts.json`，同一令牌最多启动三次。

密集编号分组采用连通分量，维持 F113 的证据优先级、近邻与局部匹配区分，保留复核和坐标流程。结构化成果流式写入并从文件读取，每个结果文件限制为 32 MiB，工作目录限制为 2 GiB。应用这一分支时按[生产切换待完成项](2026-12-01-cad-v2-remediation.md#生产切换待完成项)核对现场条件。

合并后通过后端 499 项及转换器 32 项回归。ASCII DXF、Binary DXF、DWG 的真实 HTTP 转换通过，验证了单槽竞争、取消和后续转换。在同一环境重跑合并前后的参考原图，10 份几何 JSON 和 10 张 SVG 字节一致，报告除运行测量数据外一致。
