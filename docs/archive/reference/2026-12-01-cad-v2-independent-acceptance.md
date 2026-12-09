# CAD Recognition Engine V2 独立交付验收

> 2026-12-09 归档，原始版本 `5170bac`。首轮验收和 280 项矩阵描述旧基线，现行复验状态见 [整改追溯](../../changes/2026-12-01-cad-v2-remediation.md) 和 [任务台账](../../TASK_BOARD.md#cad)。


## 1. 验收决定与基线

**结论：未通过完整交付验收。** 工程分支已将旧解析器从日常执行路径移除。正式退役和生产上线的验收条件仍有缺口。

| 结论维度 | 判定 | 依据 |
|---|---|---|
| 设计实现完整性 | FAIL | 整图复核保留、坐标一致性、几何复核和部署入口有明确缺陷。部分算法与新流程只实现了子集 |
| 技术选型一致性 | PARTIAL | 指定组件都出现在实现中。ezdxf、LibreDWG、Shapely、NumPy、SciPy、OpenCV、NetworkX、FastAPI、Pydantic、PostgreSQL、Vue 和 OpenLayers 均有真实调用。Compose 有交付定义，镜像健康检查存在启动阻断 |
| 架构一致性 | PARTIAL | 保留原拓扑和业务职责，转换器独立、CPU 路径、无数据库写入及新消息队列。运行协议、重识别、存储与恢复存在未经确认的实现差异 |
| 实际功能有效性 | FAIL | 三种格式、真实输出、排队与部分发布有效。实测无效房间边界可保存、坐标失配、重识别清除确认、局部漏选和禁缩放模板误接受 |
| 测试充分性 | FAIL | 657 项现有自动化通过。多个真实入口反例仍可复现。标注集、发布资产类型、容器约束及现场业务回归证据不足 |
| 生产部署就绪性 | FAIL | 健康探针依赖最终镜像未供应的命令。尚无目标 Linux 容器的 CPU、内存超限、重启与稳定性验收 |

验收对象是本地、远端跟踪和 GitHub 分支一致的 `ce0798fa90713d019ce43ecb56d537ef488842d0`（`fix/cad-recognition-audit`）。对照旧引擎使用其父提交 `03c5e21437c09753722819905eb7b239bfdac300`，远端 `main` 的对照检查为 `1896776b8f602e05871a7417d4fa2a2ffa820168`。开始时工作区干净。采用原始方案 §1–22、T01–T27、指标和用户本次验收指令。重新从分享页加载完整正文，正文 UTF-8 SHA-256 为 `6ccdcf198c0272419faf46a6301aa48d143fb0942308cdb94c58e4e8a7515340`。 [原始共享设计](https://chatgpt.com/s/t_6b0d95d828188191aae34ba85c62467f)

用户明确批准的是使用 V2 替换既有 CAD 功能、仅维护一个引擎，以及已有楼栋、复核和事务发布的业务基线。ADR-028 中原有文件格式和执行限制由 V2 方案更新，楼栋容量及资产写入约束继续适用。审批证据中未见对逐图重识别、仅追加差异、HTTP 结果包/线路语义调整、保存范围及退役验收先后顺序的单独确认。实现变更记录用于核对开发时决策。原始设计和现有测试均保持原样。 [ADR-028](../../decisions/ADR-028-building-multi-floor-dxf-review-publish.md) · [开发记录](../../changes/2026-12-01-cad-recognition-v2.md)

## 2. 实际架构与差异

```mermaid
flowchart LR
    UI["Vue3 / OpenLayers 工作台与楼栋台账"]
    B["Spring Boot CAD Controller / Service"]
    Q["PostgreSQL 执行表 / 识别快照 / 人工候选"]
    C["FastAPI + 文件锁 + 单识别进程组"]
    P["LibreDWG / ezdxf / 矢量、局部图像、空间分析"]
    F["共享目录 / 原图、运行状态、几何 JSON、SVG"]
    D["PostgreSQL 正式楼栋、资产和规划"]
    UI -->|HTTP / 轮询 / 人工确认| B
    B <-->|原子 claim / 版本检查| Q
    B -->|V2 JSON / 同令牌重试| C
    C --> P
    P -->|原子写入结果| F
    B <-->|读取并校验 / 发布 SVG| F
    B -->|单事务发布| D
    UI -->|现有公共上传路径读取 SVG| F
```

设计中的独立 CPU 容器、现有前后端架构和 PostgreSQL 持久化队列均有对应模块。计算进程通过文件交接数据，未发现直写数据库、第二引擎、GPU、LLM、VLM、训练框架或新增消息队列。Compose 健康门槛与实际镜像缺失依赖冲突。转换器以多个扁平 Python 模块归并设计子目录，已实现功能仍可定位。去重、图例、拓扑和空间语义的行为偏差由矩阵逐项判定。 [应用入口](../../../cad-converter/app.py) · [任务生产入口](../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java) · [Compose](../../../docker-compose.yml)

设计中的 32 MiB 返回限制拆成主响应及每张图几何文件的各自 32 MiB 上限。内部协议要求数字字符串任务 ID、UUID 令牌和特定输出目录。原设计展示的业务 ID 和普通令牌示例无法通过校验，现行 Java 客户端与 V2 互通。识别报告、模板、待发布资源的新接口采用既有授权边界。逐图局部识别实际执行整张选中图的主要分析，最后用百分比和图层过滤结果。已确认记录在局部追加流程保留，整图流程则重建当前候选。

| 原始架构边界 | 实际差异及状态 |
|---|---|
| Spring Boot、Vue3/OpenLayers、PostgreSQL，转换器通过共享文件交付 | 业务层与计算层如上。既有 Redis、MQTT 未被用于 CAD 调度。此边界 PASS。 |
| 独立 CPU 容器，启动检查与 2 核/4 GiB | Dockerfile 采用 bookworm slim，Compose 写了限额；健康检查调用镜像不具备的命令，部署定义 FAIL，实际资源 UNVERIFIED。 |
| 持久化 FIFO、单次运行与取消/恢复 | 执行层加数据库部分唯一索引、advisory lock 和共享根文件锁。同根运行有效；超限上传残留与长期失联使完整调度 PARTIAL。 |
| 稳定输入和结果协议、以文件引用传输大量几何 | 主 HTTP 结构可运行，身份和目录条件更严格，属 I29 DEVIATION。嵌套校验及全部成果大小边界 PARTIAL。 |
| Backend 审查、发布，转换器无业务写权限 | 实测隔离候选、事务回滚和发布。整图回写丢失未发布已确认数据，复核数据保护 FAIL。 |
| 矢量图元优先，OpenCV 辅助，业务证据与物理台账隔离 | 双识别分支确实走通，违反尺度策略、分支拓扑缺漏和文本候选过多使完整识别功能 FAIL。 |
| 保留旧业务并在达标后退役旧引擎 | 正常链路单引擎。缺上线和质量证据便已移除旧执行代码，T27 为 DEVIATION。 |

## 3. 技术选型、锁定及使用证据

Python 依赖顶层精确版本见 `requirements.txt`，`requirements.lock` 含传递依赖及 SHA-256，Docker 使用 `pip --require-hashes --only-binary=:all:`。本次复核实际安装元数据和正在执行的链路。许可证表是技术审计。镜像分发还需核对最终产物的完整第三方清单和授权材料。 [依赖和构建](../../../cad-converter/requirements.lock) · [Dockerfile](../../../cad-converter/Dockerfile)

| 组件与实际版本 | 源码及实际职责 | 实际验证及差异 | 许可证和交付风险 |
|---|---|---|---|
| ezdxf 1.4.5 | `ingestion.load:36 → entities.Drawing:121 → rendering.render:27`。读图、审计、展开、几何及 SVG | E02/E03/E06。领域分类为项目算法，异常恢复与复杂视口覆盖另计 | MIT，随再分发保留声明。字形依赖另列 |
| LibreDWG 0.13.4 | `ingestion.load:46` 独立 `dwg2dxf`，作为解析进程组子进程；Dockerfile 2–17 固定源包 SHA，复制源码和 COPYING | E02/E08。2000–2018 六个公开版本样本通过，异常个案未知边界 | GNU GPL-3.0-or-later。核对对应源码、构建材料、NOTICE 和交付方式 |
| Shapely 2.1.2 | `sheets.SpatialSheetIndex:207`、`spaces.detect_rooms:99`、`RoomIndex:215`、`topology:19` | E02/E06 有多边形、空间归属和线索引。复核写入使用 Java 自定义几何校验，丢失内外环约束 | BSD-3-Clause，GEOS 二进制及许可证另核对 |
| NumPy 2.4.2 | `symbols.sample:106,shape_distance:165` 与 `registration.transform:23`，向量、主轴、SVD | E02/E06，有生产调用。数值正确性单独按配准场景验收 | 头部 BSD-3-Clause，wheel 元数据还列 0BSD/MIT/Zlib/CC0-1.0。核对 BLAS 等传递组件 |
| SciPy 1.17.1 | `symbols.associate_labels:401` 的 cKDTree、`linear_sum_assignment`，`spaces.oriented_wall_corners:53` 与配准邻域 | E02/E06，实图返回 229 个最优关联，算法歧义和复杂簇另计 | BSD-3-Clause 主许可，检查 wheel 附带数值库 |
| OpenCV Headless 4.13.0.92 | `symbols.raster:154 → match_glyphs:368–394`，96×96 局部栅格、变角变尺度 `matchTemplate` | E07 实际得到 IMAGE_TEMPLATE，同时证实违反禁缩放选项。输入是候选矢量栅格，当前没有整图光栅搜索 | Apache-2.0。核对 wheel 第三方条款和 NOTICE。[OpenCV 许可](https://opencv.org/license/) |
| NetworkX 3.6.1 | `topology.topology:19` 构图，110–111 连通性与最短路径。也用于符号匹配分组 | E06，交叉和 T 型反例均实际走图算法。正向规划最短路与跨层效果未验证 | BSD-3-Clause，保留版权声明 |
| FastAPI 0.135.1 | `app.py:27,188–226` HTTP、流式限额、文件响应；Uvicorn 0.41.0 | E02/E08。在线进程实际响应并调用解析器 | MIT；Uvicorn BSD-3-Clause，包含 Starlette 等传递依赖 |
| Pydantic 2.12.5 | `contracts.ConvertRequest:62,Result:76`，`app.convert:197`、`worker.main:14` | E02/E08。顶层和区域受控，多个嵌套数组采用 `dict[str, Any]`，无完备字段校验 | MIT，核对 pydantic-core |
| PostgreSQL 16.9 | `CadParseQueue.enqueue:43,claimOrResume:86`、V1/V2、`CadImportService.publish:318` | E02/E04/E05，真实迁移和事务。Compose 使用浮动大版本 `postgres:16-alpine` | PostgreSQL License，官方镜像及底层组件另核对。[PostgreSQL 许可](https://www.postgresql.org/about/licence/) |
| Vue 3.5.35 与 OpenLayers 10.9.0 | `package-lock.json` 精确版本及 integrity；`CadImportPage.vue`、`CadDrawingViewer.buildMap:119`、`configureInteraction:58` | E09 实际浏览器读真实后台。界面存在单图辅助和要素选择能力限制 | Vue MIT，OpenLayers BSD-2-Clause。核对生产前端传递包 |
| Docker Compose | 源码 `docker-compose.yml:140–164`。运行版本未固定，Python 3.12 slim 和 PostgreSQL 镜像使用 tag | E10 追溯基础镜像、最终层安装和依赖关系。未执行容器启动及资源压测 | Compose Apache-2.0，Docker Desktop 订阅条款和镜像许可分开核查。[Compose 许可](https://github.com/docker/compose/blob/main/LICENSE) |

GPL 交付检查点是 GNU 可执行程序对应源码、构建对应关系、许可证及镜像发布流程。进程隔离和附带源码是当前技术实现的一部分。源包实测构建本机版本为 0.13.4。 [GNU LibreDWG](https://www.gnu.org/software/libredwg/)

## 4. 关键发现与修复任务

| 编号 | 级别 | 证据与业务影响 | 修复及复验 |
|---|---|---|---|
| D01 | 发布阻断 | `docker-compose.yml:160` CAD 健康探针调用 `wget`，Backend 等待健康。最终镜像 Dockerfile 20–28 没安装它；实读 Docker Hub 的 amd64、arm64 基础镜像层，均无 wget，wget 缺失会使探针执行失败，命令末尾的 `|| exit 1` 令健康检查退出 1。Linux 最终镜像启动未执行 | 用 Python 标准库请求带版本和能力检查的探针，或在最终层明确安装。两个架构重新构建并运行 Compose 依赖检查 |
| D02 | 高 | E06 整图重识别前一条人工确认，成功后确认为 0；`CadImportService.saveParseResult:521–525` 删除五类当前成果，再写新候选。历史业务已发布任务受拒绝重识别、本缺陷影响的是未发布已确认成果 | 保留按运行版本的候选和已确认对象，构造基于稳定来源 ID 的增删改差异；用同图和改善识别模板验证保留确认 |
| D03 | 高 | E06 点位保存后 `xPercent 30→41`，`sourceX=300` 合理保留，`floorX=300` 和版本不变。楼层坐标、显示与发布可互相矛盾 | 服务端以明确坐标空间持久化编辑后的 floorX/Y 与有效转换版本，验证主图/辅图互换、版本快照及发布回读 |
| D04 | 高 | E06 PUT 保存外环外侧的内环返回 200，回读后 Shapely `is_valid=false`。`validateRing:313` 仅逐环。可保存并使用错误面积、边界和归属 | 复核写入采用完整多边形拓扑校验，检查内环包含、相交、顺序与跨层，加入真实 HTTP 事务拒绝测试 |
| D05 | 高 | E07 40:2 形状在模板明确 `allowScale=false` 时仍由 `IMAGE_TEMPLATE` 接受。矢量分支按原尺度拒绝，图像分支再次归一化两边轮廓 | 全阶段统一绝对尺寸/旋转/镜像政策。用禁用、启用及正负容差成组测试 |
| D06 | 高 | E06 T 型端点接主线中部仍为两个管线分量（含独立交叉线时共 3 分量），节点无三度分支。局部范围跨越管线且不含顶点时返回 0 条 | 有证据的端点接线段应投影并分裂；留存无证据交叉独立。局部结果采用几何相交裁剪，验证规划路径正反例 |
| D07 | 高 | 参考图 323 个点仅文字，229 个标签与图层几何相关，1 个引线，全部 LOW。真符号成功样本存在，当前工程图没有证据达到精确率或召回率目标 | 冻结独立标注集和分专业取样，提取设计院模板，区分图形确认与文字候选，按原阈值核准 |
| D08 | 高 | 原设计要求达标后正式退役。V2 已删除旧路径，技术切换先于质量和容器验收，缺少批准改变此顺序的依据 | 保持单引擎源码约束，保留旧版发布工件和数据备份供离线对照与回滚。达标后批准生产切换 |
| D09 | 中 | 作用域只支持全局/楼栋。框选复用已产生的符号/未知分组，任意图元学习与跨图整组重识别未落实。报告只应用新增项，已有项变化没有差异选择 | 增加按工程模板绑定、授权范围、任意框选原始几何、跨图组重跑与可选择的变更合并 |
| D10 | 高 | `CadImportWorker.unavailable:137` 与 `CadParseQueue.claimOrResume:86` 对同一 RUNNING 重试；长期失联缺少确认停机后的恢复上限、分级终态及人工驱逐。产物目录保留，未见累计容量回收策略 | 增加可证明租约与进程终止的恢复协议，记录每次尝试和周期；为旧任务产物定保留策略 |
| D11 | 中 | 内部协议嵌套部分未强校验，配置快照缺识别选项和进程资源。运行状态使用图纸级报告，HTTP 传输失败的详情依赖日志 | 强类型契约、只读版本能力、入队配置快照及重启对比测试 |
| D12 | 中 | 图层分类、标注框、立面排列、通用表格解析、跨层拓扑和融合都具有子集。图元索引与渲染存在捕获后继续的分支，覆盖率反映解析计数而非所有图元渲染/业务语义 | 按矩阵逐项补齐语义证据、异常归档、冲突量和独立标注；对大文件测试最坏复杂度 |
| D13 | 中 | 满队列上传返回 503。E11 后读 PostgreSQL，作业 15 仍为 UPLOADED，没有任何 cad_parse_runs 行。Controller 在排队事务前已存源文件和任务，客户端失败后看不到该作业 ID | 原子化队列容量预留与任务创建；失败时处置文件，或显式返回已创建的可重试作业。并行压力下核对 DB、目录与响应 |

基础镜像审计时实际读取 Linux amd64 digest `sha256:1475c4f5b6bcb7d35e57661d6f5d7429ec4041275633c15f2b49350ac898276d` 与 arm64 digest `sha256:209c477b2d5268b578d813ae5a4668682b55252a5b32ad1148dd49e937119101` 的 OCI 层。上游 Dockerfile 内 wget 用于 Python 构建，构建包随后清理。仓库健康检查错误属于可定位的交付输入缺陷。 [Python 基础镜像构建文件](https://github.com/docker-library/python/blob/master/3.12/slim-bookworm/Dockerfile) · [仓库最终层](../../../cad-converter/Dockerfile#L19) · [健康检查](../../../docker-compose.yml#L159)

## 5. 核心算法真实性

下表中的复杂度是按实际循环、数据结构及上界推导。它用于定位增长风险。范围分别为单图或单执行记录，变量 N 为图元数，G 为符号候选数，T 为模板数，V/E 为图节点和边，K 为候选交集数。

| 算法及入口 | 输入、执行及参数 | 输出、异常与计算风险 | 结论和运行证据 |
|---|---|---|---|
| A01 图块语义与标准化。 `ingestion:36 → Drawing.read:133 → expand:141` | ezdxf 执行 ASCII/Binary 标准读取，DWG 先转换。递归块、属性、路径、旋转和符号来源。默认 20 层和 200 万实体 | 线段、路径、坐标和来源；图元跳过按类型计数。高倍展开及跨图副本占用内存，常用路径近似 O(N)，曲线成本还依赖顶点数 | E02/E03 和嵌套用例证实非空。复杂镜像/视口、恢复和外参待单独量化 |
| A02 图例与符号。 `pipeline:109 → symbols.exclusions:293` | 根据图例层和表头区域，对候选图形与文字进行近邻配对。文字语义、阈值和约束由项目提供 | 图例候选和对应证据；多列材料表及稠密重叠可错配。邻域索引接近 O(G log G + K)，保留表头与候选循环开销 | E01 图例 fixture 提取非空。原图图例 10 条（沿 5 层重复出现的两种描述）属检测结果；质量 UNVERIFIED |
| A03 矢量匹配。 `symbols.gather:214 → sample:106 → shape_distance:165 → match_glyphs:335` | 邻接几何聚合，采样每条路径最多 24 点、至多 32 路径；NumPy 主轴与旋转，cKDTree 双向距离。接受阈值 0.09、领先 0.021；矢量预算 24,000 | 返回实际几何及模板证据。碎线合并和遮挡仍可能错配；主要比较 G×T，受预算约束 | E01 旋转缩放的矢量用例通过；缺工程符号分布基线 |
| A04 OpenCV 图像。 `symbols.raster:154 → match_glyphs:368` | 96×96 等大小栅格，15°步长，尺度 0.85/1/1.15；可镜像，`TM_CCORR_NORMED` 阈值 0.79、领先 0.05、2,500 次/图 | 返回 IMAGE_TEMPLATE。固定大小栅格适于较小局部比较。禁用缩放时两边仍独立归一化 | E07 真实触发且比值 20:1 仍接受，FAIL |
| A05 空间索引。 `sheets.SpatialSheetIndex:207`、`symbols.gather:214`、`spaces.RoomIndex:215` | Shapely STRtree 几何包围盒、真实距离查询；SciPy k-d tree 文字/端点/控制点查询 | 候选集。预处理通常 O(N log N)，重叠最坏可接近平方。索引查询后的候选仍有几何与语义过滤 | E01–E03 实际执行，未做稠密最坏压力 |
| A06 断点与门洞。 `spaces.oriented_wall_corners:53,door_bridges:73` | 聚类端点。房间缝隙容差为图幅对角线×0.00012，门图元局部候选有范围与长度门槛 | 输出补线与边界告警；缺门图元、错误门层或对角线比例失配会漏闭合。邻域过密成本 O(K) 增长 | E01 门洞正向通过。真实图记录 4 个发出补桥事件的图纸诊断，几何正确性待标注 |
| A07 房间多边形。 `spaces.detect_rooms:99 → unary_union/polygonize_full/make_valid` | 优先闭合轮廓与 WALL/ROOM_LABEL，按面积和细长比筛选，关联文字和候选相交，墙线限制 65,000 段 | 约束格式内确有外环/内环。未成面产出问题或文字候选；不同文字、区域冲突保留。复杂性取决于线相交及多边形重合 | E02/E03 输出 187 份边界。E06 证明人工编辑校验弱于自动构建 |
| A08 编号分配。 `symbols.associate_labels:401` | 先 ATTRIB/块文字，再 LEADER（不含通用 MLEADER）与候选图。半径对角线×0.022，按距离构成本地分量，SciPy 最优分配。分量上限 120，分数/歧义筛选 0.92/0.10 | 真实关联；大分量直接跳过，无每簇退化诊断。局部矩阵 O(g×l)，分配最坏约三次增长，上限缓解 | E02/E03 229/1 实例。测试达不到现场准确率 |
| A09 空间归属。 `spaces.RoomIndex.locate:221`、`symbols:524–537` | 对角线×0.00045 邻域，包含/引线/显式朝向，存在歧义时留空，不按房间中心强配 | 建议房间 ID 与证据。没有有效边界或 FACING 模板证据时退化；复杂度受邻近房间数约束 | E02 fixture 两点正确关联，实图仅有 6 项建议。墙双侧定量测试缺失 |
| A10 拓扑。 `topology.topology:19,explicit_endpoint_nodes:128` | Shapely 裁剪和 STRtree；对角线×0.00007 端点聚合，显式节点分裂，24,000 段上限。NetworkX 分量和加权最短路 | 输出线、节点、交叉及标注连接。T 型中点分裂失败，跨层仅报告同名竖井。邻边和交叉 O(K)，每条路径查询约 O((V+E)log V) | E01 无标记交叉保留独立。E06 明确分支反例。正向最短路未独立运行 |
| A11 配准。 `registration.transform:23,align:84`、`CadAffineTransform:8` | NumPy SVD 与 cKDTree，轴/柱等构造最多 2,500 控制点，近平移/旋转统一尺度匹配。邻近误差 0.006×图幅对角线，覆盖门槛 72%，残差 0.0025×图幅，近似解歧义检测 | 自动相似变换与残差，人机配准可回退。缺全局对应特征搜索、自动仿射回退及命名建筑版本判断。每种候选约 O(N log M) | E03 同图具有配准数据。Java 仿射单测通过。镜像版本、相似结构和编辑同步参见 D03 |
| A12 去重融合。 `registration.align:84–130` | 分楼层、编号、业务类型，比较百分比距离 ≤1 的同点位，给合并建议；每组 2–12 条 | 同物多源及冲突提示，没生成统一实体；超大组或资产/房间不参与自动融合。每有效组 O(k²) | E03 精确同楼层编号重复额外 4 条。跨专业融合和发布证据 PARTIAL |
| A13 置信与质量。 `symbols:529–558`、`spaces.proof:38`、`pipeline:134,204–218` | 分规则模板、编号、空间证据。高/中/低/未知为离散规则，时间、峰值和覆盖由运行得到 | 候选属性和报告。符号与逻辑点同时计入等级汇总，局部过滤前计数，部分静默跳过。覆盖率分母实际为 recognized+unsupported 计数，有重复及非几何项 | E03 参考图点位全部 LOW，整体报告分布含多类对象。完整候选有效性仍需依据标注 |

## 6. 执行记录与范围

本次环境为 macOS arm64、Python 3.12.13、PostgreSQL 16.9、Redis 7.4.2、Chrome。数据库使用独立集群，两个测试库通过不同 Redis 编号隔离。运行过程不读写生产数据库。所有执行脚本、原始 CAD、测试账号和服务日志在临时目录，仅在本文保留脱敏可复查证据。测试数据中没有现场设备接入。用例失败按观察记录，脚本参数或定位错误修正后重新跑了对应步骤，源码与仓库测试不做调整。

| 证据 ID | 执行及观察 |
|---|---|
| E01 | `cd backend && mvn -B verify` 494 通过、0 失败、0 跳过；`cd frontend && npm test && npm run build` 145 通过、构建成功，保留大包提示；`python -m unittest discover -s cad-converter -v` 18 通过。关键 Python 用例按测试文件原名可定位；Java 使用 `CadImportControllerTest`、`CadImportWorkerTest`、`CadImportReviewTest`、`CadReviewAssistanceTest`、`CadAffineTransformTest`。旧 16 个 Python 测试替换成当前 18 个，其中专门的断开 HTTP 客户端及 Unicode 转义测试不再有同等直接断言；嵌套、复用、裁剪/楼层等多项覆盖迁移到新用例。用例数不是覆盖证明。 |
| E02 | 总链路使用实际 Spring/JDBC/PostgreSQL/FastAPI/Python 进程。参考 ASCII 作业 1，受控 ASCII 作业 2、Binary 作业 3，GNU 自带 DWG 样本 R2000/2018 作业 5/6，及 R2004/2007/2010/2013 作业 23–26，全部入库为待复核。格式错误上传 400，匿名 CAD 队列 401，两个管理员身份实际可用。基本语义 fixture 有一房间多边形、两点归属、一机柜、两管线、一明确连接标注。两条原始逻辑编号准确对应生成 fixture；四口、镜像和现场工程 DWG 的质量仍需单独验证。 |
| E03 | 用同一实际参考 DXF 对照父提交的旧解析器与 V2，原图 SHA-256 `f9d415f5c500e32992511413b105370e1511877ae96162d8785e29d0404a4de0`，十张新 SVG HTTP 200。指标见 §7。 |
| E04 | 空库启动执行 V1/V2。另通过旧应用实际建 V1 并插入已发布、待复核、运行中的三条隔离数据，然后用 V2 启动真实 Flyway。三个任务状态依次保留 NEEDS_REVIEW、PUBLISHED，原 PARSING 标为 FAILED；reviewVersion 4 和确认坐标 16.7/35.2 保持，旧 SVG 200。 |
| E05 | 作业 2 显式复核，旧版本 PUT 409。通过 PostgreSQL 受控触发器让 ROUTE 发布写入失败，HTTP 500，数过七类正式、批次和绑定表均无残留。移除触发器后发布 1 层、1 房间、1 机柜、2 点和 5 项空间/规划成果，重复发布和已发布任务重识别均 409。拓扑该次选择规划图层 PLAN，未发起正式 CREATE Link。 |
| E06 | 作业 7 通过真实接口复现 T 型线路、局部几何漏选、坐标偏移和整图确认丢失。提交独立外环及外置内环，HTTP 200，几何回读后 `Shapely.is_valid=false`。构造已识别 CAMERA 加设备属性，两个特定设备样本未产生第二个逻辑点；此结果只佐证该输入。 |
| E07 | 作业 12，真实模板 CRUD 与快照，旧模板版本写入 409。未设别名的 40 单位图形匹配 2 单位模板，`allowScale=false` 仍返回 `IMAGE_TEMPLATE`、模板版本 1。作业 18 局部补两条待编号点、原确认保留；直接重放旧令牌转换响应 200，活跃令牌与当前结果保持，Java 过期调用另见 E01。 |
| E08 | 独立 FastAPI 以 1 秒限额运行实图返回 504，结果路径没有完成成果。实际 LibreDWG 对伪结构 DWG 输出可读但无实体的派生图，返回业务 422。默认 600 秒未等待实测，再截断原始 R2018 样本，原生 LibreDWG CLI 退出 1；同字节经实际应用进入作业 22，状态 FAILED 并返回转换失败原因。另将受控 ASCII DXF 最后一个 ENDSEC 改为无效字样，`ezdxf.readfile` 抛 DXFStructureError，恢复读得到模型，应用作业 21 正常进入 NEEDS_REVIEW。压力记录见 §8。 |
| E09 | Chrome 连生产构建及真实服务，在 1540、1280、1100 宽度打开 Binary 作业，画布、缩放适应、报告、图层控件、模板与局部识别弹窗通过。浏览器脚本完全本地，不拦截或伪造 HTTP 响应。画布编辑和资产写入的相应真实 HTTP 证据在 E05/E06；未把打开弹窗等同于完成全交互。 |
| E10 | 审计 Dockerfile/Compose 和实际基础 OCI 层。两个架构均没有 wget，部署依赖失败见 D01。测试主机无 Docker/Podman，未运行最终镜像，资源、冷启动与健康链按其各自状态判定。 |
| E11 | 两个真实管理员混合并发提交上传、整图、局部，单个 RUNNING 时得到 FIFO 队列 1–3，超限 503，等待取消立即终止。强终止测试 Backend 与 FastAPI 宿主进程后，同令牌恢复并按 DB 时序串行，单独对运行中作业取消，后继开始晚于取消结束。394 个约 50 ms 间隔进程采样点，326 个有活动 Python 识别进程，最大 1。此重启测试是 macOS 宿主进程级。 |
| E12 | 从 Git 差异与现有回归测试逐域复核。新增生产代码集中在 CAD、共享文件安全路由、楼栋工作台 CAD 图层和 Compose；未发现 DTU/MQTT/SNMP/告警服务源码的直接改动。现有自动化仍跑全套。在参考作业 20 处于 PARSING 时并发请求 17 个真实读接口，全部 HTTP 200，单次 3–23 ms。包含楼层、房间、已发布机柜2及可视化、设备/型号、点、DTU、告警、工单、计划链路、摘要和 CAD 列表。Chrome 另访问大屏，页面渲染并实际读取 `/api/screen/overview`、`/api/screen/digital-twin`，均 200。设备现场仍待验收。 |
| E13 | 实际读取任务详情、进度、报告、问题、图层、未知符号、发布预览及几何，能力、队列和模板。图层修改和陈旧版本409通过；楼栋图层模板创建、回读及陈旧修改409。符号模板POST→PUT→GET读到v2，旧版删除409，当前版删除200。均为隔离真实数据库。 |

## 7. 实图质量与性能

| 指标 | 旧解析器 `03c5e21` | V2 `ce0798f` | 验收口径 |
|---|---:|---:|---|
| 参考样本格式与大小 | AC1021 / 23.66 MiB | 同一字节序列 | 仅一个项目实际工程样本 |
| 图框与楼层 | 10 图 / 5 层 | 10 图 / 5 层 | 计数，通过基本切分执行。完整性和正确率需要标注 |
| 房间 | 139 文字候选 | 259 候选，187 个附边界 | 未算 IoU/F1，未确认 187 均为业务房间 |
| 点位 | 553 文字候选 | 553 候选，323 仅文字，229 局部最优匹配，1 引线，6 个归属建议 | V2 点位全为 LOW。二层两幅分别 0 与 2。候选依然待逐项确认 |
| 重复及未知 | 未提供同口径未知分组 | 同层同 CAD ID 的额外记录 4；未知 42 组、2,290 实例 | 同号统计不代表物理重复，未知实例含非业务实体；需人工定标 |
| 图元覆盖 | 不支持类型报告，分母与 V2 不同 | 98.23% 的解析统计，展开 201,473 | 成形、渲染及业务类型覆盖单独评估 |
| 需人工修正数 | 未标注 | 待复核的 553 点与 259 房间可数，实际应修正数未知 | 不能把未确认为实际错误 |
| 阶段耗时 | 旧日志未提供可比细项 | 校验 9、读取 2,074、展开 6,282、分类 613、分析 1,512、渲染 4,909、融合 75 ms | 来自作业 1，阶段计时有取整，不含 JVM、排队、传输、完整写盘 |
| 进程性能 | 单次 `time -l` 2.52s，用户 2.43s，内核 0.06s，RSS 673.17 MiB | HTTP 解析内计 15.478s，RSS 1,245 MiB；同口径单次 16.78s，用户 16.54s，内核 0.23s，RSS 1,245.41 MiB | 本机开发未施加容器 2 CPU/4 GiB，不能外推分档 |

阶段输出 10 张 SVG，实际证据包含字体告警 9、DXF 审计 1、实体覆盖 1、开口房间 10 张和补桥诊断 4 张。DWG 公共样本没有用于工程质量对照，旧入口对 DWG/Binary 的能力边界为拒绝。真实生产候选对照仅限参考 ASCII 原图。精确率、召回率、编号正确性、房间 F1/边界、归属与规划连接均需要独立人工标注。原设计 §20.2、§20.3 所有阈值保留在矩阵 Q 项。

## 8. 队列及资源结论

E11 的事件从真实请求、DB 运行时间和进程快照三方读取。测到了混合来源、双账号、超限状态、取消与重启的后继顺序。配置默认等待 20，本次通过配置改为 3 核对满队列因果。PostgreSQL 以单 RUNNING 部分唯一索引和 advisory lock 限制调度，FastAPI 另外用共享卷 flock 和子进程继承 FD 序列化计算。单个共享根及本次压力窗口中有单进程证据。跨主机存储语义、不同挂载及真实容器重启按生产场景待测。

应用默认 600/660 秒、解析文件 256 MiB、200 万展开图元、20 层、2 GiB 工作目录和 3,584 MiB 进程组监测。工作目录限额轮询与最终复核之间允许短时超过；每任务产物保留。macOS 无 Linux `/proc` 实际 RSS 监测入口，不能验收进程内存回收和容器 OOM 预案。没有目标 2 核/4 GiB cgroup 的内存超限、CPU throttling、长时间观测或分档负载结果。

## 9. 需求追溯矩阵

原始任务 T01–T27 保留原编号。其余需求按原设计章节和验收指令拆分，F 为功能、J 为资源与安全、I 为 API、M 为模型、P 为发布与存储、Q 为质量、R 为业务回归、A 为算法、H 为技术组件与架构。E01–E13 对应 §6 的独立执行记录，D01–D13 对应 §4 的问题。源码简称与路径对照见 §10。矩阵以各行描述的能力范围判定，算法控制正例与工程质量是分别验收的要求。

PASS 表示该行要求实现并有相应证据。PARTIAL 表示功能只覆盖子集、集成存在不足。FAIL 表示缺失、错误或有反例。DEVIATION 表示与原始基准有未经明确确认的差异。UNVERIFIED 表示有实现但证据未达到要求。NOT_APPLICABLE 需要用户明确确认，本次为零。

矩阵共 280 行，PASS 98 · PARTIAL 116 · FAIL 23 · DEVIATION 3 · UNVERIFIED 40 · NOT_APPLICABLE 0。原始编码任务与细项同时保留，行数用于追溯。六个交付维度分别判定。


### 9.1 编码任务总览（原方案 §21）

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| T01 §21 | 原系统架构和回归 | Spring/Vue/PostgreSQL | 保留原入口，多项复核回归 | C:25；S:521 | 上传→复核→发布 | E01/E04/E06/E12 | PARTIAL | 全历史契约与设备现场未覆盖 | 补 R 项与全旧接口回归 |
| T02 §21 | Python 服务、依赖、容器、FastAPI | FastAPI/Compose | V2 业务实际执行 | APP:197；CO:160 | Backend→转换器 | E02 真服务，E10 镜像基础层 | FAIL | 部署探针缺命令 | D01 |
| T03 §21 | DWG、ASCII/Binary DXF | ezdxf/LibreDWG | 格式标准化 | ING:19、36 load | worker→load | E02 两种 DXF 及 6 个 DWG 版本通过 | PASS | 跨版本现场覆盖另见 Q 项 | 保留各版本正样本 |
| T04 §21 | 原始和几何对象 | ezdxf | 语义与结构化几何 | ENT:26、141 expand | load→Drawing→分析 | E01/E02/E03 | PARTIAL | 复杂实体及视口覆盖不足 | 验证 F01 |
| T05 §21 | SVG、局部渲染、坐标一致 | ezdxf/OpenLayers | 逐图 SVG、前端支持坐标操作 | REN:27；UI:390 | 成果→工作台 | E03 十 SVG；E06 坐标失配 | FAIL | 编辑后跨空间不一致 | D03、F17 |
| T06 §21 | 图框、楼层、多专业及布局 | Shapely/ezdxf | 识别候选含布局 | SHT:272 discover | pipeline→discover | E01/E03 | PARTIAL | 模板、特殊场景和标注缺失 | Q02 |
| T07 §21 | 自动图层及模板 | Python/PostgreSQL/Vue | 层名规则、图元统计、人工配置 | SHT:164；D:167 | 分析→图层设置→再次识别 | E01/E09 | PARTIAL | 语义与设计院范围有缺口 | F26–F28 |
| T08 §21 | 图例图形和文字关联 | Shapely/SciPy | 提取和近邻配对 | SYM:293 exclusions | pipeline→图例 | E01 提取；E03 候选 | PARTIAL | 复杂图例缺验证 | F31–F32 |
| T09 §21 | 模板创建、编辑、版本、范围 | PostgreSQL/Vue | 现有两级作用域和版本 | D:206、259 | CAD API→模板→快照 | E07 CRUD/409 | PARTIAL | 无工程/设计院范围与完整归档 UI | D09 |
| T10 §21 | 图块与矢量匹配 | NumPy/SciPy | 两阶段真实分类 | SYM:184、335 | 图元→符号模板 | E01/E07 | PARTIAL | 矢量可用，标注集与约束组合不足 | Q03–Q05 |
| T11 §21 | OpenCV 识别 | OpenCV | 实际生成图像匹配结果 | SYM:368 | 矢量失败→栅格 | E07 禁缩放误接受 | FAIL | 模板语义违背 | D05 |
| T12 §21 | 未知符号分组与学习 | Python/Vue | 同图聚类、可创建模板 | SYM:505；UI:446 | 分组→弹窗→模板 | E01/E09 | PARTIAL | 跨图整组识别确认未完成 | D09 |
| T13 §21 | 房间多边形、修复闭合 | Shapely/SciPy | 自动成面和编辑 | SP:73、99；D:313 | 墙门→成面→复核 | E02、E06 无效面保存 | FAIL | 人大量判断、坏面可入库 | D04 |
| T14 §21 | 类型、编号、多端口 | SciPy/ezdxf | 物理符号及标签有实际证据 | SYM:401、475 | 图纸→点候选 | E01/E02/E03 | PARTIAL | 工程样本离质量结论远 | D07 |
| T15 §21 | 点和机柜的空间关系 | Shapely | 点归属有索引和证据 | SP:215；SYM:524 | 房间→归属 | E02 两点，E03 六点 | PARTIAL | 缺复杂边界及机柜精确验证 | Q08 |
| T16 §21 | 机柜及设备资产候选 | ezdxf/PostgreSQL | 生成、关联和少量发布动作 | SYM:560；S:319 | 符号→资产候选→发布 | E02 用例、E05 机柜 | PARTIAL | 立面解析、弱电箱与设备类型覆盖不足 | F60–F68 |
| T17 §21 | 桥架、线路和证据拓扑 | NetworkX/Shapely | 图与明确标注连接 | TOP:19、128 | 线路→图→规划候选 | E01 不误连；E06 T型失联 | FAIL | 有证据节点仍断 | D06 |
| T18 §21 | 配准及多来源融合 | NumPy/SciPy/OpenLayers | 相似变换、人工仿射建议、按号发现重复 | REG:23、84；S:802 | 同楼层→注册→复核 | E01/E03/E06 | PARTIAL | 无全对象融合和充分建筑版本防错 | D03/D12 |
| T19 §21 | 置信、冲突及质量 | Python/PostgreSQL | 规则等级和证据报告 | PIPE:204；D:380 | 报告文件→API | E03 质量报告、E06 问题样本 | PARTIAL | 局部统计与渲染覆盖分母有限 | D11、Q 项 |
| T20 §21 | 持久 FIFO、取消、恢复 | PostgreSQL/FastAPI | 双层串行和同令牌恢复 | Q:43、86；W:137 | 队列→worker→锁 | E11 实际并发、取消、重启 | PARTIAL | 长时间失联、容器恢复及队列满上传残留 | D10、D13、J 项 |
| T21 §21 | API、迁移、兼容 | Flyway/PostgreSQL | V2 实迁移，旧路由保留 | SQL:1；C:25 | Flyway→Backend | E04、E05 与 I 项 | PARTIAL | 契约、复核和权限矩阵未闭合 | 修复 D02–D04、接入 I 验收 |
| T22 §21 | CAD 工作台及复核 | Vue/OpenLayers | 工作台绑定生产 API | UI:390、480 | 视图→HTTP→Backend | E09 Chrome；E06 接口缺陷 | PARTIAL | 交互完整性、冲突定位与几何校验 | F89–F106 |
| T23 §21 | 模板和规则页面 | Vue/PostgreSQL | 模板、图层和旧规则入口 | UI:537；EC:40、64 | 工作台→模板/Profile | E07/E09 | PARTIAL | 权限、范围与多项目复用待齐 | D09 |
| T24 §21 | 事务发布房间、点、机柜、规划 | Spring/PostgreSQL | 真实发布和事务回滚 | S:319、912 | 复核→预览→发布 | E05 真实数据库 | PARTIAL | 设备类别、正式规划 Link、历史冲突欠验证 | P 项 |
| T25 §21 | 2核4GiB、性能安全 | Compose/Linux | 默认值、进程门槛和文件控制 | CO:146；APP:121 | 启动→运行监测 | E10/E11 | FAIL | 实际部署和资源证据缺失 | D01、J/Q 项 |
| T26 §21 | 测试、回归、升级及回滚 | CI/Flyway | 全套执行并独立补测 | PT:74；.github/workflows/ci.yml | 发版→验证 | E01/E04/E12 | PARTIAL | 目标标注、压测与设备缺失 | Q/R 项 |
| T27 §21、用户替换指令 | 已达交付条件再正式退役，仅维护单引擎 | Git/部署 | V1 路径已删除，可用父提交离线对照 | APP:197；父提交 app.py | 生产分支仅 V2 | E03、E10 | DEVIATION | 已移除、尚未达标 | D08 |

### 9.2 全量功能与结构

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| F01 §4.1 | ASCII DXF | ezdxf | 读 AC1021/2013 | ING:36 load | 上传→load→候选 | E02/E03，真实工程图成功 | PASS | 样本精度另计 | 保留工程图回归 |
| F02 §4.1 | Binary DXF | ezdxf | 读受控二进制 | ING:36 | 上传→load→候选 | E02 作业3，PT:74 | PASS | 版本边界另计 | 保留正样本 |
| F03 §4.1 | DWG 标准化、原件及派生 | LibreDWG | 实际子进程转换保存派生 | ING:46 load | worker→dwg2dxf→ezdxf | E02 2000–2018 六个公开版本样本，E08 异常 | PASS | 私有代理及字体支持另计 | 扩充现场样本 |
| F04 §4.1 | 结构异常 DXF 恢复 | ezdxf | ASCII 恢复分支 | ING:36 load | read失败→recover | E08 作业21 ezdxf普通读取抛结构错，recover后待复核 | PASS | 更广异常及不支持格式另计 | 保留可恢复与不可恢复的正反例 |
| F05 §4.1、§19 | 校验格式、扩展名、大小 | Java/Python | 双侧校验及错误响应 | ING:19；S:1303 | 上传→存原图→解析 | E02 400；大小边界未压 | PARTIAL | 未实际验证 256 MiB 老入口边界 | J17 |
| F06 §4.1 | 报告缺失 XREF 和字体 | ezdxf | 扫描外部块与渲染告警 | ING:36；REN:27 | load/render→issues | E03 九条字体告警；XREF 无实样 | PARTIAL | 嵌套及外部资源行为未独立核验 | 离线专用 XREF/SHX 样本 |
| F07 §4.2 | 原图图层及图元数据 | ezdxf | 原语义对象和供识别几何 | ENT:26、121 | Drawing→sheets→geometry | E02/E03，实输出 | PASS | 完整性指标另计 | 增加实体覆盖样本 |
| F08 §4.2 | BLOCK/INSERT/ATTRIB | ezdxf | 保留名称、来源和属性 | ENT:141 expand | Drawing→Symbols | E01 PT:88、102，E02 | PASS | 动态块另计 | 保留嵌套属性回归 |
| F09 §4.2 | 嵌套、循环和递归边界 | ezdxf | 保留路径并限深 | ENT:141 | expand→展开保护 | E01 嵌套通过，循环和20层未独立触发 | PARTIAL | 深度保护告警及尺寸未验证 | J18 |
| F10 §4.2 | 旋转、缩放、镜像和变换 | ezdxf/NumPy | 变换坐标保留原轴 | ENT:141；SYM:335 | 展开→几何 | E01 PT:88/210，E07 图像约束错 | PARTIAL | 复杂镜像和非均匀轴未覆盖 | 分支验证 |
| F11 §4.2 | 曲线、弧、圆、多段线 | ezdxf | 统一路径对真实实体取样 | ENT:63、77 | 实体→标准路径 | E01 PT:160、E02 | PASS | 单实体与基线覆盖 | 扩展曲线精度指标 |
| F12 §4.2 | ELLIPSE/SPLINE/HATCH/DIMENSION/TEXT/MTEXT | ezdxf | 解析渲染分支覆盖不均 | ENT:77、106；REN:27 | entity→路径或渲染 | E01 文本/弧，E03 报告 | PARTIAL | 多类复杂实体没有逐种业务证据 | 复杂字形、填充、尺寸标注 |
| F13 §4.2、§5.1 | Model、Paper、Layout、Viewport | ezdxf | 视口优先使用模型坐标 | SHT:272 discover | Drawing→图幅和视口 | E01 PT:228 正向 | PARTIAL | 裁剪、多视口和重复版式边界 | 真实多个 Layout/Viewport |
| F14 §4.2 | 原始身份和追溯 | ezdxf/PostgreSQL | 原柄与块路径保存，候选证据入库 | ENT:102、141；SQL:90 | glyph→evidence→工作台 | E01 PT:88、E02 | PASS | 合成图元用来源标识 | 保留块路径可追溯测试 |
| F15 §4.1 | 不支持实体报告 | ezdxf | 以类型记录不能处理与计数 | ENT:141；PIPE:204 | 图元→报告 | E03 report 诊断 | PARTIAL | 渲染跳过、截断和代理分母有缺口 | D12 |
| F16 §4、§13 | 全图/分图 CAD 渲染 | ezdxf/OpenLayers | SVG 及按层开关属性 | REN:7、27；UI:390 | render→共享文件→浏览器 | E03 十张200，E09画布 | PASS | 复杂图形精度另计 | 保留截图回归 |
| F17 §21 T05 | 局部渲染和定位 | ezdxf/OpenLayers | 按图裁剪、组件缩放，局部按区域后过滤 | PIPE:135；UI:480 | 区域→识别与工作台 | E06 跨区线几何漏选 | PARTIAL | 无专门按选择区域渲染补丁证明 | 补局部裁片和几何剪裁 |
| F21 §5.1 | 图框检测和裁剪 | Shapely/ezdxf | 规则图框、人工区域、聚类回退 | SHT:216、272 | Drawing→discover | E01 PT:74、149，E03 十图 | PARTIAL | 无非矩形/复杂图框验证 | 标注各图范围 |
| F22 §5.3 | 同文件多层 | Python | 图幅关联楼层 | SHT:82、150、272 | 标题→楼层候选 | E01 PT:135，E03五楼层 | PASS | 无正确率推导 | Q02 |
| F23 §5.3 | 地下、标准和特殊层 | Python | 数字中文、B层及部分标题 | SHT:82、150 | floor title→as_sheet | E01 PT:135 | PARTIAL | 复杂标准层复用和夹层屋面不充分 | 补复合楼层人工命名测试 |
| F24 §5.2 | 建筑、布线、监控、桥架及多专业 | Python | 标题关键字分类 | SHT:78 profession | title→profession | E01 PT:135/E03 | PARTIAL | 冷门命名及立面/系统分类不足 | 打标专业与类型混淆矩阵 |
| F25 §5.2、§7 | 排除图例、材料表、说明 | Shapely | 图例层、文字和邻域排除 | SYM:293 exclusions | sheet→exclude→识别 | E01 PT:182 | PARTIAL | 无通用表格和说明页结构证据 | 加密集多列与分页样本 |
| F26 §6 | 自动图层多来源分类 | Python | 名称规则、图元统计、人工优先 | SHT:164 layer_inventory | profile→分类→识别 | E01 PT:237 | PARTIAL | 与空间/块语义证据不足 | 加入块、房间关联评分与报告 |
| F27 §6 | 人工图层改类、隐藏、排除 | Vue/Backend | PUT分类，可选取消显示与排除 | C:152；UI:525 | 工作台→layer overrides→再识别 | E09控件；E01 PT:237；E13 HTTP 写读/版本 | PARTIAL | 未对网页保存后全流程独立验证 | 真实 UI →重识别验类 |
| F28 §6 | 楼栋或设计院图层模板复用 | PostgreSQL/Vue | 楼栋或全局版本模板 | D:167；UI:537 | profile→快照/前端加载 | E01 有配置排除，完整应用测试不足；E13 HTTP 写读/版本 | PARTIAL | 无设计院/工程作用域 | D09 |
| F31 §7 | 自动提取图例 | Shapely/SciPy | 从有定义图层和区域提取 | SYM:293 | sheet→legend report | E01 PT:182，E03 | PARTIAL | 复杂图例箱与描述多行未测 | 多列图例标注 |
| F32 §7 | 符号与描述关联，先确认 | SciPy/Vue | 空间匹配、图例属性作参考 | SYM:293；UI:446 | 提取→复核模板 | E01 PT:182，E09弹窗 | PARTIAL | 新图图例不能视作业务真值，待测完整确认 | 添加交叉文字和歧义用例 |
| F33 §7 | 原始图块、属性识别 | ezdxf | 模板与属性直接匹配 | SYM:184、335；ENT:141 | 块展开→glyph | E01 102/112，E02真业务 | PASS | 按既有模板适用 | 新版模板单测 |
| F34 §7.3 | 矢量特征与打散识别 | NumPy/SciPy | 采样、主轴及双向距离 | SYM:106、165、335 | gather→矢量匹配 | E01 PT:210，真实工程准确率未验 | PASS | 控制图功能通过 | 非标准现场 Q05 |
| F35 §7.3 | OpenCV局部图像 | OpenCV | 轮廓匹配真实触发 | SYM:368 | vector→raster→template | E07 IMAGE_TEMPLATE，禁缩放反例 | FAIL | 尺寸策略失效 | D05 |
| F36 §7.3 | 旋转、允许缩放、限制镜像 | NumPy/OpenCV | 局部分支扫角和尺度 | SYM:154、335 | 候选→矢量/图像 | E01 PT:210，E07 | PARTIAL | 分支约束不统一 | D05、对称符号负例 |
| F37 §7.1–2 | 内置、图例、框选、历史模板来源 | PostgreSQL/Vue | 内置主要别名，图例/已识别几何可创建 | SYM:184；UI:446；D:206 | 数据→模板→快照 | E07/E09 | PARTIAL | 任意原始几何及历史范围不完整 | D09 |
| F38 §7.2、§7.4 | 创建、修改、版本和范围 | PostgreSQL | 当前版本、乐观锁与快照 | D:206、259；EC:40、45、51 | 模板页→库→队列 | E07 409，作业12版本1；E13 HTTP 写读/版本 | PARTIAL | 楼栋/全局，不含设计院范围；历史不可浏览 | D09 |
| F39 §7.4 | 未知符号分组和复核 | Python/Vue | 同图形状组，经工作台选择 | SYM:505；UI:446 | 匹配失败→unknown API | E01 PT:182，E03 42组 | PASS | 跨图批量另验 | 为组加抽样纯度 |
| F40 §7.4 | 框选任意符号及同类批量学习 | Vue/Python | 框选已有候选或未知组到模板 | UI:446、480 | 已检测→模板/局部识别 | E09 打开弹窗，E07新增 | PARTIAL | 不能从未被发现的原始线段任意创建，缺跨图整组 | D09 |
| F41 §8.1 | 提取墙、门、窗 | Shapely/ezdxf | WALL/DOOR 参与闭合，WINDOW 有分类 | SP:73、99；SHT:164 | 图层→space | E01 PT:171，E03 | PARTIAL | 窗的空间证据和异常窗未独验 | 实测墙门窗同图 |
| F42 §8.1 | 墙断点修复 | SciPy/Shapely | 近邻端点和几何拼接 | SP:53、99 | oriented_wall_corners→polygonize | E01/E03 有补桥 | PARTIAL | 断点近邻与真实开口误连未量化 | 含不应桥接的墙缝 |
| F43 §8.1 | 门洞虚拟闭合 | Shapely | 按门证据产生闭合段 | SP:73 door_bridges | 门→墙→房间 | E01 PT:171，E03记录 | PASS | 复杂门窗另计 | 保留正负用例 |
| F44 §8.1 | 真正房间多边形 | Shapely | polygonize_full、make_valid、孔洞 | SP:99 detect_rooms | 线→多边形→候选 | E02一房间，E03 187边界 | PASS | F1/IoU 见Q07，编辑错误另验 | 建立标注边界 |
| F45 §8.1 | 房名与空间关联 | Shapely | 边界内文字匹配及诊断 | SP:99 | 空间→文字→候选 | E02 房间关联；E03名称未标注 | PASS | 只验非歧义正例 | 增多名字、双文字密区 |
| F46 §8.2 | 房间类型、机房和弱电间 | Python | 按名称映射并生成空间候选 | SP:99；SYM:524 | 房间语义→类型 | E03有空间，未复核类型集 | PARTIAL | 房间类型字典和错名率 | 分类型标注 |
| F47 §8.3 | 内部信息点空间归属 | Shapely | 点落面及证据 | SP:215、221；SYM:524 | glyph→RoomIndex | E02 两点匹配；E03 六建议 | PASS | 工程准确率未验 | Q08 |
| F48 §8.3 | 墙双侧、朝向与引线判定 | Shapely | 边界邻域和朝向/引线分支 | SP:215、221 | 点邻域→判定 | E02 内部正例，墙边未独验 | UNVERIFIED | 复杂墙双侧需验证 | 专门标注墙面，双侧加引线 |
| F49 §8.3 | 多房间歧义和外侧不猜 | Shapely | 歧义留空和报告 | SP:215、221；SYM:524 | 索引→issues | E03 仅6建议，无法归因全部 | UNVERIFIED | 未验证重叠相邻歧义全路径 | 建相邻两面及外部反例 |
| F50 §13 | 房间边界人工修正 | OpenLayers/Java | 绘制/编辑和逐环保存 | UI:335；S:870；D:313 | 图形编辑→PUT→JSONB | E06 实存无效外孔 | FAIL | 拓扑校验缺失 | D04 |
| F51 §9.1 | 网络和电话点 | Python/模板 | 按服务类型输出候选 | SYM:184、475 | 模板→点 | E02网络；E01多口，电话现场未测 | PARTIAL | 电话模板真实链不足 | 数据与语音同图 |
| F52 §9.1 | 无线 AP 与摄像头 | Python/模板 | 专业类型和编号分支 | SYM:184、475 | 模板→点或资产 | E03 2类似编号，E06设备属性受控 | PARTIAL | 不能用计数证明准确 | 独立 AP/摄像头符号标注 |
| F53 §9.1 | 门禁及其他专业点 | Python/模板 | 可设置类别，输出类型 | SYM:184、475 | 类别→业务候选 | E01基础模板，无现场图 | PARTIAL | 门禁和特殊服务版本覆盖 | 专业样本复核 |
| F54 §9.2 | 符号位置和编号最优关联 | SciPy | 坐标和来源独立，分层关联 | SYM:401、524 | glyph/id→point | E02 受控，E03 229+1 | PASS | 正向功能、复杂簇未达标准待Q06 | 加复杂高密度标注 |
| F55 §9.3 | 一符号多点、无编号 | Python/PostgreSQL | 按模板端口输出，缺编号保留待确认 | SYM:475；S:601 | 符号→多个逻辑候选→校验 | E01 PT:112，E07两无编号点 | PASS | 发布校验需真实不同端口 | 持续退化断言 |
| F56 §9、§19 | 不编造编号、数量或连接 | Python/Backend | 缺编号为空，仅证据容量展开 | SYM:475；S:319 | 识别→复核→发布 | E01/E07；E05未造物理链 | PASS | 以已执行的空编号及发布边界为限 | 真实编号稀疏样本 |
| F57 §9、§12 | 重复点及多源融合 | NumPy/SciPy | 同号同层近邻建议 | REG:84 align | 同层结果→融合 | E03重复4条，建议另计 | PARTIAL | 无统一多来源实体，跨类型重复仍可能 | D12 |
| F58 §9 | 点与房间关系 | Shapely/Spring | 候选空间归属、复核发布 | SP:215；S:319 | 归属→review→publish | E02/E05成功 | PASS | 坐标修改故障另验 | 应用坐标修正复验 |
| F60 §10 | 机房空间识别 | Shapely | 房间类型及多边形 | SP:99 detect_rooms | 空间建模→机房候选 | E03无类型标注 | PARTIAL | 现场机房需真值 | F46 |
| F61 §10 | 机柜位置、编号、壁挂机柜 | Python/PostgreSQL | 名称、模板及部分属性输出 | SYM:560；SQL:114 | glyph→cad_cabinet_candidates | E02一机柜、E05发布 | PARTIAL | 矩形未知机柜、壁挂分类未逐验 | 真实平面多类型 |
| F62 §10 | 弱电箱 | Python/PostgreSQL | 可归类进设施/设备候选 | SYM:560；SQL:123 | 图例/类别→候选 | E02普通柜，弱电箱未测试 | PARTIAL | 缺专用类型判定和发布场景 | 标注不同设施类别 |
| F63 §10 | 交换机、配线架、DTU、UPS 图形与文字 | Python | 有限设备类和属性 | SYM:560；SQL:123 | glyph→设备候选 | E03少量资产，专业准确率未验 | PARTIAL | 设备表及型号不全 | D12 |
| F64 §10 | 平面、机柜立面、系统图分开 | Python | 非平面以标题规则归类 | SHT:78、150 | sheet→资产分路 | E03 无机柜立面真值 | PARTIAL | 立面/系统拓扑不完整 | 建立真实三类图 |
| F65 §10 | 有证据的排列和U位 | Python/Backend | 识别属性/标注，发布接受U位 | SYM:560；S:319 | 证据→设备候选/uPosition | E01组件，未从真实立面取U | PARTIAL | 未见完整设备排列算法 | 从U刻度与设备边界提取 |
| F66 §10 | 设备候选关联现有资产 | Spring/PostgreSQL | 支持绑定并校验空间范围 | S:319、912 | review→preview→已有资产 | E05新机柜，关联未独验 | UNVERIFIED | 跨层、已有设备和身份保护待测 | 实体冲突测试 |
| F67 §10 | 人工复核发布新资产 | Spring/PostgreSQL | 候选动作选择、事务 | S:319；SQL:114、123 | 候选确认→发布 | E05实柜；设备发布未独验 | PARTIAL | SN/IP/型号和部署边界未证 | P03 |
| F68 §10、§19 | 不可推断 SN/IP/在线及柜内设备 | Python/Backend | 候选按显式属性，正式设备要复核 | SYM:560；S:319 | glyph→候选，业务保留权威值 | E02/E05未从柜虚构 | PASS | 以平面测试范围为限 | 真实空柜和多型号反例 |
| F71 §11.2 | 桥架、线槽及管道 | Shapely | 按专业层裁剪线段 | TOP:19 topology | sheet→route candidates | E02 有两线，E03 无路线 | PARTIAL | 现场覆盖和分类未证 | 标注专业管线图 |
| F72 §11.2 | 端点、合并、修复、重复 | Shapely/SciPy | 端点聚类、边去重 | TOP:55、90 | 几何→端点→graph | E01交叉受控，E06分支失联 | PARTIAL | 未解决中段接入和跨区域 | D06 |
| F73 §11.2 | 节点边及NetworkX计算 | NetworkX | 建立图、分量和路径调用 | TOP:55、100、111 | 路由→Graph | E06统计3分量直接观测 | PASS | 拓扑语义正确性另验 | 保留图统计断言 |
| F74 §11.2 | 显式分支和连接 | Shapely/NetworkX | 试图按显式节点拆分 | TOP:55、128 | 图元→节点→graph | E06 T形应连未连 | FAIL | 丢失有证据连接 | D06 |
| F75 §11.2 | 交叉歧义不误连 | Shapely | 无凭证交叉保留独立 | TOP:55、100 | 交叉点→issues | E01 PT:198；E06 无凭证交叉 | PASS | 正向分支另验 | 双侧回归 |
| F76 §11.2 | 有证据的规划路径 | NetworkX | 按明确标注关联端点并最短路 | TOP:111、128 | 标注→候选规划 | E02 连接候选，未独立验路径长及正向路径 | PARTIAL | 连通算法缺陷影响后继 | D06 |
| F77 §11.2 | 跨区域、跨楼层竖井 | NetworkX | 同名竖井诊断 | TOP:128；PIPE:177 | floor runs→report | E03无受控跨层 | PARTIAL | 未建跨层有效拓扑 | 增多层连通反例 |
| F78 §11.3 | 长度与三种校准状态 | Spring/Vue | 含校准接口和规划字段 | C:176；S:319 | 校准→规划展示 | E01覆盖模型，E05未做长度复核 | UNVERIFIED | 声明单位/未校准/比例实际验证缺 | 原实尺寸样本 |
| F79 §11、§13 | 规划成果显示、复核和语义隔离 | OpenLayers/Spring | CAD图层，PLAN 动作与正式Link分开 | UI:335；S:319 | 路线→预览→规划图层 | E05 规划图层成功 | PASS | 正式规划 Link 另列P04 | 保留物理链不被修改断言 |
| F80 §12 | 同层多专业、主辅图 | ezdxf/Vue | 单任务按楼层分组且可叠加 | REG:84；UI:327 | 识别结果→floor overlay | E03 10图5层 | PARTIAL | 独立上传图纸跨任务管理未证 | 多图跨任务物理复核 |
| F81 §12 | 统一原始和楼层坐标 | NumPy/Java | 保存变换及归一化坐标 | REG:23；S:802、1041 | 配准→点→业务 | E03配准数据，E06 编辑坐标不一致 | FAIL | 发布坐标可偏移 | D03 |
| F82 §12 | 自动配准 | NumPy/SciPy | 锚点近邻、SVD、相似变换 | REG:23 transform | 同层图→注册 | E03 面板/数据，未做异源带真值 | PARTIAL | 缺通用自动仿射/更难多版本 | 带真值变换 |
| F83 §12 | 人工控制点和残差 | Java/OpenLayers | 控制点拟合与校验 | S:802；C:92 | 工作台→注册→快照 | E01 CadAffineTransformTest；独立运行入口未测 | UNVERIFIED | 未独立验证真实残差拒绝阈值 | 正反三点、冗余点 |
| F84 §12 | 图层叠加展示 | OpenLayers | 选择配准辅助图叠加 | UI:327、335 | 业务视图→图层 | E09 浏览器画布/图层，未验证异源叠加 | UNVERIFIED | 视觉与坐标误差未度量 | 同参考点叠加核对 |
| F85 §12 | 重复对象与证据融合 | NumPy/PostgreSQL | 同号点重复建议，无全对象合并 | REG:84；SQL:90 | 候选→报告→人工 | E03四条同号超额，未标注物理重复 | PARTIAL | 房间/资产/矛盾来源未融合 | D12 |
| F86 §12 | 不同建筑版本和失败处理 | NumPy/SciPy | 拟合失败降级/诊断 | REG:23、84 | residual→issues | E03无版本真值 | PARTIAL | 残差通过仍有错版风险 | 建筑版本变化正反例 |
| F89 §14 | 高、中、低、未知可解释等级 | Python | 分证据规则，低/未知仍复核 | SYM:524；PIPE:204 | 证据→report | E03 all LOW 点 | PARTIAL | 其他等级与批量门槛未一一验证 | 标注等级、阈值和误报 |
| F90 §14 | 独立证据与图元追溯 | PostgreSQL/ezdxf | 保留原柄、位置、来源、版本 | ENT:102；SQL:90；UI:362 | 候选→证据→图纸 | E01/E02/E07 | PASS | 字段详细支持随类型变化 | 对照原图句柄 |
| F91 §13–14 | 未知符号管理和异常报告 | Vue/Backend | 独立 endpoints 和图层定位入口 | C:135、141；UI:308 | 识别→报告→人审 | E03/E09 | PARTIAL | 复杂冲突定位与整组学习未覆盖 | D09、集中定位冲突 |
| F92 §13 | 图纸与候选表联动 | Vue/OpenLayers | 有效工作台与行定位函数 | UI:334、362、753 | 候选行→canvas | E09已打开，未逐向联动 | UNVERIFIED | 前端真实事件断言不足 | 浏览器双向选点 |
| F93 §13 | 图层开关与框选 | Vue/OpenLayers | 候选、原图层和临时框选控件 | UI:318、347、446 | 工具栏→SVG/Feature | E09 控件，未独立逐层验证 | PARTIAL | 可视开关与排除语义需联测 | F27 |
| F94 §13 | 点位拖修、改类型、归属 | Vue/Spring | 提交坐标及复核字段 | UI:347；S:1041 | UI→review→候选 | E06 百分比与楼层坐标不同 | FAIL | 位置使用方读数分叉 | D03 |
| F95 §13 | 房间画边界、修正 | Vue/Spring | 工作台画面工具与保存 | UI:347、462；S:870 | canvas→review→JSONB | E06 接受无效环 | FAIL | 坏边界影响交付 | D04 |
| F96 §13–14 | 批量确认、禁止无证据自动发布 | Spring/Vue | 辅助建议和批确认，发布需显式动作 | C:74、105；S:319 | assistance→review→publish | E01辅助测试；E05人工流程 | PARTIAL | 批量冲突与多等级门户未实证 | 真实页面批量拒绝验证 |
| F97 §13 | 按区域/层/楼层重新识别 | Spring/Python | 重跑单图，筛选候选并报告 | UI:480；PIPE:135 | 请求→全图分析→区域结果 | E07两点，E06漏相交线 | PARTIAL | 性能和区域语义不全 | D06 |
| F98 §13、§19 | 局部复核保护和可选择差异 | Spring/PostgreSQL | 生效只追加，保留已确认 | S:665、684 | 运行结果→差异→apply | E07 保护原确认 | PARTIAL | 删除与更新差异未呈现 | D09 |
| F99 §19、§20 | 整图重跑不静默清除确认 | Spring/PostgreSQL | 当前候选删后重建 | S:521 saveParseResult | reparse→替换 | E06 1→0 | FAIL | 人工复核丢失 | D02 |
| F100 §13 | 发布预览 | Vue/Spring | 生成分类型动作及计数 | UI:804；S:912 | 预览→确认→发布 | E05 请求与结果 | PASS | 全资产类型另列 | 校准预览与实际受影响集合 |
| F101 §13、§19 | 事务发布 | Spring/PostgreSQL | 单事务及回滚 | S:319 publish | reviewVersion→publish→DB | E05 触发器故障7表零残留 | PASS | 合法跨资源场景见P | 保留故障注入 |
| F102 §14 | 质量报告、阶段耗时及异常 | Python/PostgreSQL | 阶段、覆盖及证据计数 | PIPE:204；D:380 | 运行→report | E03 实测，E09展示 | PARTIAL | 候选统计与覆盖定义有局限 | D12 |
| F103 §4、§19 | SHA及原文件不可被覆盖 | Java/Python | V2原图引用及专用派生目录 | ING:36；APP:41 | 共享根→run目录 | E03 原参考SHA固定，E01 PT:262 | PASS | 原图权限另见 P | 保留字节级检查 |
| F104 §2、§22 | 架构边界、无GPU/模型/新中间件 | Spring/Python/PostgreSQL | CPU工具链，业务持久化由Backend | CO:140；PIPE:45；W:88 | 转换文件→Backend→DB | E02 全链路和生产差异 | PASS | Compose运行限制另验 | 保持边界 |
| F105 §15、§22 | 识别模块可独立证实其职责 | Python | 按功能扁平模块，非设计示例目录层级 | PIPE:45；APP:121 | 识别流程→各算法 | E02活跃执行，算法见§5 | PARTIAL | 部分模块缺具体功能 | 按D清单补足 |
| F106 §13 | 版本冲突、重复编号与提醒定位 | Vue/Spring | 问题列表与已有审核拦截 | UI:290、334；S:292 | 问题定位→编辑回写 | E05 409，E09 report | PARTIAL | 未穷尽重复/未知/归属全自动定位 | 按问题种类浏览器验证 |

### 9.3 并发、限制和部署（每项独立判定）

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| J01 §3.1、§20.4 | 同提交多图，全局一次执行 | PostgreSQL/FastAPI | SQL唯一RUNNING和文件锁 | SQL:28；Q:86；APP:197 | 队列→worker→子进程 | E11 394次采样，单共享根最大1 | PASS | 限定实际观测环境，生产见J15 | Linux复测 |
| J02 §3.1、验收7.2 | 多用户并发 | Spring/PostgreSQL | 共享同队列 | Q:43、86 | 双账号→同队列 | E11 两管理员并发 | PASS | 未测分部署根 | 端到端保持 |
| J03 §3.1、验收7.3 | 上传、重识别、局部同时 | Spring/PostgreSQL | 同表FIFO | C:54、61、163；Q:43 | 三入口→同调度 | E11 三来源同时提交 | PASS | 网页分别按钮影响另计 | 加Linux持续负载 |
| J04 §3.3 | FIFO和容量默认20 | PostgreSQL | 容量配置、满返回503 | Q:43、86 | 入队→claim | E11 容量3与FIFO有效，第四上传503后留作业15且执行0 | PARTIAL | 超限上传残留待重跑作业和文件 | D13；Linux重跑默认20容量 |
| J05 §3.3 | 取消运行，终止进程组 | FastAPI/Python | 取消标记及进程组终止 | APP:75、121；Q:149 | cancel→supervise | E11实际取消，E01 PT:279 | PASS | DWG活跃时取消另需联测 | 带活跃dwg2dxf的正例 |
| J06 §3.3 | 等待任务取消 | PostgreSQL | 未领取直接进入终止状态 | Q:149 | cancel→数据库 | E11等待取消及时 | PASS | 排队时限独立 | 继续保留与claim竞争用例 |
| J07 §3.3 | 执行超时与等待不计入 | FastAPI/JVM | 解析计时与HTTP 600/660分开 | APP:121；W:88 | claim→转换→超时 | E08 1秒504，E11排队 | PASS | 默认600静读，未等待600 | Linux在600下实际验证 |
| J08 §3、§19 | DWG子进程异常 | LibreDWG | 退出状态/派生文件校验 | ING:46；APP:121 | 转换→异常→失败 | E08 业务422；截断真实DWG原生CLI退出1，作业22明确FAILED | PASS | 中途取消活跃DWG子进程另计J05 | 保留真实非零退出及子进程回收样例 |
| J09 §3.3 | Backend重启恢复 | PostgreSQL | DB 持久、同令牌续 | Q:86；W:137 | Backend启动→恢复 | E11实际终止并启动Backend | PASS | 涵盖宿主重启 | Linux重启再比DB状态 |
| J10 §3.3 | CAD容器重启 | Docker/FastAPI | 挂载和状态恢复设计 | CO:146；APP:197 | Compose重启→状态重读 | E11宿主进程，E10容器未启动 | UNVERIFIED | 容器 PID/进程组生命周期不同 | 目标Linux docker restart |
| J11 §3.3 | 过期结果不得覆盖新任务 | PostgreSQL/FastAPI | 令牌与当前运行核对 | Q:188；W:145 | 旧回传→校验→丢弃 | E07重放不改新状态，E01旧尝试 | PASS | 同部署模型已核验 | 保持回归 |
| J12 §19 | 实际超内存终止 | Linux cgroup/Python | Linux /proc进程组RSS和上限 | APP:92、121；CO:146 | supervise→kill→状态 | E10/E11无Linux OOM，宿主未触发 | UNVERIFIED | 容器杀整个服务、任务恢复未证 | 在隔离Linux施加内存压力 |
| J13 §18.1 | 完成释放 CPU、内存和临时资源 | 子进程 | 进程结束，成果目录留存 | APP:75、121 | 完成→子进程退出 | E11后继可运行，未量化目标Linux内存回落 | PARTIAL | 目录容量累计无自动回收证明 | D10，测cgroup回落、磁盘复用 |
| J14 §3.3 | 待办恢复，断线明确处理 | PostgreSQL | 同令牌恢复，连接无响应可反复等待 | Q:86；W:137 | DB→retry | E11续跑成功，长期故障无终态上限 | PARTIAL | 长期停机阻塞FIFO | D10 |
| J15 §18、§20.2 | 真实全局并发≤1，2 CPU/4GiB | Compose/PostgreSQL | 配置和进程锁 | CO:146；APP:197；SQL:28 | cgroups→运行 | E10未部署，E11 macOS实证 | UNVERIFIED | 生产约束与跨根不可外推 | cgroup CPU、memory/事件、PID和DB同采样 |
| J16 §18 | CPU-only及内部线程 | OpenCV/Compose | 线程变量与CPU库，无GPU设备 | CO:146；PIPE:45 | 部署→worker | E02源码和运行依赖 | PASS | 目标CPU限制J15 | 部署检查GPU映射 |
| J17 §3.3、§19 | 256 MiB及明确拒绝超限 | Backend/Python | 文件限制配置并读取 | ING:19；S:1303 | multipart→check | E02否定类型，未提交256MiB边界 | UNVERIFIED | 反代、Multipart及转换边界未知 | 用256MiB上下界、反代联测 |
| J18 §3.3、§19 | 20层和200万展开限额 | ezdxf | 展开递归和数量保护 | ENT:141；PIPE:37 | expand→防护 | E01普通嵌套，未触边界 | UNVERIFIED | 极复杂图早终止与报告未证 | 限额计数、循环和相同定义 |
| J19 §3.3、§18 | 单任务目录2GiB、渲染检查 | Python | 边运行轮询和终态检验 | APP:109、121 | 文件写入→配额 | E10未做Linux配额压力 | UNVERIFIED | 短时用量峰值超过阈值 | 临时卷上容量故障注入 |
| J20 §3.3 | 入队快照模板、规则和配置 | PostgreSQL | 模板规则和层，未全冻结选项/资源 | Q:43；W:88 | API→snapshot→converter | E07版本固化，资源从服务运行读 | PARTIAL | 配置改动后同令牌未完全可复现 | D11 |
| J21 §18 | 独立镜像、健康及Compose启动 | Docker Compose | Backend等CAD健康，探针使用wget | CO:126、161；DO:20 | build→health→Backend | E10两个OCI平台均无wget | FAIL | 启动链可阻断 | D01 |
| J22 §18.1 | 共享块特征缓存、逐层资源释放 | Python/ezdxf | 内存保有绘图对象并逐图处理 | ENT:141；PIPE:45 | expand→逐图 | E03 单文件与RSS | PARTIAL | 未证明定义只算一次/逐楼层释放 | 做缓存命中/heap剖析 |
| J23 §18.1 | 空间索引、图像预算、拓扑上限 | Shapely/OpenCV/NetworkX | STRtree与逐图匹配预算 | SHT:207；SYM:335；TOP:19 | sheet→查询/必要局部 | E02/E03/A03–A05 | PASS | 最坏压测Q项 | 保留预算与报警 |
| J24 §19 | 文件引用、隔离与允许根 | Java/Python | 真实路径约束，私有几何路由 | APP:41；S:727 | HTTP→共享文件→Backend | E01 PT:262，E06匿名几何401 | PARTIAL | SVG本身继续历史公共路径，访问策略需确认 | P11 |
| J25 §19 | XREF 不访问外网或任意本地资源 | ezdxf | 记录外部引用并按本地图对象处理 | ING:36 | DWG/DXF→报告 | E03无可确认XREF场景 | UNVERIFIED | 运行网络及边界未隔离验证 | 离线样本、网络隔离观测 |
| J26 §19 | 安全SVG而无脚本/远程资源 | ezdxf/Java | 后端生成SVG、派生文件路径约束 | REN:27；S:727 | render→preview | E03十SVG可读，未单独核验生成属性 | UNVERIFIED | SVG安全策略和原图层命名需核对 | 查元素、属性、内容头规则 |

### 9.4 Backend 和转换协议

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| I01 §16.1 | POST /api/cad/imports | Spring | 保留multipart且异步入队 | C:44 upload | UI→create→queue | E02 四格式，E11 第四笔503后入库残留 | PARTIAL | 超限时客户端没有可重试作业ID | D13 |
| I02 §16.1 | GET /api/cad/imports | Spring | 列表和楼栋过滤 | C:34 list | UI→service.list | E12 运行中200 | PASS | 过滤维度未来增量测试 | 旧分页/过滤对比 |
| I03 §16.1 | GET /api/cad/imports/{id} | Spring | 详情扩展候选与运行状态 | C:39 detail | UI→service.detail | E13 真实回读 | PASS | 字段全量差异另见I32 | 发布状态契约基线 |
| I04 §16.1 | POST .../{id}/parse | Spring/PostgreSQL | 整图入队且删除原候选 | C:57 retry；S:521 | queue→worker→save | E06确认丢失，E11混跑 | FAIL | 既有人工确认保护无效 | D02 |
| I05 §16.1 | PUT .../{id}/review | Spring | 权限、版本、候选写入 | C:64 review；S:292、1041 | UI→review→DB | E05 409；E06坐标和房间失败 | FAIL | 存在数据不一致 | D03、D04 |
| I06 §16.1 | POST .../{id}/regions | Spring | 写图框后入队 | C:98 regions | review regions→queue | E01 PT:149处理区域，未发真实该POST | UNVERIFIED | 旧参数/审查保留需实测 | 通过HTTP调区、比较候选 |
| I07 §16.1 | POST .../{id}/registration | Spring | 人工控制点校验及保存 | C:92 registerSheet；S:802 | UI→Java拟合→sheet | E01 CadAffineTransformTest | UNVERIFIED | 真实端到端正负例缺失 | F83 |
| I08 §16.1 | POST .../{id}/candidates | Spring | 人工加候选 | C:86 addCandidate | UI→service→DB | E01 CadImportControllerTest，独立 HTTP 未测 | UNVERIFIED | 重复及父子关联需实测 | 人工点/室创建和回读 |
| I09 §16.1 | POST .../{id}/assistance | Spring | 辅助确认 | C:74 assistance | UI→review assistance | E01 CadReviewAssistanceTest | UNVERIFIED | 真实列表批量与权限未测 | E2E适用范围 |
| I10 §16.1 | POST .../{id}/floor-capacity | Spring | 楼层容量与既有配置 | C:80 adjustFloorCapacity | UI→building领域 | E01 CadImportReviewTest；独立未写容量 | UNVERIFIED | 历史容量和最大值需复测 | 容量调整边界 |
| I11 §16.1 | POST .../{id}/publish | Spring/PostgreSQL | 预览后事务发布 | C:105 publish；S:319 | UI→versions→正式表 | E05故障回滚和发布通过 | PASS | 全面资产组合P03–P04另计 | 保留触发器回归 |
| I12 §16.2 | POST .../{id}/cancel | Spring/FastAPI | 等待/运行取消 | C:117 cancel；Q:128 | 队列→取消旗→进程 | E11 两状态通过 | PASS | 真实CAD容器取消另验 | 保留并发场景 |
| I13 §16.2 | GET .../{id}/progress | Spring | 状态与阶段轮询 | C:124 progress；Q:209 | UI→DB进度 | E11 测到阶段和队列位置，E13读取 | PASS | 未保证每一快速阶段可见 | 保留单调和终态断言 |
| I14 §16.2 | GET .../{id}/report | Spring | 审计执行报告 | C:129 report；D:380 | 结果→DB→UI | E03与E13读，E09显示 | PASS | 指标语义见F102 | 验证空报告 |
| I15 §16.2 | GET .../{id}/issues | Spring | 读取问题 | C:135 issues；D:392 | 持久化→问题列表 | E13 正常返回，E06独立反例 | PASS | 复杂警告完整性另计 | 验证稳定代码 |
| I16 §16.2 | GET .../{id}/layers | Spring | 读取图层及覆盖 | C:147 layers | 项目配置→HTTP | E13回读 | PASS | 无自动分类承诺 | 旧记录兼容 |
| I17 §16.2 | PUT .../{id}/layers | Spring | 分类、排除并版本校验 | C:152；S:894 updateLayers | UI→JDBC | E13更新及陈旧409 | PASS | 规则自动重新计算需显式运行 | 网页再识别 |
| I18 §16.2 | GET .../{id}/geometry | Spring | 按图聚合几何和符号 | C:158；D:437 geometry | 工作台→私有几何 | E09真实绘制，E13回读 | PASS | 授权边界另计 | 多图授权 |
| I19 §16.2 | POST .../{id}/recognize-region | Spring/Python | 区域与图层条件 | C:163；PIPE:135 | 局部→排队→结果 | E07新增，E06漏相交几何 | PARTIAL | 线面匹配范围未实现完整 | D06 |
| I20 §16.2 | GET .../{id}/unknown-symbols | Spring | 未识别组回读 | C:141；D:392 | 引擎分组→UI | E03 42组，E13实际返回 | PASS | 整组学习另计 | 持续核验 |
| I21 §16.2 | GET /api/cad/symbol-templates | Spring/PostgreSQL | 模板按楼栋聚合 | EC:40；D:121 | 模板页→snapshot | E07/E13 | PASS | 缺设计院范围另计 | D09 |
| I22 §16.2 | POST /api/cad/symbol-templates | Spring/PostgreSQL | 创建及数据检查 | EC:45；D:206 | 模板页→DB | E07作业12用真实模板 | PASS | 几何特征范围另列 | 保留版本测试 |
| I23 §16.2 | PUT /api/cad/symbol-templates/{id} | Spring | 模板更新乐观锁 | EC:51；D:206 | UI→saveTemplate | E13真实PUT 200可读v2，E07陈旧PUT 409 | PASS | 历史展示另计 | 保留版本冲突 |
| I24 §16.2 | DELETE /api/cad/symbol-templates/{id} | Spring | 版本控制归档/停用 | EC:57；D:250 | UI→deleteTemplate | E07真实DELETE；E13整版创建/改/读/删和陈旧409 | PASS | 版本历史另计 | 下游引用约束 |
| I25 §16.2 | GET /api/cad/layer-profiles | Spring/PostgreSQL | 版本化列表 | EC:64；D:152 | UI→listProfiles | E13 实际200 | PASS | 作用域另验 | 保留不同楼栋过滤 |
| I26 §16.2 | POST /api/cad/layer-profiles | Spring/PostgreSQL | 创建/更新版本 | EC:69；D:167 | UI→saveProfile | E13创建、回读版本和409 | PASS | 高级作用域未实现 | D09 |
| I27 §16.2 | GET /api/cad/queue | Spring | 认证队列展示 | EC:30；Q:228 | UI→queue list | E02匿名401，E11排队位置 | PASS | 完整对象级授权另计 | 权限回归 |
| I28 §16.2 | GET /api/cad/engine/capabilities | Spring/FastAPI | 转发健康与能力 | EC:35；APP:188 | UI→Backend→FastAPI | E13真实200，E10健康链失败 | PASS | 独立服务可用，镜像未验 | D01 |
| I29 §16.3 | POST /convert/building-dxf | FastAPI/Pydantic | 真实V2调用，令牌/目录强约束 | APP:197；cad_engine/contracts.py:62 | worker→convert | E02四格式，E07重放 | DEVIATION | 原示例ID/令牌不能接受，内部客户端协同且有路径安全理由；未见批准变更记录 | 书面确认契约差异，固定契约测试 |
| I30 §16.3 | GET /health | FastAPI | 引擎与资源信息 | APP:188；EC:35 | Backend→FastAPI健康 | E13正在运行的服务200 | PASS | 镜像调用工具缺失另计 | D01 |
| I31 §16.3 | 选项、规则、模板及校验 | Pydantic | 选项被pipeline用，集合部分为Any | cad_engine/contracts.py:53、62；PIPE:93 | 请求→校验→pipeline | E02/E07可用配置，非全部可从前端控制 | PARTIAL | 缺完整嵌套协议和选项快照 | D11 |
| I32 §16.3 | 兼容响应字段及新增报告 | Pydantic | 输出dxfVersion、units 等和质量数据 | cad_engine/contracts.py:76；PIPE:204 | results→Java→UI | E02/E03 实际返回并保存 | PARTIAL | 嵌套成果类型未完整约束；旧消费者未全验证 | 字段级旧/新兼容和失败契约 |
| I33 §16.3 | 大成果共享文件、32MiB限制 | Python/Java | 共享geometry、SVG，部分候选在主结果 | D:112；PIPE:177、204 | 产物→path→Backend | E03 10几何和SVG，未压32MiB | PARTIAL | 大文件多候选主响应边界风险 | 压测文件分片和端到端上限 |
| I34 §16.3 | 按令牌原子状态文件、轮询 | FastAPI/Spring | 原子写与进度读回 | APP:53；Q:149、209 | 状态→Backend→UI | E11实进度和同令牌恢复 | PASS | 长失联另计J14 | 保留多进程重启 |
| I35 §16.2、§19 | 角色、状态、版本及跨资源访问 | Spring Security | 普通读/管理员写；部分写要求版本 | C:25、64、105；EC:24、45；D:338 | Auth→验证版本→service | E02认证401，E05/E13冲突，未测试全部角色 | PARTIAL | 对象级授权和权限组合缺独立实证 | 真实非管理员、其他楼栋、锁冲突 |

### 9.5 PostgreSQL 模型、历史兼容、发布和文件

V2 对旧任务增加 `source_format varchar(16)` 和 `v2_result_token uuid`，对图层添加分类及证据，对图纸增加几何引用和配准 JSONB。房间与点新增 `floor_x/floor_y double precision` 与 `transform_version integer`。运行表有唯一 UUID、单 RUNNING 部分唯一索引、同任务活跃部分唯一索引，以及 `queued_at,id` FIFO 索引。模板/profile 以可空楼栋 FK 确定作用域，版本为正整数，几何、证据和判定使用 JSONB。候选表按 `sheet_id,engine_key` 唯一，房间几何关联房间候选、坐标图和变换版本。正式规划成果按 `job_id,feature_type,candidate_id` 唯一，保留任务引用。E04 验证增量迁移实际执行，D03/D04 是写入语义缺陷。 [V2 增量迁移](../../../backend/src/main/resources/db/final-schema/V2__cad_recognition_engine.sql)

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| M01 §17.1 | 保留现有 CAD 表和字段 | Flyway/PostgreSQL | 增量升版，既有表及数据保留 | SQL:1；db/final-schema/V1__final_schema.sql | Flyway→历史实例 | E04旧应用建表再实际升级 | PASS | 生产全集未接触 | 上线前影子快照复演 |
| M02 §17.2 | cad_parse_runs | PostgreSQL | 状态、令牌、类型、快照、单RUNNING索引 | SQL:12、28；Q:43 | 入队→领取→归档 | E04/E11 实状态时间 | PASS | 长期孤立另计 | J14 |
| M03 §17.2 | cad_symbol_templates | PostgreSQL | 模板 JSONB/版本/楼栋 | SQL:49；D:206 | CRUD→快照 | E07/E13真实版本 | PASS | 高级作用域另验 | F38 |
| M04 §17.2 | cad_layer_profiles | PostgreSQL | JSONB/范围/版本 | SQL:62；D:167 | CRUD→快照 | E13写读及旧版本409 | PASS | 历史版本浏览另验 | D09 |
| M05 §17.2 | cad_symbol_instances | PostgreSQL | 原始符号与证据实体 | SQL:73；D:418 | 识别→storeExtras | E02/E03/E13 真实符号 | PASS | 真实质量另计 | Q项 |
| M06 §17.2 | cad_room_geometries | PostgreSQL | 房间多边形持久化 | SQL:81；S:870 | detect→store/review | E02成面，E06坏几何入库 | PARTIAL | 几何约束现实现不足 | D04 |
| M07 §17.2 | cad_candidate_evidence | PostgreSQL | 各类型证据 JSONB | SQL:90；D:401 | 候选→evidence→UI | E02/E03据源 | PASS | 等级准确率另验 | F90 |
| M08 §17.2 | cad_unknown_symbol_groups | PostgreSQL | 识别分组分别保存 | SQL:99；D:392 | 分组→API | E03/E13实记录 | PASS | 作用域功能另计 | F40 |
| M09 §17.2 | cad_recognition_issues | PostgreSQL | 问题清单按运行持久化 | SQL:107；D:362、392 | engine→saveRunReport→issues | E03/E13实记录 | PASS | 覆盖不足另计 | D12 |
| M10 §17.2 | cad_cabinet_candidates | PostgreSQL | 资产暂存 | SQL:114；D:418、461 | 候选→人工→发布 | E02/E05真写 | PASS | 覆盖质量F61 | 标注场景 |
| M11 §17.2 | cad_device_candidates | PostgreSQL | 设备暂存 | SQL:123；D:418、461 | 候选→人工 | E03资产，E13设备键回读 | PARTIAL | 具体设备有效性及关联待验 | D12/P03 |
| M12 §17.2 | cad_route_candidates | PostgreSQL | 规划线路几何暂存 | SQL:132；D:418、461 | topology→计划 | E02/E05生成，E06漏分支 | PASS | 持久化原子需求通过，业务算法独立F74 | 保持感知错误反例 |
| M13 §17.2 | cad_topology_candidates | PostgreSQL | 显式规划关系暂存 | SQL:141；D:418、461 | 连接证据→预览 | E02/E05入候选 | PASS | 真正CREATE Link未证 | P04 |
| M14 §17.2 | 无PostGIS，必要业务实体才入库 | PostgreSQL/JSONB | 原图/逐图几何留文件，概况入库 | SQL:151；D:112；PIPE:177 | engine文件→必要对象JDBC | E03 图元201473未全量导入 | PASS | 大规模读性能另验 | 查数据库增长 |
| M15 §17.3 | 原始、楼层、百分比及边界一致 | PostgreSQL/OpenLayers | 识别保留多套坐标，复核漏同步 | S:802、1041；SQL:1 | 图→变换→复核 | E06 30→41且floorX不动 | FAIL | 数据空间不一致 | D03 |
| M16 §17.3 | 配准版本可追溯 | PostgreSQL | 当前版本落字段，多版本轨迹有限 | S:802；D:401 | registration→current transform | E03版本数据，E06编辑未跟随 | PARTIAL | 未证完整历史追溯 | 保存每次变换快照和数据消费者 |
| M17 §17、§19 | 候选隔离、源只读、格式迁移 | Spring/PostgreSQL | 正式表仅发布写；旧待审和SVG保留 | SQL:1、151；S:319 | 候选表→确认批次 | E04/E05实库验证 | PASS | 生产库迁移时长未测 | 备份上做版本复演 |
| P01 §13、§19 | 发布前创建/关联/编辑预览 | Spring/Vue | 预览显示计划和必要账号 | S:912；UI:804 | workbench→preview | E05事务前真实回读 | PASS | 设备范围详见P03 | 预览与实际受影响记录验同 |
| P02 §13、§19 | 版本冲突、防重复及回滚 | Spring/PostgreSQL | 锁定复核版本、事务发布 | S:319；C:105 | 版本→锁→事务 | E05 409/500/成功/重复409 | PASS | 真实设备副作用未测试 | 保留七表故障复验 |
| P03 §10、§13 | 复核新设备、关联已有、U位/身份 | Spring/PostgreSQL | 部分设备动作实现，平面柜发布有效 | S:319；CadPlanPublication.java:20 | 确认→计划→资产 | E05只有机柜，实际设备类型欠测 | PARTIAL | DTU、配线架、交换机等资产语义未闭合 | 按设备接入协议做隔离测试 |
| P04 §11.2 | 明确证据时仅生成规划Link | Spring/PostgreSQL | 正式规划走已有PortTopologyService | S:319；CadPlanPublication.java:20 | TOPOLOGY→PortTopologyService | E05选择PLAN，未执行CREATE Link | UNVERIFIED | 规划记录与RFID实际连接并存尚未跑 | 用独立两端资产验证事务及无覆盖 |
| P05 §19 | 历史已发布不被重识别改写 | Spring/PostgreSQL | 拒绝PUBLISHED重识别 | Q:43；S:319 | 请求→状态门 | E04历史数据保留，E05拒绝409 | PASS | 未发布确认缺陷单列F99 | 复验历史SVG与正式对象 |
| P06 §19 | 重识别版本与人工确认 | PostgreSQL | 局部保留，整图重建 | S:521、684 | 运行→合并/重建 | E07局部通过、E06整图失败 | FAIL | 已确认未发布丢失 | D02 |
| P07 §17 | 历史候选/图纸兼容升级 | Flyway | 实际增量，旧运行任务明确失败 | SQL:1；db/final-schema/V1__final_schema.sql | V1应用→V2启动 | E04真实Flyway与历史版本 | PASS | 一组受控历史数据 | 上线前恢复旧备份演练 |
| P08 §7、§17 | 规则和模板版本 | PostgreSQL | 快照保存目标版，当前模板增版 | D:206；Q:43 | 模板→run snapshot | E07实际版本，E13陈旧版本拦截 | PARTIAL | 规则/模板历史查看和原快照全面不变未证 | 可查历史摘要与版本兼容 |
| P09 §20.4 | 只发布有效真资产，边界不能错误落库 | Spring/PostgreSQL | 局部几何逐环，缺拓扑校验 | D:313；S:870 | review→geometry | E06 无效面200持久化 | FAIL | 正式空间边界错误 | D04 |
| P10 §16、§19 | 几何路径和受控存储 | Java/Python | 共享根实路径校验，私有几何 | APP:41；D:112、437 | 文件→校验→响应 | E01 PT:262，E13授权几何读，E06匿名401 | PASS | 公开预览另验P11 | 保持路径白名单 |
| P11 §19 | SVG 隔离、安全浏览和授权 | ezdxf/Rule | 现有公开uploads预览路径保留 | REN:27；S:727 | SVG→通用静态映射 | E06匿名预览200，历史行为兼容 | PARTIAL | 若要求图纸保密需访问授权和SVG内容复查 | 明确预览访问策略及兼容迁移 |

### 9.6 原始质量阈值和性能

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| Q01 §20.2 | DXF 文件解析成功率≥99% | ezdxf | ASCII/Binary可解析 | ING:36；PIPE:45 | upload→parse | E02/E03 两种受控和一张工程图；无规定比例真实语料 | UNVERIFIED | 不能推导99% | 独立按版本、规模采样 |
| Q02 §20.2 | 楼层及图框准确率≥95% | Shapely/ezdxf | 参考图5层10片 | SHT:272 | discover→candidate | E03计数相同；无标注图框与层号对应 | UNVERIFIED | 计数不能证明正确 | 标注框/层/专业、逐图比 |
| Q03 §20.2 | 标准符号精确率≥98% | NumPy/OpenCV | 有图块、矢量和图像证据 | SYM:335 | 模板→匹配 | E01/E07受控，E03未标 | UNVERIFIED | 误检分母未知 | 标注精确率含错类 |
| Q04 §20.2 | 标准符号召回率≥95% | NumPy/OpenCV | 支持从几何生成 | SYM:335；PIPE:109 | 选图→符号 | E03未标注参考原图 | UNVERIFIED | 漏检数未知 | 真实标准符号集 |
| Q05 §20.2 | 非标准符号召回率≥90% | NumPy/OpenCV | 未知和模板匹配 | SYM:335、505 | 候选→模板/未知 | E01打散正向，E07模板反例 | UNVERIFIED | 总非标准符号种数未知 | 按专业模板冻结，盲测 |
| Q06 §20.2 | 编号关联准确率≥98% | SciPy | 多证据与最优分配 | SYM:401 | 标签→点ID | E03 229最优+1引线，无正确编号标注 | UNVERIFIED | 323仅文字不能算成功 | 人工CAD符号/文字对应真值 |
| Q07 §20.2 | 房间F1≥95%及边界重合度 | Shapely | 187附多边形 | SP:99 | 墙线→空间 | E03无边界真值；E06证明复核校验缺陷 | UNVERIFIED | 房间文本候选无法计入空间正确 | 冻结F1、IoU与边界口径 |
| Q08 §20.2 | 点归属准确率≥95% | Shapely | 点面空间查询 | SP:215；SYM:524 | 点→归属 | E02 两点，E03 6建议未标 | UNVERIFIED | 失败和拒答率未知 | 房间-信息点配对标注 |
| Q09 §20.2 | 明确证据规划连接精确率≥98% | NetworkX | 标注连接候选 | TOP:111 | 线及标注→规划 | E02一候选，E03无路线，E06分支反例 | UNVERIFIED | 工程真值缺失 | 建双端关系与无证据交叉标注 |
| Q10 §20.2 | 已确认业务资源静默覆盖为0 | PostgreSQL | 已发布保护，有未发布确认丢失 | S:521；Q:43 | 重新识别→回写 | E05 Published拒绝，E06未发布确认1→0 | FAIL | 未发布确认丢失；已发布正式对象保护见P05，未覆盖各种资源的生产零覆盖 | D02 |
| Q11 §20.2 | 生产单并发≤1 | Compose/PostgreSQL | 双层限制 | SQL:28；APP:197 | queue→worker | E11本机≤1；E10 Linux未运行 | UNVERIFIED | 未量化生产配置与多入口持续压测 | J15 |
| Q12 §20.3 | ≤10 MiB且≤30秒 | Compose | 可执行小图 | CO:147；APP:121 | 部署→识别 | E02小图可执行，未在指定资源压测 | UNVERIFIED | CPU/内存不同 | 2核4GiB实测 |
| Q13 §20.3 | 10–30 MiB且≤60秒 | Compose | 23.66 MiB实图本机执行 | CO:147；PIPE:45 | 部署→识别 | E03 15.478s、16.78s两口径 | UNVERIFIED | 未施加目标限额，单样本无稳定性 | 同图在cgroup多轮 |
| Q14 §20.3 | 30–50 MiB且≤120秒 | Compose | 通用队列和资源上限 | CO:147；APP:121 | 部署→识别 | 无该档真图及限额数据 | UNVERIFIED | 最坏条件未知 | 补分档样本 |
| Q15 §20.3 | 50–100 MiB且≤300秒 | Compose | 通用队列和资源上限 | CO:147；APP:121 | 部署→识别 | 无该档真图及限额数据 | UNVERIFIED | 最坏条件未知 | 补分档样本 |
| Q16 §20.3 | 100–256 MiB完成或提示切分 | Compose | 超限有提示实现 | APP:121 | supervise→report | E08 超时提示，未测该尺寸档 | UNVERIFIED | 峰值、Linux OOM 及用户体验 | 容器压测下判断拆图信息 |
| Q17 §20.1、验收9 | 指定测试体裁覆盖、多端口到四口 | ezdxf/LibreDWG/Python | 同表列图样由F01–04、F08、F21–24、F31、F34、F43、F48、F55、F75覆盖 | PT:74、88、112、171、198、210；ING:36 | 受控与工程图→应用 | E01–E03；无独立四口、墙侧、项目DWG/XREF和大图标注 | PARTIAL | 基础图纸清单还未闭环 | 补缺样本，保留原分母 |
| Q18 验收9、§14 | 图元覆盖率和未知/重复/人工修正 | ezdxf/Python | 统计原始类型、候选与未知 | PIPE:204；REG:84 | report→交付数据 | E03 98.23%、42组、4同号额外；真实修正数未知 | PARTIAL | 分母偏差，无法评估真实误差 | 标注导出、统一覆盖口径 |
| Q19 验收9、§20.3 | 新旧对照、阶段性能和资源监控 | Python/Compose | 同图离线旧版与V2真实对比 | PIPE:45、204；旧 app.py | 原图→新旧识别 | E03 同图耗时CPU/RSS见§7 | PARTIAL | 目标容器缺失，单实图不足 | 同批标注图扩展到全分档 |

### 9.7 原系统业务回归与运维

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| R01 验收10、§20.4 | 楼栋楼层管理 | Spring/Vue | 旧Controller及台账 | BuildingController.java:32；FloorController.java:34 | 台账→REST→DB | E12 3项200，E05楼层创建 | PASS | 限定此次读取和CAD写入边界 | 目标容器回归 |
| R02 验收10、§20.4 | 房间与弱电间管理 | Spring/Vue | 旧房间资源及CAD发布 | RoomController.java:30；S:319 | 台账→DB | E12 rooms 200，E05房间写入 | PARTIAL | 弱电间专项还缺；新几何反例 | D04与类型独立验收 |
| R03 验收10、§20.4 | 机柜和U位管理 | Spring/Vue | 可视化和上架原入口 | RackController.java:157；DevicePlacementServiceTest.java | 机柜→visualization | E12机柜/可视化200，E01 单测 | PARTIAL | 真实并行上架操作未跑 | 设备数据下做U位回归 |
| R04 验收10、§20.4 | 设备和型号管理 | Spring/Vue | 未发现业务服务直接修改 | DeviceController.java:30；DeviceTemplateActionController.java:104 | 台账→模型→设备 | E12两读200；E01 existing tests | PARTIAL | 实际全生命周期及型号维护未验证 | 真实设备和型号编辑 |
| R05 验收10、§20.4 | DTU及电子配线架 | Spring/MQTT | 独立于识别计算 | NmsDtuPortalController.java:40；NmsDtuPortalControllerTest.java | 查询→设备接入 | E12 DTU读200；无现场回包 | UNVERIFIED | 连接和面板状态未测 | 实物MQTT属性及状态 |
| R06 验收10、§20.4 | 信息点管理 | Spring/Vue | 台账读取、复核发布 | InfoPointController.java:40；S:319 | 台账→已发布资源 | E12 200，E05发布两点 | PARTIAL | CAD拖动坐标一致性缺陷 | D03，原常规链路复测 |
| R07 验收10、§11.2 | 静态规划链路 | Spring/Vue | 原计划入口与CAD规划图层并存 | RackTopologyController.java:35；S:319 | 架→plans，CAD→规划图层 | E12读200，E05 PLAN，E01 PortTopologyServiceTest | PARTIAL | 实际创建和RFID独立性待验 | P04 |
| R08 验收10、§20.4 | MQTT设备接入及并行消息 | Paho/Spring | 服务仍独立，隔离环境未接业务Broker | MqttInboundMessageServiceTest.java；PahoMqttGatewayTest.java | Broker→服务→业务事件 | E01通过；E12不涉及设备消息 | UNVERIFIED | 目标Broker/设备独立运行未验证 | 采集 Topic 与实际完整响应 |
| R09 验收10、§20.4 | SNMP采集并行 | SNMP/Spring | 未发现生产组件直接改动 | NmsSnmpPollingServiceTest.java；SnmpMacScanServiceTest.java | 交换机→轮询→数据 | E01测试通过，E12无真实交换机 | UNVERIFIED | 真实轮询、网络状态未验证 | 负载下确认真实设备指标 |
| R10 验收10 | RFID链路核验 | Spring/设备 | 计划与真实连接服务边界仍在 | PlannedLinkVerificationServiceTest.java；PortLinkStatusServiceTest.java | 设备→核验→物理链 | E01测试通过，E05无实物 | UNVERIFIED | 物理跳线、设备回包未验证 | 真实串接电子配线架 |
| R11 验收10、§20.4 | 告警及工单 | Spring/Vue | 原路径在识别时可读 | AlertCenterController.java:30；WorkOrderActionServiceTest.java | 告警→工单 | E12三个读200；E01生命周期测试 | PARTIAL | 真实告警触发和工单写流程未跑 | 与设备并发进行处置 |
| R12 验收10 | 综合运营大屏 | Spring/Vue | 摘要接口可同时读取 | DashboardController.java:32；Phase2DashboardController.java:19 | 前端→摘要查询 | E12摘要与真实浏览器大屏 | PARTIAL | 业务实况、大屏实时交互未独验 | 接真实设备的看板回归 |
| R13 验收10、§17 | 已有CAD任务及已发布底图 | PostgreSQL/SVG | 增量升级与已发布引用 | SQL:1；S:319 | 历史库→V2→旧SVG | E04 成功；旧应用实建库 | PASS | 目标生产快照尚未验证 | 目标备份镜像迁移 |
| R14 验收10、用户替换指令 | 代码范围及无未经授权业务重写 | Git | 差异主要新CAD和现有页面对接 | CO:126；UI:390；C:25 | V1→V2 git diff | E12 比对，不含设备服务直接改动 | PASS | 接口影响依赖具体业务 | 持续范围审查 |

### 9.8 算法验收索引（输入、处理、阈值及复杂度见 §5）

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| A01 §4.2、T04 | 原始图块及标准几何 | ezdxf | 递归展开和来源语义 | ENT:26、141 | loader→Drawing | E01嵌套/E02 结果 | PARTIAL | 复杂镜像、视口和层边界待补 | F09–F15 |
| A02 §7、T08 | 图例和符号关联 | Shapely/SciPy | 局部图形文字关联 | SYM:293 | sheet→legend | E01 PT:182；E03 10条 | PARTIAL | 复杂说明与跨列描述 | F31–F32 |
| A03 §7.3、T10 | 矢量特征和形状匹配 | NumPy/SciPy | 归一化、k-d tree和预算 | SYM:106、165、335 | glyph→vector | E01 PT:210 真匹配 | PASS | 有控制正例，质量指标未外推 | Q03–Q05 |
| A04 §7.3、T11 | 局部图像匹配 | OpenCV | 局部光栅和matchTemplate | SYM:154、368 | vector逃逸→图像 | E07 明确误接受 | FAIL | 禁缩放合同失效 | D05 |
| A05 §6、§8、§18 | 空间索引和候选搜索 | Shapely/SciPy | 实际索引和近邻过滤 | SHT:207；SP:215；SYM:214 | 图元→候选 | E02/E03 正常执行 | PASS | 稠密性能另验 | J23 |
| A06 §8.1、T13 | 断点与门洞 | SciPy/Shapely | 修复阈值和门闭合 | SP:53、73 | groups→linework | E01 PT:171；E03桥接诊断 | PARTIAL | 对复杂工程门、断点误连不详 | F42–F43 |
| A07 §8.1、T13 | 多边形与修复 | Shapely | 自动polygonize/make_valid | SP:99；D:313 | 空间→复核几何 | E02/E03 输出，E06复核入坏面 | PARTIAL | 总体使用几何仍有链路漏洞 | D04 |
| A08 §9.2、T14 | 编号最优匹配 | SciPy | 局部矩阵和阈值 | SYM:401 | 标签→glyph | E02两点关联，E03实测229 | PARTIAL | 大簇退化及复杂引线 | Q06 |
| A09 §8.3、T15 | 空间归属 | Shapely | 包含、墙邻域及歧义 | SP:215、221；SYM:524 | 点→空间 | E02正确两点，墙和歧义未测 | PARTIAL | 落墙边界分类未证 | Q08 |
| A10 §11.2、T17 | 节点边和线路拓扑 | NetworkX/Shapely | 图及显式节点 | TOP:19、128 | route→graph | E06 T反例 | FAIL | 应连未连 | D06 |
| A11 §12、T18 | 多专业配准 | NumPy/SciPy | 主辅图、残差与人工拟合 | REG:23、84；S:802 | floor→registration | E01/E03，E06坐标反例 | PARTIAL | 异源版本及编辑待补 | D03/F82–F86 |
| A12 §12、T18 | 去重和融合 | NumPy/SciPy | 同号同层建议 | REG:84；PIPE:177 | 融合→问题 | E03重复记数 | PARTIAL | 缺统一证据融合和跨对象覆盖 | F85 |
| A13 §14、T19 | 置信、证据及诊断 | Python/PostgreSQL | 规则+证据分离 | SYM:524；PIPE:204；D:380 | 证据→报告→复核 | E03真实全LOW点、E06异常 | PARTIAL | 口径和冲突处理未齐 | D11/D12 |


### 9.9 技术组件及关键架构约束（许可与锁定凭据见 §3）

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| H01 §2.1 | ezdxf 负责标准解析 | ezdxf | 读/恢复、实体、渲染均执行 | ING:36；ENT:141；REN:27 | 原图→统一表示 | E02/E03/E08 | PASS | 职责落实，复杂内容另列F | 持续覆盖本地版本 |
| H02 §2.1 | LibreDWG 转换 | LibreDWG | 固定源包构建dwg2dxf | ING:46；DO:2 | DWG→DXF→ezdxf | E02六版本通过，E08负向 | PASS | 发行许可材料需交付确认 | 入镜像测试并发布材料 |
| H03 §2.1 | Shapely 房间、空间索引和归属 | Shapely | 成面、索引、归属执行 | SP:99、215；SHT:207 | 几何→space/index | E02实房间和归属 | PASS | 复核写入另列D04 | 共享拓扑有效性标准 |
| H04 §2.1 | NumPy 矢量矩阵 | NumPy | SVD、变换和矢量特征 | REG:23；SYM:106、165 | geometry→numpy | E01/E03工程调用 | PASS | 配准覆盖另列F82–F86 | 保持模型数值基准 |
| H05 §2.1 | SciPy 空间匹配及最优关联 | SciPy | cKDTree、linear_sum_assignment | SYM:401；SP:53 | 候选→SciPy→关联 | E03 229个关联 | PASS | 准确率独立Q06 | 标注真值 |
| H06 §2.1 | OpenCV Headless 专业符号局部匹配 | OpenCV | 实际图像匹配但尺度策略失效 | SYM:154、368 | 矢量逃逸→图像 | E07 图像分支实际执行且错收 | PARTIAL | 组件接入，设计功能未完整 | D05 |
| H07 §2.1 | NetworkX 线路拓扑 | NetworkX | 实际图计算，T形输入缺陷 | TOP:19、100、111 | 线路→图 | E02/E06 | PARTIAL | 组件无替换，构图语义有缺口 | D06 |
| H08 §2.1 | FastAPI 内部HTTP | FastAPI | 健康与转换端点、流式限制 | APP:188、197 | Backend→HTTP→worker | E02/E08/E13 | PASS | 镜像探针另计 | D01 |
| H09 §2.1 | Pydantic 结构化验证 | Pydantic | 顶层和区域校验、内层部分Any | cad_engine/contracts.py:62、76 | HTTP→model_validate | E02/E08 | PARTIAL | 协议弱类型部分 | D11 |
| H10 §2.1 | PostgreSQL 持久化 | PostgreSQL | 任务、模板和候选实际写入 | SQL:12、49；S:319 | JDBC→业务/候选表 | E04/E05/E11/E13 | PASS | 历史数据范围另列M01/P07 | 目标库复演 |
| H11 §2.1、§13 | Vue3、OpenLayers | Vue/OpenLayers | 生产工作台和GUI复核集成 | UI:390；CadDrawingViewer.vue:119 | HTTP→map/controls | E09 多尺寸与界面 | PASS | 组件职责接入，复核功能缺陷独列 | F89–F106 |
| H12 §2.1、§18 | Compose独立部署与资源控制 | Compose | 有容器定义及资源限制，探针坏 | CO:140、147、160；DO:20 | Linux→Compose→CAD | E10有实际基础镜像核查，目标部署未跑 | FAIL | 阻断启动与运行验证 | D01、J15 |
| H13 §2、§22 | 保留Spring、Vue、OpenLayers和PostgreSQL | Spring/Vue/PostgreSQL | 原业务栈和路由继续运行 | C:25；UI:390；SQL:12 | 浏览器→Backend→数据库 | E02/E05/E09/E12 | PASS | 个别功能的无退化另计 | R项 |
| H14 §2、§19 | 独立边界、不写业务库和CPU矢量优先 | Python/Java | 独立服务文件协议，局部图像回退 | APP:121、197；SYM:335；W:88 | engine→共享卷→Java审查 | E02/E07 | PASS | 机器可部署见J21 | 保持只读输入 |
| H15 §2、§3、§22 | 无额外MQ/GPU/LLM/VLM及常态V1 | Git/Compose | 单V2路径，DB队列，复用存量栈 | CO:140；APP:197；Q:43 | 后台→队列→Python | E02、E11和父提交范围 | PASS | 退役条件T27未满足 | 旧版离线工件不常态执行 |

### 9.10 补充细化要求

| 编号及出处 | 原始要求 | 组件 | 实际实现 | 源码位置 | 业务调用链 | 测试及结果、运行证据 | 状态 | 差异及风险 | 修复或复验 |
|---|---|---|---|---|---|---|---|---|---|
| F107 §3.2 | 任务和复核发布生命周期 | Spring/PostgreSQL | 九态含READY和PUBLISHING，人工复核不占识别槽 | Q:86、167；S:305、334 | upload→run→review→transaction | E05及E11实测排队、复核和发布 | PASS | PUBLISHING 在发布事务内 | 保持任务态与运行态回归 |
| F108 §5.2 | 结构、网络、机房、系统、详图、未知与平面分路 | Python | 完整专业枚举的关键词；SYSTEM_DIAGRAM/DETAIL非平面 | SHT:20、78；PIPE:93 | 标题→专业→分支 | E01多专业，E03弱电/安防 | PARTIAL | 无多专业全部独立真值，以及立面/系统候选算法不全 | 真实细分类别确认 |
| F109 §5.3 | 标准层模板，屋顶/夹层/范围 | Python/Spring | 标题正则支持部分空间，不凭空造已安装设备 | SHT:15、150；S:319 | 标题→候选→人工发布 | E01层名受控，跨度模板未独验 | PARTIAL | 重复标准层待显式建模板 | 3–10层标准图测试 |
| F110 §8.1 | 柱体/图框误检过滤、无名和重名问题 | Shapely/Python | 有限筛选和证据提示 | SP:99；SHT:216 | polygon→过滤→问题 | E03开放边界与闭合诊断见§7 | PARTIAL | 未验证柱多建筑及墙厚独立错误 | 标注错误空间与复核流程 |
| F111 §8.2 | CAD八种空间亚型及原互斥约束 | Python/PostgreSQL | 空间子型映射到NORMAL/WIRING，而无旧字段破坏 | SP:22、207；SQL:81 | 空间类别→业务映射 | E04迁移及E05单房间 | PARTIAL | 八类型与发布映射未全验 | 八类型逐一出入库 |
| F112 §9.1 | 打印机点与设备/信息点分别建模 | Python | 部分通用模板配置，设备与点路径分开 | SYM:475、560 | 底层glyph→asset/point | E06两类证据样例，无打印机独立样本 | PARTIAL | 打印机/OTHER和设备图形误分类待测 | 专用点位与设备符号负例 |
| F113 §9.2 | 编号证据优先顺序 | SciPy/ezdxf | 属性/同块文字在引线和最优分配前 | SYM:401 associate_labels | 优先证据→候选ID | E01 PT:102、112，E03引线1，未跑冲突正例 | DEVIATION | 原方案的引线先于同块文字，未见顺序调整确认 | 验证冲突业务优先级及兼容 |

## 10. 源码和证据索引

| 简称 | 入口及文件 |
|---|---|
| ING · ENT · SHT | [ingestion.py](../../../cad-converter/cad_engine/ingestion.py) · [entities.py](../../../cad-converter/cad_engine/entities.py) · [sheets.py](../../../cad-converter/cad_engine/sheets.py) |
| SYM · SP · TOP · REG | [symbols.py](../../../cad-converter/cad_engine/symbols.py) · [spaces.py](../../../cad-converter/cad_engine/spaces.py) · [topology.py](../../../cad-converter/cad_engine/topology.py) · [registration.py](../../../cad-converter/cad_engine/registration.py) |
| PIPE · REN · APP · PT | [pipeline.py](../../../cad-converter/cad_engine/pipeline.py) · [rendering.py](../../../cad-converter/cad_engine/rendering.py) · [app.py](../../../cad-converter/app.py) · [test_app.py](../../../cad-converter/test_app.py) |
| C · EC | [CadImportController.java](../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java) · [CadEngineController.java](../../../backend/src/main/java/com/smartpatch/panel/controller/CadEngineController.java) |
| S · D · Q · W | [CadImportService.java](../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java) · [CadRecognitionData.java](../../../backend/src/main/java/com/smartpatch/panel/service/CadRecognitionData.java) · [CadParseQueue.java](../../../backend/src/main/java/com/smartpatch/panel/service/CadParseQueue.java) · [CadImportWorker.java](../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java) |
| SQL · CO · DO | [V2__cad_recognition_engine.sql](../../../backend/src/main/resources/db/final-schema/V2__cad_recognition_engine.sql) · [docker-compose.yml](../../../docker-compose.yml) · [Dockerfile](../../../cad-converter/Dockerfile) |
| UI | [CadImportPage.vue](../../../frontend/src/pages/CadImportPage.vue) · [CadDrawingViewer.vue](../../../frontend/src/components/CadDrawingViewer.vue) · [CadRecognitionTemplates.vue](../../../frontend/src/components/CadRecognitionTemplates.vue) |

E01 的 Java 用例与对应测试树在提交下可复查，Python 函数和行号见 PT。真实链路测试使用新建本地 PostgreSQL 16.9、Redis、构建出的应用 JAR 与 venv。方案抓取、受控 DXF/故障样本、独立脚本和控制台记录留在测试工作目录 `/tmp/spp-independent-v2-ce0798f`。未经标注的工程原图与截图不加入仓库。下面列出关键复核点，报告正文保留必要证据。 [Backend CAD 用例](../../../backend/src/test/java/com/smartpatch/panel/service) · [回归清单](../../regression/cad-building-import.md)

| 证据 | 留存记录与复核办法 |
|---|---|
| E01 | `/tmp/spp-independent-v2-{backend,frontend,build,python}.log`。在固定提交重新运行 §6 命令，读取 Maven tests/errors/skipped、Vitest 汇总和 Python 运行结果。 |
| E02–E03 | `logs/http-audit.log`、`logs/dwg-versions.log`、`logs/reference-metrics.json`、`logs/legacy.log`、`logs/bench-v2.log`。同 SHA 的原图分别送旧解析入口和 V2。逐类统计图幅、证据类型和真实进程 CPU/RSS。DWG 样本为 LibreDWG 0.13.4 源包的 `test/test-data/example_*.dwg`。 |
| E04–E05 | `logs/upgrade-v1.log`、`logs/upgrade-v2.log` 与隔离数据库。先用固定父提交构建并启动旧应用，建立旧任务与持久化文件；停止旧进程后用固定新提交读同副本。对新发布在 `cad_floor_plan_features` 的 ROUTE 插入时触发 SQL 异常，用独立连接计数确认回滚，移除受控触发器再发布。 |
| E06 | `logs/negative.log`。同一受控图由两相交专业线路、一个独立交叉和显式分支节点组成。设置持久点位百分比从30改41、保存外环之外的内环、确认点后整图重跑。回读楼层坐标、Shapely 有效性、图分量和确认数量。 |
| E07 | `logs/image-case.log`、`logs/local-and-replay.log`。无别名模板尺寸2，受控候选尺寸40，`allowScale=false`。输出证据为 `IMAGE_TEMPLATE`。局部另用双口模板，新增两条并保留已有确认。用同一个旧请求读取已完成缓存，正常请求可回读；当前运行记录不被此响应替换。 |
| E08 | `logs/fault.log`、`logs/extra.log`。受控的差错和超时只在测试目录构造。保留 504、422、原生退出码 1、结构修复成功的实际记录。 |
| E09 | `logs/browser.log` 与三张本地 PNG。Chrome 访问 Vite preview 和实际隔离 HTTP 服务，浏览器无 pageerror。按 §6 操作复验。 |
| E10 | `logs/base-layers.log`。从 Python 官方镜像 OCI 索引选择两个平台，逐层检查可执行文件清单，再对比最终阶段安装包及健康探针。实际证据和运行差距见 D01。 |
| E11 | `logs/queue2.log`。参考大图占槽，用两个账号同时发起整图、局部和上传，在独立数据库核对 FIFO、RUNNING 与 `finished_at ≤ next.started_at`。同时抽样进程命令和时间，分别验证取消、恢复与后继及时开始。追加查询显示作业 15 的状态 UPLOADED 及执行记录数 0。 |
| E12–E13 | `logs/reg-smoke-corrected.log`、`logs/screen.log`、`logs/rest-smoke-corrected.log`、`logs/extra.log`。真实运行中并发读、层/模板写读与版本冲突。HTTP 读取无法替代实际设备消息证据。 |

## 11. 交付问题与下一次验收门槛

| 问题 | 回答及依据 |
|---|---|
| 是否完全按原始方案完成编码 | 否。功能缺项与失败见 D02–D13 及 T/F/A 矩阵。整图确认、坐标、几何、拓扑及匹配均有可重复的反例。 |
| 是否采用指定技术 | 组件都已纳入，未发现用另一套依赖替换指定组件。组件是否执行与其职责是否实现完整分别审查。OpenCV、NetworkX、Pydantic 部分职责未达要求，Compose 部署未通过。 |
| 是否有未经确认的技术或架构变更 | 有。内部业务 ID/令牌收紧、编号关联证据优先级、旧引擎正式退役条件和流程存在未经明确批准的偏差。局部覆盖、模板范围、复核状态与资源恢复未达到原设计。参见 I29、F113、T27 及 D02/D09–D11。 |
| 是否仅交付接口、页面或框架 | 存在功能只交付入口或子集的情况。立面设备排列、任意框选学习、跨楼层拓扑、全对象融合等缺实际算法或完整业务闭环。文件读取、部分符号匹配、真实房间几何、排队及部分事务发布已实际执行。 |
| 是否有遗漏、简化或错误实现 | 有。问题按源码、影响和修复建议在 §4 与 §9 逐条列出。 |
| 测试覆盖不足或结果失真 | 自动化通过计数真实。多个独立反例未被现有测试阻止。553 候选数量、98.23% 解析统计和 187 个房间边界均不能登记为识别准确率或召回率。 |
| 全局单并发和资源约束是否满足 | 本机单共享根并发实验最大一个活动识别进程，取消和两服务宿主重启可恢复。目标 Linux Compose 的真实 2 核/4 GiB、容器 OOM、隔离部署重启和持续单并发仍未验收。 |
| 是否具备生产部署条件 | 否。D01 阻断部署，D02–D06 有实际数据和结果风险，标注集与目标资源现场未达到发布门槛。 |
| 还需完成什么 | 先解决部署与复核、坐标、拓扑等确定性缺陷。再补源设计功能与接口差异，确认尚待批准的偏差。最后用目标容器、独立标注样本及设备现场完成复验。 |

复验顺序如下。

1. 修复 D01–D06 和 D13，沿原正常入口复跑 E05–E08、E11。确认旧已发布资源和未发布的已确认成果均受保护。
2. 补齐 D09–D12，按矩阵补专业图层、立面、拓扑、配准、未知学习和发布实证，逐条确认 I29/F113/T27 的治理决策。
3. 使用多专业标注集和目标 Linux Compose 完成 Q、J 和 R 的未验证项。测 CPU 与 cgroup 内存，核对真实设备与消息，演练备份迁移和回滚，从而判定是否达到正式切换和退役条件。
