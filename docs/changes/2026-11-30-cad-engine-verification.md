# CAD 替代引擎验收报告

## 结论

审计基线为 `1896776b8f602e05871a7417d4fa2a2ffa820168`。审计开始时，本地 `main`、`origin/main` 和远端 `refs/heads/main` 指向相同提交。仓库可见分支的 CAD 转换链路仍使用标准库 ASCII DXF 解析器。本次验收 **未通过 CAD Recognition Engine V2 完整替代要求**。审计范围包括真实图纸链路、需求矩阵、可复现缺陷修复和回归。 [原始设计与 T01–T27](https://chatgpt.com/s/t_6b0d95d828188191aae34ba85c62467f)

实际路径为 Vue 工作台 → Spring Controller → JDBC 任务与 JVM 异步执行器 → Python HTTP 转换器或 embedded 子进程 → 解析器与 SVG → PostgreSQL 候选 → 管理员保存复核和事务发布。以当前项目有效规则作为旧版回归底线，比较原设计的新增交付项。 [项目架构](../ARCHITECTURE.md) · [发布决定](../decisions/ADR-028-building-multi-floor-dxf-review-publish.md) · [CAD 坐标和编号规则](../DOMAIN_MODEL.md#point)

本次依次核对设计和生产入口，复现并修复现有缺陷，再用真实图纸、隔离故障注入和全量自动化完成回归。以下结果按这三个里程碑记录。

## 需求、源码和验证对照

表中“部分实现”表示已有可验证能力且存在设计缺项，“缺失”表示生产入口无对应实现。自动化用例、真实图纸和隔离故障注入各提供不同层级的证据。

| 设计 | 当前实现和核查入口 | 用例和实际结果 |
|---|---|---|
| T01 旧架构及不可退化功能 | [Controller](../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)、[Worker](../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)、[Service](../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)、[工作台](../../frontend/src/pages/CadImportPage.vue) | 完成审计。角色注解、版本校验、复核、楼栋楼层容量、资源关联和事务发布走现有接口。现有实现详见实测记录。 |
| T02 Python 服务及构建 | [Dockerfile](../../cad-converter/Dockerfile)、[app.py](../../cad-converter/app.py) `Handler` | 缺失。现有标准库 HTTP 服务可启动。无 FastAPI、Pydantic、替代引擎模块或依赖锁。 |
| T03 文件标准化 | Service `validateDxf`、`sha256`；app.py `decode_dxf`、`analyze` | 部分实现。真实 ASCII DXF 输入、SHA-256 和预览通过。DWG、Binary DXF、空文件返回 400。缺少 LibreDWG、异常恢复和缺失外部引用报告。 |
| T04 原始 CAD 图元及几何 | app.py `split_sections`、`primitive`、`expand` | 部分实现。现有嵌套块、属性、圆弧、旋转文字测试通过。读取 Model Space，输出扁平几何并保留部分 handle 路径。缺失布局/视口、原始 INSERT/ATTRIB 关系模型、完整几何覆盖率，真实图纸有九类不支持实体。 |
| T05 专业渲染和坐标一致 | app.py `svg_path`、`render_svg`、`percent`；[预览组件](../../frontend/src/components/CadDrawingViewer.vue) | 部分实现。真实图纸十张 SVG 均可获取。旧版使用自绘 SVG；缺少专业 CAD 及局部图像渲染。属性点裁剪错误已用专项用例复现并修复。 |
| T06 图纸区域、楼层和专业 | app.py `TITLE_RE`、`floor_info`、`frame_candidates`、`choose_frames`、`profession`；Service `prepareRegions` | 部分实现。真实样本识别 5 层，每层弱电和监控各一张；地下层、同专业重复图、人工区域、标准层用例通过。缺少 Paper Space/Viewport 优先级、区域聚类、完整专业分类、图例和材料表排除。 |
| T07 图层分类与模板 | app.py `layer_counts`；Service `saveParseResult`、`detail`；CAD 页 | 部分实现。真实图层计数可读。无自动语义分类、遮罩/隔离、图层排除及模板保存。图层表的 `visible/selected` 字段随详情返回，缺少分类写入和转换器消费入口。 |
| T08 图例检测 | app.py `analyze` 直接在图框内搜文字；输出 `symbolMappings` | 缺失。映射是楼栋规则与内置编号规则，缺少图例区域、图形和说明关联、确认及候选排除。图框内说明文字仍可能成为候选。 |
| T09 版本化符号模板 | [编号规则控制器](../../backend/src/main/java/com/smartpatch/panel/controller/CadRecognitionRuleController.java)、[当前 Flyway V1](../../backend/src/main/resources/db/final-schema/V1__final_schema.sql) | 缺失。楼栋编号格式 CRUD 已接通；无内置/图例/框选/历史几何模板及别名、版本、作用范围。模板 CRUD 请求返回 404。 |
| T10 图块和矢量匹配 | app.py `expand`、`point_candidate` | 部分实现。已有编号命中后取显式 ATTRIB 所属插入点的路径。没有按块名/模板分类或旋转、缩放、镜像归一化后的矢量匹配。 |
| T11 局部图像匹配 | app.py 自绘 SVG，Dockerfile 无 OpenCV | 缺失。无局部图像、轮廓匹配、多尺度/旋转搜索和计算预算。 |
| T12 未知符号处理 | app.py 返回体、Controller 路由和工作台 | 缺失。无未知符号聚类、分组确认、框选学习或整组重新匹配。请求返回 404。 |
| T13 房间空间 | app.py `is_room_text`、`room_candidates` | 缺失房间几何。真实样本产出 139 个名称候选；无墙线整理、门洞补闭、polygonize、多边形过滤/重叠分析及空间子类型。当前房间类型维持 NORMAL/WIRING。 |
| T14 信息点、编号和多端口 | app.py `point_candidate`，Service `savePointCandidates` | 部分实现。真实样本 553 个均按编号文字生成；当前引擎支持显式属性块和楼栋编号规则。无引线、全局最优关联、无编号符号候选，也未区分物理符号、逻辑端口及设备/信息点。 |
| T15 信息点和机柜空间归属 | Service `savePointCandidates` 初始房间为空；[复核助手](../../backend/src/main/java/com/smartpatch/panel/service/CadReviewAssistance.java) | 缺失自动归属。真实图纸上 553 个候选初始均未确认、未分房；现有人工分配/同层校验。无多边形包含、墙边朝向/引线和歧义计算。 |
| T16 机房、机柜和设备 | app.py 房间关键词；当前 Schema 及发布事务 | 缺失专用候选链路。可把某些机房文字提为 WIRING 房间名称；无机柜、壁挂机柜、弱电箱、交换机、配线架、DTU、UPS、立面/U 位的候选、证据及发布。 |
| T17 桥架、线路和拓扑 | app.py 仅以线/多段线绘图；Service 无线路写入 | 缺失。无线路几何、断点/分支/交叉判别、跨层竖井、路径、长度校准或证据驱动 Link 候选。源图坐标仅用于图内相对位置。 |
| T18 自动配准与融合 | Service `registerSheet`、`restoreNativeCoordinates`， [CadAffineTransform](../../backend/src/main/java/com/smartpatch/panel/service/CadAffineTransform.java) | 部分实现。现有三点人工仿射和同层人工点位合并。缺少坐标系与建筑要素自动选点、相似变换优先、残差、图层叠加和对象冲突/来源融合。 |
| T19 证据和质量 | app.py `summary`、`point_candidate`；Service `detail` | 部分实现。有实体计数、未支持类型、来源坐标和确认阻断。固定小数仍用于启发式提示，缺少分维度证据、置信等级、阶段耗时、内存和质量报告。已修复转换器提示被后端覆盖的问题。 |
| T20 单并发、FIFO、取消、恢复 | [执行器](../../backend/src/main/java/com/smartpatch/panel/config/CadConverterConfig.java)、Worker、Service `markParsing`、`expireAbandonedParses`、app.py `CONVERSION_SLOTS` | 验收失败。JVM 核心 1、最大 2、队列 10，等待任务已是 PARSING；HTTP 端两个执行槽。无原子领取的持久化 FIFO、入队快照、取消、任务心跳与重启续跑。现有 parseToken 隔离旧结果。真实并行测试见下文。 |
| T21 API 和迁移 | Controller、Worker、当前 Flyway V1 | 部分实现。现有 API 和解析请求字段仍可运行。设计 §16.2 的 17 个方法/路径组合全部返回 404；§16.3 无 V2 协议版本、选项与结果字段。§17 的 12 个数据对象缺失，V1 早年的历史折叠段不是 V2 增量迁移。 |
| T22 CAD 工作台 | CAD 页、预览组件 | 部分实现。有图纸/楼层切换、坐标编辑、候选定位、人工补录和批量辅助。无多专业叠加、独立几何图层、空间多边形编辑、模板学习、保留人工结果的局部重算和完整差异发布预览。 |
| T23 模板与规则页面 | CAD 页 `openRules` 和楼栋编号规则接口 | 部分实现。编号格式管理已接通；无专业图层配置、图例/模板/未知符号和质量报告独立页签。 |
| T24 事务发布 | Service `publish`、`validatePublishReadiness` | 部分实现。现有 SQL 事务覆盖楼层、房间、CAD SVG、信息点及来源绑定；缺少机柜、空间边界、设备、线路和规划拓扑成果。识别阶段无业务资源写入。 |
| T25 性能与保护 | [Compose](../../docker-compose.yml)、app.py `expand`、`Handler`、Worker | 部分实现。256 MiB 文件、20 层深度、200 万实体、32 MiB 结果和 600 秒/660 秒超时由现有链路分别限制。生产 Compose 默认 2 CPU/2 GiB；无 4 GiB 单并发验收、每任务工作目录 2 GiB、进程内存监控或进程组取消。共享目录路径在配置 `CAD_UPLOAD_ROOT` 的 HTTP 模式检查。 |
| T26 全量测试与文档 | [CI](../../.github/workflows/ci.yml)、[回归清单](../regression/cad-building-import.md) | 本次完成可执行旧版回归与需求矩阵。完整 V2 真实图纸质量/性能/稳定性、云端部署升级和回滚均缺运行对象或验收条件。 |
| T27 退役旧解析器 | app.py、Dockerfile、Worker 及现有部署 | 缺失。唯一可运行引擎仍为旧解析器。无可执行 V2 用于对照，也没有替代后的退役证据。 |

当前 CAD 生产入口没有接入原设计的示意统计和样例候选。实际输出基于图纸，固定的房间关键词、专业/编号枚举、置信小数和生成的房间候选编号属于旧版启发式。数据库 `CANCELLED` 仅有状态约束，DWG 配置开关缺少下游支持。这两处配置或字段无法单独构成功能。 [原始设计](https://chatgpt.com/s/t_6b0d95d828188191aae34ba85c62467f) · [当前 CAD 接口](../INTERFACES.md#cad)

## 已修缺陷

- 上传内容校验曾将前 256 字节内有 `SECTION` 的普通文本作为 DXF 接受。真实 HTTP 复现中，旧版返回 200 并创建任务，随后转换器报错。新版检查开头的 ASCII DXF 组码顺序，伪造内容返回 400，保留 BOM、注释及 CRLF 的识别。回归用例为 `dxfUploadRequiresGroupCodesRatherThanASectionSubstring`。
- 图框裁剪曾先按 ATTRIB 文字位置选候选，再用 INSERT 坐标算百分比。专项用例中漏掉框内符号 D2，并错误纳入框外符号 D3。新版按符号位置裁剪，独立文字仍用文字位置，原有图纸渲染不变。回归用例为 `test_sheet_crops_attribute_points_by_symbol_origin`。
- 后端入库时丢弃了转换器 `issueMessage`，统一显示复核提示，区分不了属性块、文字候选和楼栋规则证据。新版保留来源提示与人工复核要求，已有任务保持原记录。回归用例为 `pointCandidateKeepsTheConverterEvidenceAndReviewInstructions`。

## 真实图纸和性能

本地参考图纸 24,810,394 字节（23.66 MiB），SHA-256 为 `f9d415f5c500e32992511413b105370e1511877ae96162d8785e29d0404a4de0`。图纸与原始渲染文件未纳入 Git。样本是 AC1021、图纸声明毫米单位。

| 楼层 | 房间文字候选 | 弱电图点位文字 | 监控图点位文字 |
|---|---:|---:|---:|
| 1 | 31 | 51 | 38 |
| 2 | 10 | 0 | 2 |
| 3 | 23 | 86 | 25 |
| 4 | 28 | 117 | 58 |
| 5 | 47 | 138 | 38 |
| 合计 | 139 | 392 | 161 |

图纸出现未支持的 DIMENSION 966、ELLIPSE 1,118、VERTEX 924、HATCH 230、WIPEOUT 86、SOLID 21、POLYLINE 7、SPLINE 5、LEADER 1。计数来自模型区和块定义，未换算为准确率。二层只有 2 个文字候选，继续保留异常。 [参考图纸回归基线](../regression/cad-building-import.md#当前样例基线)

| 实际运行版本 | 3 次串行解析耗时，中位数（范围，秒） | 子进程峰值 RSS 中位数（MiB） | 结果 |
|---|---:|---:|---|
| 旧解析器 `b6f4ce7` | 3.04（3.03–3.04） | 865.55 | 5 层、10 张 SVG、139 个房间和 553 个点位候选 |
| 审计基线 `1896776` | 2.15（2.14–2.17） | 671.05 | 同上，JSON 与全部 SVG 字节一致 |
| 本次修复后的旧解析器 | 2.21（2.15–2.51） | 671.50 | 同上，JSON 与全部 SVG 字节一致 |
| CAD Recognition Engine V2 | 未测 | 未测 | 仓库缺少可运行版本 |

测试使用同一 macOS 主机和 Python 3.12，通过 `/usr/bin/time -l` 记录单个转换进程。测试未施加 2 CPU/4 GiB 容器限制。隔离 HTTP 服务、真实 PostgreSQL 与 Redis 上，单次从开始上传、解析到获取全部 10 张 SVG 的墙钟时间为旧版 2.757 秒、修复版 2.740 秒。此对比只反映参考样本上的旧版迭代。

缺少人工标注和多来源图纸集，未计算解析成功率、图框准确率、标准/非标准符号精确率和召回率、编号准确率、房间 F1/边界、归属准确率或规划连接精确率。无真实不同版本 DWG、Binary DXF、缺字体/XREF 的验收集。候选数量、百分比坐标、置信值及图形文件相等均不构成真实识别准确率。

## 运行、发布与历史数据验证

| 操作 | 实际结果 |
|---|---|
| 上传及增量兼容 | 隔离 PostgreSQL 16.9 空库通过 Flyway 应用 V1。旧 JAR 上传实图并生成候选，更新 JAR 后 Flyway 校验已应用版本，原任务的完整详情 JSON 和 10 个预览引用保持相同。源码未改动 Flyway 迁移。 |
| 真实图纸上传和查看 | Chrome 使用生产构建页面实际上传参考 DXF。后台解析后显示 5 层，首层 31 个房间候选、89 个点位。切换专业图、缩放、定位、编辑提示及新标签打开帮助通过。已发布任务的配准编辑入口隐藏。取候选之前未创建楼层、房间或信息点。 |
| 单并发和过载 | 3 个并发请求提交同一份真实图纸，2 个返回 200，各生成 10 张图，1 个返回 503。实际同时有 2 个解析子进程，二者 RSS 合计采样峰值约 1,342.4 MiB。文件 SHA-256 一致。单并发要求明确失败。暂停转换器后用 1 份实图和 12 份最小 DXF 压测 Backend，12 项显示 PARSING，第 13 项返回 503 且只有该项 FAILED。期间设备、楼层、告警、端口读取均返回 200。 |
| 重启和队列恢复 | 暂停隔离转换器，提交两份真实图纸后强制停止 Backend。两项都保存为 PARSING、15%，新 Backend 未自动续跑。将时间推进到弃置阈值后，定时清理由 PARSING 改为 FAILED。手工重试一项后，保留的实图重新生成 10 张图及 553 个点位候选。 |
| 超时与取消 | HTTP 测试实例将子进程时限设为 0.15 秒。实图触发 HTTP 504，解析子进程退出，Backend 保存 FAILED 和业务错误，未保存候选。生产 600 秒完整时长、进程组取消和转换器重启恢复未完成验收。取消请求实测 404。 |
| 权限 | 管理员实际上传、复核、发布，未登录访问任务返回 401。Controller 测试核对写操作角色注解。当前 V1 的 `app_user` 仅支持 ADMIN/SUPER_ADMIN，独立普通只读账号场景未能在现行角色模型实测。 |
| 基础配准 | 对真实参考图首层监控图提交 3 组归一化恒等控制点，38 个点改用主图坐标系并保持待确认。共线控制点返回 400，旧复核版本返回 409。此测试覆盖变换与状态联动，真实配准残差和专业图对齐精度缺少控制点标注。 |
| 保存、阻断与事务 | 选取真实候选组成隔离发布子集，用手工指定关联测试业务写入。未关联房间阻止发布，旧复核版本拒绝保存和发布。用临时 PostgreSQL 触发器在信息点写入前注入失败，响应 500。任务保持 READY_TO_PUBLISH，楼层、房间、底图、标记、信息点、批次和绑定与事务前快照一致。 |
| 发布与既有资源 | 移除故障注入后成功发布，新建 1 层、1 房间、2 信息点和 2 张 CAD SVG，共 6 条来源绑定。已有关联楼层、手工图、房间、信息点及标记坐标逐行相同。Chrome 楼栋管理读取已发布的 `[CAD]` 底图，并缩放至 125%。再次发布和已发布任务重解析均返回 409。业务写入验证使用测试复核关系，无法据此评价现场房间归属。 |

## 回归与剩余验收

- 同一次代码修复的全量自动化结果为 Backend `mvn -B verify` 495 项、Frontend `npm test` 145 项、Python 转换器 `unittest` 18 项，全部通过。生产前端构建通过，Vite 保留既有大 chunk 提示。生产构建的账号保护与设备刷新 Playwright 回归共 9 项通过，跨 3 个分辨率。
- 复用现有 DB/Flyway 基线及真实 HTTP 接口。业务层验证使用隔离 PostgreSQL/Redis，MQTT Broker 未连接，现场 DTU、SNMP、告警并发、生产 Docker Compose、容器内存压测及云端部署仍待验。旧版运行结果不能覆盖这些条件。
- 审计没有变更设计验收阈值，历史回归用例继续保留。V2 缺失算法、接口和调度需另行获得实际实现才能复验。真实标注样本、真实异常 DXF、DWG/Binary DXF、多供应商图纸、墙边点位及桥架交叉等验收仍缺数据或运行对象。
- CAD 原图与 SVG 继续通过共享上传路径提供。当前安全配置允许匿名访问已知的 `/uploads/**`，本地 SVG GET 实测通过。图纸资源授权仍依赖部署边界和既有存储策略。 [安全配置](../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)
