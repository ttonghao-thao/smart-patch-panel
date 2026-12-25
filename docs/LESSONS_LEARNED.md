# 历史纠偏

按问题查阅。有效规则在 [DECISIONS](DECISIONS.md) 与相应契约中维护。

| 过去的问题 | 原因及今后应核查的证据 |
|---|---|
| 开启系统 SOCKS 代理后，本机后端的 PostgreSQL 用例全部报 `UnknownHostException: 127.0.0.1` | JDK 在 macOS 启动时读入系统代理。pgjdbc 对不在 `socksNonProxyHosts` 的主机不解析地址，JDK 17 又拒绝未解析地址。先用 JDBC 探针区分连接层与用例；本地运行以 `JAVA_TOOL_OPTIONS=-DsocksNonProxyHosts=localhost|127.*|[::1]` 补回环例外，不改项目配置，也不跳过集成用例。[CAD-10](changes/2026-12-25-cad-batch-review.md) |
| 取消“纳入”后该行在保存前就消失 | 批量状态切换的隐藏条件依赖已保存的结果，不能用当前草稿。浏览器用例应覆盖“未保存修改阻止删除”这类跨保存边界的路径。[CAD-10](changes/2026-12-25-cad-batch-review.md) |
| 多柜打开后只有首柜立即订阅 | 多条连接并发申请一次性票据时，通用 POST 防重会拦截后续申请。测试应在自动重连前核对所有机柜已订阅，同时验证普通写请求仍防重。[RACK-05](changes/2026-12-21-rack-ui.md) |
| 全柜时点中相邻端口或线条 | 小屏端口高度可能小于 1 CSS px，线条命中层也会截获点击。除端点坐标外，须实点并核对所选端口 ID，复测线条选择和拖动。[RACK-05](changes/2026-12-21-rack-ui.md) |
| 用历史期望生成“当前”映射，未规划插入没有颜色 | 分开核对规划、硬件观测、期望及已应用版本。用旧期望 A、新上报 B 检查最终载荷和 3.8 后的生效值。用无规划端口验证红色与恢复。[RACK-04](changes/2026-12-21-rack-live.md) |
| 放宽一种端口状态时把它并入“必须空 UID”的分支，v3 的非法插入（ILLEGAL + UID）被判未知并丢失卡号 | 同一原始状态按 UID 空/非空分别枚举后再改映射。单测只覆盖新增形态会漏掉既有形态，必须跑 PostgreSQL 集成用例；断言写实际展示口径，不写预期中的理想值。[MQTT-V3](changes/2026-12-24-mqtt-v3.md) |
| 跨柜对端被标成可选，或提示显示数据库主键 | 规划占用由活动链路决定。远端设备未加载时用规划返回的设备编码和业务端口号，单测须让主键和业务编号不同。[MR-03](changes/2026-12-21-mib-rack-audit.md) |
| 跨柜规划在单柜接口中漏读或卸载误删 | rack_id 是交换机锚点。所有规划消费者须同时核实面板物理位置，写操作验证旧、新两端事件及失败回滚，实控者另查注册关系。[MR-01](changes/2026-12-20-multi-rack.md) |
| 级联位置与逐台 STATUS 不符 | 校验字段通过后还需核对写库参数。用注册 1、2 后逐台上报 3、5 和地址反序的样本检查数据库、接口及页面。[DTU-35](changes/2026-12-19-status-position.md) |
| 设备管理有地址但级联位置为空 | 设备与端口查询曾读取 confirmed_position，大屏又允许覆盖注册值。按已核实归属行读取 dtu_panels.position，用地址、物理顺序和历史人工值三者不同的样本回归。[DTU-31](changes/2026-12-19-panel-position.md) |
| 全链离线容易被误解为管理口硬件故障 | 以最近在线 STATUS 汇总的采样时间核对 RS-485 状态，避免注册、OTA、过期或掉线前的状态影响排查。区分首个异常位置和已确认故障源。[DTU-34](changes/2026-12-19-first-hop-diagnosis.md) |
| 尾段注册缺报只触发数量告警 | 先分析完整物理链，再区分注册缺报和运行证据。验证同一告警随故障范围变化、样本过期和恢复的行为。[DTU-33](changes/2026-12-19-cascade-interruption.md) |
| 位置明确仍报地址异常 | 注册缺报视图、级联告警与页面都要按 position 处理。用逆序地址、无资产位置、重复位置及旧告警恢复验证。[DTU-32](changes/2026-12-19-position-inventory.md) |
| 非连续地址无法识别运行缺报 | 将配置数量当成了地址上限。用实际成员、汇总与逐台证据核对，独立验证地址 3、5 的两种单台离线方向及全部离线。[DTU-30](changes/2026-12-19-sparse-addresses.md) |
| 数量不符时级联监控没有收到注册信息 | 接收层按数组长度提前拒收了整包。配置数、原始明细数与实际地址应分别记录，按新快照核对，历史资产不能填补本次注册缺口。[DTU-27](changes/2026-12-19-register-gaps.md) |
| 后端作业成功但跳过了 20 项集成测试 | JUnit 条件未启用时 Maven 仍可成功。分库跑 SQL、Spring/Flyway、RFID 和 CAD，检查干净构建的 Surefire XML，核对跳过数与缺失报告。[CI-01](changes/2026-12-13-ci.md) |
| 非 UTC 时区下中断恢复后仍显示未知 | PostgreSQL 无时区时间直接提取 epoch 会与 Unix 毫秒偏移。按会话时区还原时间点再比较，上海时区和 UTC 均需回归。[V17 证据](changes/2026-12-13-trap.md) |
| 将上传 ZIP 过大当作本地磁盘问题 | 整目录压缩会带上忽略文件及依赖。先确认交付产物，源码包从已提交的 Git 生成，资源图片、协议发布副本和本地依赖各有用途。[部署包记录](changes/2026-07-26-deployment-source-package.md) |
| 部署脚本在探测失败后仍返回成功 | Compose 负责解析环境文件和依赖就绪。部署结果以应用完成初始化、Nginx 回送预期版本和脚本退出状态为据。[本轮变更](changes/2026-11-29-cloud-deployment-and-governance.md) |
| 五页原型先在本机浏览器试验，用户随后指定云端验证 | 交付对象是运行在云端的容器。验证以部署后的访问入口、连接、权限和设备结果为准，单独记录前期试验、CI 及现场结果。[部署验收](DEPLOYMENT.md#云端验收) |
| 把 MQTT 规范外字段当作必验字段 | DTU 可追加未定义字段。先查协议及版本，规范字段须支持；未定义字段不参与投影，原始报文仍可追溯。[兼容改动](changes/2026-11-24-mqtt-unknown-fields.md) |
| 将指令已发布或状态摘要当作设备响应 | 发布、等待、响应是独立阶段。展示实际 Topic 和完整关联 JSON，检查身份、命令及消息 ID；JDBC 绑定曾有占位符与参数数目不符，需用数据库回归检查。[回包修复](changes/2026-11-28-mqtt-control-test-responses.md) |
| 从 MQTT 回调接收日志推断设备已恢复在线 | 按报文 ID 查收件箱处理结果，再核对 DTU 状态、离线原因和最后状态时间。无时间戳的遗嘱使用接收顺序，真实心跳按设备时间排序。[心跳恢复](changes/2026-12-01-cad-resource-dtu-recovery.md) |
| 从观测信号推断精确跳线或端口身份 | 交换机 SNMP 不识别 RFID UID，观测 ifIndex 也不是配置端口的标识。配线架 UID 与平台期望比对，交换机显式绑定用于独立端口诊断。[链路核验](decisions/ADR-034-panel-rfid-ledger.md) · [端口边界](decisions/ADR-027-switch-configured-observed-port-boundary.md) |
| 从分支名、镜像标签或现场诊断推定生产版本 | 分开记录远端提交、测试对应提交与现场部署三组证据。用已授权现场记录核对版本、镜像 ID、Flyway、容器状态和配置版本。[生产证据](DEPLOYMENT.md#生产基线只读取证) |
| 混用历史 migration 与运行 Schema | 历史迁移及旧库结构只供追溯。空库用 `final-schema` 的单一 V1，发布后的变更追加版本。[Schema 基线](decisions/ADR-033-reset-to-single-final-schema.md) |
| 高分辨率样张端口集中在 X=1000 或 Y=120×U | 禁用的 el-input-number 挂载时仍可能按临时上限回写。等样张像素尺寸就绪再挂载，回归时让表格先于图片返回，核对绘框和保存请求。 [复现](changes/2026-12-12-device-panel-port-editor.md#加载期间坐标截断) |
| 面板图换版后热区仍按旧坐标或识别顺序复用 | 样张验收同时核对源图像素、丝印编号、热区位置和原有端口 ID。以实际样张标注或人工确认校正位置，漏识别的已保存端口留待核对。 [设备样张回归](changes/2026-12-12-device-panel-port-editor.md) |
