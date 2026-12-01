# CAD V2 验收整改追溯

整改基线为 `ce0798fa90713d019ce43ecb56d537ef488842d0`。任务委托记录的原验收汇总为 PASS 98、PARTIAL 116、FAIL 23、DEVIATION 3、UNVERIFIED 40。当前可用材料是任务委托、仓库变更记录、实现及回归清单。独立验收原件 `2026-12-01-cad-v2-independent-acceptance.md`、E01–E13 脚本、280 项逐项矩阵、原设计正文及现场 DXF 未在工作区取得。以下为整改证据索引，原矩阵各条保持原有验收状态，缺失项保留 UNVERIFIED。 [原 V2 变更记录](2026-12-01-cad-recognition-v2.md) · [仓库回归清单](../regression/cad-building-import.md)

## 原缺陷与复验

| 原项 | 当前整改及证据 | 状态与剩余工作 |
| --- | --- | --- |
| D01 | CAD 镜像基础层执行旧 `wget` 探针返回 127。Compose 改为 Python 标准库探针，检查 V2 版本、ASCII/Binary DXF、DWG 和 CPU 单执行槽。在实际 Linux Compose 启动中，CAD 服务进入 `healthy`。 [探针](../../cad-converter/cad_engine/healthcheck.py) | 启动缺陷已修复。目标全栈 Compose 和资源压力测试仍待验收 |
| D02 | 整图结果按执行令牌保存，存量房间、信息点、人工补录、跳过和绑定不再整体删除。差异按图分新增、变化、冲突、未检出、不变。局部新增在应用事务中复核键、句柄及编号冲突。 [持久化及差异](../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java) · [报告](../../frontend/src/components/CadRecognitionReport.vue) | PARTIAL。整图差异的人工应用、新图框及新增楼层的版本切换、资产/管线差异，以及跨图几何与绑定对照仍需闭环。当前有存量图纸时，重新划分产出新执行报告 |
| D03 | 复核和补录从主图百分比与图框上下界换算当前楼层坐标。非当前主图的候选保留来源并清除过期楼层坐标。真实 PostgreSQL 测试校验百分比变更、楼层坐标与原始证据同时回读。 [坐标持久化](../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java) · [数据库复验](../../backend/src/test/java/com/smartpatch/panel/service/CadUploadPostgresTest.java) | PARTIAL。房间多边形配准、主辅图双向重投影、不同配准版本的历史回读及正式发布位置待完整复验 |
| D04 | 保存和发布均校验有效点、顶点数、闭环、退化/重叠边、面积、自相交、孔洞越界、接触、相交和互含。受控旧版回归确认原实现接受外部孔洞。 [校验](../../backend/src/main/java/com/smartpatch/panel/service/CadRecognitionData.java) · [发布入口](../../backend/src/main/java/com/smartpatch/panel/service/CadPlanPublication.java) · [测试](../../backend/src/test/java/com/smartpatch/panel/service/CadImportReviewTest.java) | 确定性缺陷已修复，历史业务发布演练待验 |
| D05 | 别名路径增加原图块变换校验，矢量尺寸不合格的候选不会进入图像归一化。缓存含实际尺寸及变换信息。新提取的图例与未知组保存示例的 CAD 尺寸。允许与禁止旋转、缩放、镜像的组合均有受控用例。 [匹配](../../cad-converter/cad_engine/symbols.py) · [测试](../../cad-converter/test_app.py) | 确定性缺陷已修复。历史以归一化几何保存且禁止缩放的模板需按原图重取尺寸。跨单位模板及现场误识别率待验 |
| D06 | 真实路线端点接入另一线段中部形成三度节点。无连接证据的内部交叉保持独立。局部识别以 Shapely 做相交判断并裁剪管线和局部拓扑，完整保留房间几何。受控用例验证明确端口路径和跨选区线路。 [拓扑](../../cad-converter/cad_engine/topology.py) · [选区](../../cad-converter/cad_engine/pipeline.py) | 确定性缺陷已修复。多专业、跨图及跨楼层规划线路现场验收仍开放 |
| D07、D08 | 独立报告原条目未取得。离线诊断和标注评测的工具入口见下文 | UNVERIFIED，等待核对报告原文 |
| D09 | 已记录中间图层、图例/排除区、图块与编号匹配证据、门洞与闭合房间、空间归属、路线与拓扑。详见下文诊断清单 | PARTIAL。任意原始图元学习、设计院/工程作用域、复杂墙体及立面 U 位、多来源对齐与批量复核仍有实现缺口 |
| D10 | 同令牌自动启动上限 3 次。转换进程组继承互斥租约。监督进程消失时子进程监视父进程并终止本组。长时间无心跳以取消文件禁止迟到请求启动，同一租约继续约束真实执行槽。工作盘低于 256 MiB 拒绝启动或终止计算。 [监督](../../cad-converter/app.py) · [恢复](../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java) | PARTIAL。重启/OOM、历史产物引用核对与安全清理、现场文件盘保护和组退出观测仍待验 |
| D11 | I29 的 ID、UUID 和目录隔离保留，增加 ASCII 十六进制负例。 [契约](../INTERFACES.md#cad) · [测试](../../cad-converter/test_app.py) | PARTIAL。规则、模板和图层配置字段的完整强类型与保存快照、生产调用链的正式契约验收待办 |
| D12 | 局部报告置信计数与筛选后候选口径对齐，独立输出每图置信/证据统计、评测精确率、召回率、F1 和归属准确率 | PARTIAL。原矩阵的解析覆盖率定义、批量联动与报告完整性待核对。真实数据数值保持 UNVERIFIED |
| D13 | Spring 事务在持久化原图前以 PostgreSQL 事务锁预留队列。容量 1 的四个并发请求得到一个成功及三个 503。复验只存在一条任务、一条排队记录和一个文件。注入任务入队约束失败后，事务及此次目录回滚。 [入队](../../backend/src/main/java/com/smartpatch/panel/service/CadParseQueue.java) · [真实 PostgreSQL 16 测试](../../backend/src/test/java/com/smartpatch/panel/service/CadUploadPostgresTest.java) | 确定性缺陷已修复。应用被强制终止时的孤儿文件保留策略并入 D10 |

## D09、D11、D12 后续核对清单

| 任务委托中的能力 | 当前证据及关闭条件 |
| --- | --- |
| D09 · 复杂图元、模型/图纸空间、视口、字体、XREF | 现有视口及块展开用例延续。需要实际嵌套块/裁剪、变形图元、专用字体及参照图，逐布局对比结果和未支持图元诊断 |
| D09 · 多专业图层与模板、图例/材料表、任意框选、跨图学习 | 现有图例/未知组的模板几何保留 CAD 尺寸。仍需任意选区直接提取图元、设计院和工程作用域、跨图批量运行，以及复杂表格完整提取与排除验证 |
| D09 · 非标准及无编号点、墙与门窗、房间归属 | 现有证据保留多端口和未编号候选。使用逐专业人工标签验证非标准符号、配对冲突、墙两侧语义归属、孔洞及门窗补边 |
| D09 · 机柜立面、设备位置/U 位、设备及规划连接 | 现有局部路径和两端证据用例通过。仍需立面布局/单位和设备排列提取，跨楼层有效连接、设备候选绑定和正式规划 Link 的事务及回滚复验 |
| D09 · 配准及多来源融合 | 现有手工三点和服务端楼层坐标计算继续使用。仍需跨图残差、建筑版次差异、房间/机柜等多来源冲突与主辅图双向投影 |
| D11 · 接口输入与配置版本 | I29 的身份、文件路径及请求约束已记录，后端真实上传、执行和读回通过。需逐接口核对选项、图层和模板字段强类型、配置快照版本、历史兼容及调用方错误提示 |
| D12 · 图表联动、图层、批量复核、差异 | 当前工作台展示整图差异，已有局部新增复核。仍需逐类型定位、冲突/删除/变更选择和安全应用、新图框/楼层版本采纳与不同权限下浏览器回归 |
| D12 · 解析覆盖率、候选与质量口径 | 局部统计按筛选后的候选统计，离线诊断提供逐类型证据。待原矩阵统一分母、覆盖率分类和质量阈值，运行开发与独立验收样本的 V1/V2 同口径对照 |

## 真实工程图纸、诊断及标注

参考原图 SHA-256 `f9d415f5c500e32992511413b105370e1511877ae96162d8785e29d0404a4de0`，23.66 MiB。历史资料记录 V1 和原 V2 均为 553 个逻辑点候选，V2 中 323 个只有编号文字、229 个有图形关联、1 个有引线证据，6 个有归属建议。二层弱电图 0 个、监控门禁图 2 个。这些是以前的候选统计。整改版真实工程效果、精确率、召回率与提升幅度均待原图和标注复验。

在有 `requirements.lock` 依赖的隔离工作区运行以下命令。输出目录使用新的私有路径。

```sh
cd cad-converter
python -m cad_engine.diagnostics /private/input.dxf /private/diagnostic-run
python -m cad_engine.evaluate /private/annotations.json /private/profile.json \
  /private/v1-normalized.json /private/v2-baseline-run /private/diagnostic-run
```

- `inventory.json` 提供原始布局图元分布、展开图元及专业分类。`entities.ndjson.gz` 提供 DXF 句柄、布局、图层、原始坐标、图块路径、属性、几何与文字。
- `diagnostics-NNN.json` 和同名 SVG 按图框、楼层和专业提供原始/筛选分布、图例区域、模板匹配、未知组、墙段与门洞补线、拒绝多边形统计、房间与点位、配对拒绝样例和拓扑边。`result.json` 补充配准、全图问题及阶段性能。通过源实体句柄返回原图定位。
- 人工标注使用单独的 JSON。顶层 `sourceSha256`、`purpose`（`development` 或 `acceptance`）和 `sheets`，每图记录图纸键、楼层、专业、图框和人工专业图层分类。`objects` 按 `rooms`、`symbols`、`points`、`assets`、`routes`、`connections` 记录人工对象。对象 `id` 在各类内唯一，`position` 和 `geometry` 使用 CAD 原始坐标。物理符号和资产填 `category`，逻辑点填 `code` 和可选 `symbolId`、`roomId`，连接填写 `endpoints=[[设备,端口],[设备,端口]]`。在源 CAD 或 SVG 上核对，人工填写真值及证据句柄。一个符号的多个逻辑点分别标注并共用 `symbolId`。未标注的一类省略键，确认没有对象的一类写空数组。
- 评测需要独立配置 `minimumRoomIoU`、`pointToleranceCad`、`routeToleranceCad`。报告同时提供已匹配点的归属准确率及对全部已标注点的归属准确率。V1 需从其独立离线产物整理为同一原图哈希及人工核定的图框键，推理归一化文件用 `sheets[图框键][类别]`、`position/geometry` 等同一坐标字段。原设计中的最终验收阈值等待原件核对。
- 私有标注任务：先核对参考图十张专业图及二层真实点位，记录专用字体和 XREF。逐专业核对未知组、房间/孔洞、符号与编号一对多关系、机柜与 U 位、实际管线及连接证据。另选独立项目的不同 DWG 版本和规模作为最终验收样本。原图、字体、标注和中间成果保留于授权私有位置。

## 设计偏差、Linux 与生产切换

- I29 保留严格契约并补记接口规范。真实 Java → Python 调用已以标准任务 ID、UUID 和共享目录完成上传、重识别及结果回读。原矩阵中的偏差状态待原件核对。 [调用链](../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)
- F113 受控 DXF 给同一符号的属性、块内文字、引线分别设置 D1、D2、D3。当前 D1 与 D2 归在同一符号并使用块内关联，D3 独立保留为 `LABEL_ONLY`。保留现有优先级。待确认原设计预期及证据冲突时是否丢弃、并列或提交复核。 [冲突用例](../../cad-converter/test_app.py)
- T27 保留旧引擎代码 `03c5e21437c09753722819905eb7b239bfdac300` 供离线对照。当前未取得目标旧镜像及数据库/上传目录备份。生产切换前锁定旧镜像摘要，在隔离库做整套备份、V1→V2 升级、业务回归和同点恢复。回滚需用相同切换前时点的数据库备份和上传目录，与旧镜像一同恢复并复验。旧版尚不具备正式退役条件。
- 本地完整回归在 JDK 17、Node 24 和 Python 3.12 完成。Java 498 项通过（含真实 PostgreSQL 16.16），前端 145 项通过并构建成功，转换器 25 项通过。Cloud 检出的静态面板资源权限已按仓库测试要求在本地更正。保持原测试及断言，上传测试更新了队列满时旧的遗留任务期望，改检验拒绝前未提交任务。
- 目标现场执行 `docker compose exec -T cad-converter python -m cad_engine.runtime_check --require-resource-limits --dwg /private/sample.dwg`。工具走实际转换 HTTP，记录 `cpu.max`、`memory.max`、CPU/内存数据、各格式时长和单执行槽/运行取消。当前 Cloud rootless Docker 无容器 cgroup 调度，实际探测为 2 CPU 配额及 8 GiB 内存。目标 2 CPU/4 GiB、OOM、进程组确认及多用户真实工作负载验收仍开放。
- 切换前还须在隔离部署中完成历史复核保护、发布事务回滚、正式规划 Link 和设备身份限制、MQTT/SNMP/告警并行、存量已发布数据回归，以及全部 280 项矩阵复验。当前没有生产切换依据。 [部署操作](../DEPLOYMENT.md) · [回归清单](../regression/cad-building-import.md)

隔离 Linux amd64 构建使用锁定的 Python 依赖、已核对 SHA-256 的 LibreDWG 0.13.4 源码及相同服务代码。Cloud 环境构建使用临时 Dockerfile，代理 CA 只在构建中挂载，LibreDWG 以 `-O0 -g0` 编译以适应本机磁盘。镜像 `sha256:0b09d8a9e23474459d71ac2e47c33f8ddd49fc4f8149306e0bfd26c781ced9fa` 仅用于隔离实测。CAD、PostgreSQL 16.16、Redis 与 Mosquitto 进入 Compose 健康状态。Java 17 后端作为 Linux 进程启动，空库 Flyway 应用 V1、V2。前端静态构建通过。

| 实际请求 | 文件大小 | HTTP 耗时 | 识别报告峰值 RSS |
| --- | ---: | ---: | ---: |
| 受控 ASCII DXF | 15,698 B | 2,869 ms | 148.11 MiB |
| 受控 Binary DXF | 13,683 B | 2,628 ms | 148.49 MiB |
| LibreDWG 样本 R2000 | 24,028 B | 2,431 ms | 141.90 MiB |
| LibreDWG 样本 R2018 | 19,848 B | 1,818 ms | 143.00 MiB |

单槽实测在一个受控 DXF 运行时第二请求返回 503，取消第一请求返回 409，随后再次提交第二请求返回 200。容器配置值 `NanoCpus=2000000000` 及 `Memory=4294967296`，实际 cgroup `cpu.max=200000 100000`，`memory.max=8589934592`。`usage_usec` 在本轮请求区间增加 20,588,653，`memory.peak=8597209088`，`oom_kill=0`。这些是 Cloud 环境聚合计数。`--require-resource-limits` 因真实内存上限不符返回 2，目标资源验收保持 UNVERIFIED。

隔离 HTTP 复验提交真实 DXF，经 Java 队列、转换请求、共享文件及 PostgreSQL 入库。整图重识别后同一自动点位及手工补录房间的数据库 ID 均保留。复核外部孔洞返回 400，复核版本保持原值。保存有效边界并明确绑定房间后，受控任务发布成功，再次解析返回 409。数据库与上传文件演练使用 `pg_dump`、`pg_restore` 和 tar，在另一个隔离库和目录恢复 1 个任务、2 个执行批次、1 个房间、1 个点位，恢复的原图 SHA-256 与上传一致。 [HTTP 复验脚本](../../scripts/cad-v2-http-review-smoke.py)

在隔离库对另一楼栋注入点位写入约束失败。发布返回 500，正式楼层、房间、点位、规划图层、发布批次统计保持 `1|1|1|1|1`，待发布任务仍为 `READY_TO_PUBLISH`。复验后移除了注入约束。该测试覆盖基础资源事务，正式规划 Link 与设备资产的独立现场验收仍开放。

临时重建 CAD 容器并将执行超时设为 1 秒，运行真实 29,400 条线段的受控 DXF 后返回 504，写入终态，容器 `/proc` 中剩余识别进程为 0。恢复默认配置后服务重新健康。另用隔离 PostgreSQL 的 V1 候选、预览和任务状态演练 V2 增量升级。草稿的确认标记和 `12.5/34.5` 坐标保留，已发布任务仍为 `PUBLISHED`，原运行中任务进入可重试的 `FAILED`。从升级前转储恢复到另一空库时，草稿、预览引用及升级前状态均回读一致。
