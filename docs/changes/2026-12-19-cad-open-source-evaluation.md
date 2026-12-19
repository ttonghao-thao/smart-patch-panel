# CAD-03 参考 DXF 复测与开源组件选型

2026-12-19，在 `fix/cad-recognition-audit` 的 `5a76e32` 上完成离线诊断和一项开源几何模块对照。建议保留 V2，先验证房间轮廓与符号编号关联。没有发现可原样替换整条管线并已证明效果更好的项目。本文记录调研，未改变 [有效决定](../DECISIONS.md)、代码、依赖、数据库、权限、接口或部署。

## 当前实现

1. [导入页](../../frontend/src/pages/CadImportPage.vue) 选择已有楼栋，按[接口](../INTERFACES.md#cad)上传。Java [队列](../../backend/src/main/java/com/smartpatch/panel/service/CadParseQueue.java)保存规则快照并排队。[Worker](../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java) 经 `POST /convert/building-dxf` 传递 2.0 请求、执行令牌和共享目录路径，从文件读取结果。
2. [独立容器](../../docker-compose.yml)默认上限 4 CPU、8 GiB，单任务、600 秒，进程内存配置 3584 MiB。[格式处理](../../cad-converter/cad_engine/ingestion.py)只对 DWG 调 LibreDWG 0.13.4。ASCII/Binary DXF 直接进入 ezdxf 1.4.5。外部参照未加载会告警，[主流程](../../cad-converter/cad_engine/pipeline.py)关闭代理图形加载，按布局展开图块、拆图框、识别楼层专业、筛图层并排除图例。
3. [空间](../../cad-converter/cad_engine/spaces.py)用显式边界或墙线、门洞补线和 Shapely 成面。[符号](../../cad-converter/cad_engine/symbols.py)结合块名、属性、散图元、矢量与 OpenCV 模板匹配，以属性、引线、块内文字、近邻和 SciPy 分配关联编号。内置六类点位模板仅提供块别名。未匹配文字保留低置信候选。图像匹配只比已有模板，没有通用 OCR 或训练好的弱电检测模型。
4. [拓扑](../../cad-converter/cad_engine/topology.py)从桥架和线管构图，线路几何不能证明端口连接。Python 输出 SVG、候选、坐标及来源证据。[Java 复核和发布](../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)继续负责版本保护、权限和事务。

## 同图诊断

与[历史对照](2026-12-01-cad-v2-remediation.md#同一原图的实际候选对照)的 SHA-256 一致，`f9d415f5c500e32992511413b105370e1511877ae96162d8785e29d0404a4de0`。macOS、Python 3.12.13、按 requirements.lock 校验哈希安装，转换器单测 32/32 通过。在 cad-converter 下运行 `python -m cad_engine.diagnostics "$DXF" "$NEW_PRIVATE_DIR"`，使用默认选项，无自定义图层、模板和编号规则。原图和派生文件仅在本机处理。未走 Java、数据库、容器或目标服务器。

| 观测 | 对优化的意义 |
|---|---|
| 5 层 10 图框，553 个逻辑点候选全为 LOW。323 个仅文字，其中安防图 161 个全部仅文字。230 个有图形关联，全部来自 D-NET | 优先复核监控、门禁与数据口图例，分别验证物理符号、端口数和编号归属。OCR 无法解决已有编号和符号间的配对 |
| 二层弱电 40 个 TEXT，无 D-NET，D-SOCKET 的 5 条线只在图框边缘或向外延伸，4 个待匹配图形均为 CCTV 图块。二层安防检出 2 个门禁文字编号 | 先核实原图是否有应识别点、图框与交付版本。当前仅能确认输出为零，无法确定漏检数 |
| 259 个房间候选，72 个只有名称，187 个有边界，其中 174 个缺名称。按声明毫米和 sourceGeometry 计算，139 个面积不足 3 m²，中位数 1.49 m² | 可能把墙体碎片当作房间。面积分布用于诊断，不能据此删除小房间。图纸比例待校准 |
| 230 个图形关联点中 6 个有房间建议、1 个边界歧义、223 个无包含房间。后者按源坐标到同图最近候选多边形距离中位数约 8.76 m，185 个超过 3 m | 优先检查墙窗断口、门洞、隔断、闭合面和房名位置。扩大最近房间搜索半径有跨墙误配风险 |
| 106 个图层中 51 个 UNKNOWN，没有 CABLE_TRAY 或 CONDUIT，路线为零 | 先由图例和设计方确认图层含义。不可直接把弱电线条当桥架、跳线或规划链路 |

另做一次独立的模板敏感性试验。用临时快照把“双网口”假设为双口 DATA，并将两个镜头块别名映射到 CAMERA。98 个双网口块产生 196 个逻辑位置，114 个缺编号。总候选 553 → 708，仅文字 323 → 332，房间建议仍为 6。该假设未写入正式模板。需要检查父块与子图元重复、两个独立文字与一个多口符号的对应关系。现有邻近分配按图形和文字实体一对一求解，一条文字内部可包含多个编号。

## 直接引用试验

在独立临时目录审阅并调用 MIT 项目 [floorplan-parser 的 rooms.py](https://github.com/dzakybd/floorplan-parser/blob/main/floorplan_parser/rooms.py)，本次文件 SHA-256 为 `59b41ee46eb8e14caf1d738426877a6858a8dc83061a63fee14c463eff0720c1`。模块从平行线推断墙带、封闭共线缺口、提取墙外封闭空间。仅使用其 NumPy/Shapely 几何函数，无训练、无外部推理服务。

逐图读取 diagnostics 的 `spaceAnalysisCad.wallSegments`，剔除零长线，不加入 V2 门洞补线。平移至图框左上角、翻转 Y，以 `72 / 25.4 / N` 将毫米转换为 PDF 点，调用 `extract_rooms(lines, page_size)`。N 为输入尺度敏感性参数。固定同图 230 个有 symbolKey 的候选源坐标，用严格 contains 计算落入任一多边形的点数。仅比较几何包含，未运行新算法的业务归属或发布。

| 方案 | 10 图框合计边界 | 按一至五层落入点数 | 合计 | 最大单面按声明单位换算 |
|---|---:|---|---:|---:|
| V2 | 187 | 0 / 0 / 0 / 0 / 6 | 6/230 | 12.7 m² |
| N=50 | 185 | 9 / 0 / 0 / 0 / 7 | 16/230 | 73.0 m² |
| N=100 | 119 | 9 / 0 / 0 / 0 / 7 | 16/230 | 73.0 m² |
| N=100，实验性限制墙厚上限 400 mm | 181 | 9 / 0 / 0 / 0 / 7 | 16/230 | 73.0 m² |
| N=200 | 46 | 18 / 0 / 17 / 17 / 1 | 53/230 | 314.9 m² |

N=100 时三、四层均输出零个边界，推断墙厚包含 1400 mm。限制墙厚后恢复部分边界，点覆盖未变。N=200 时出现约 2798 mm 的推断墙厚，须排查过度封闭与空间合并。没有真值可判定新增覆盖是否正确，不能按包含数选择生产参数。

## 其他候选与接入顺序

以下仅审阅上游资料，未在参考图实跑。许可证以选定版本的源码、依赖和权重逐项核对。

| 项目 | 可复用能力与限制 | 建议 |
|---|---|---|
| [CAD2Graph](https://github.com/WeiyaChen/CAD2Graph) | MIT。DXF 转 SVG 后提取空间与拓扑。[配置](https://github.com/WeiyaChen/CAD2Graph/blob/main/src/config/settings.yaml)支持 RGP、CDT 和 TextMatching。其[依赖](https://github.com/WeiyaChen/CAD2Graph/blob/main/requirements.txt)含 triangle，[Triangle 作者](https://www.cs.cmu.edu/~quake/triangle.html)列有商业产品授权限制 | 下一轮优先隔离评估 RGP 与门窗封口，确认可去除受限依赖、关闭外部模型、保留句柄与坐标回投后再评估打包 |
| [MEPdetect](https://github.com/DynMEP/MEPdetect) | AGPL-3.0，有 Compose、检测 API、YOLO11 训练和电气回路追踪。未验证随附模型能识别本项目弱电类别 | 只在标注集建立后比较检测服务。核查许可、模型及 DXF 坐标映射，不直接采纳电气回路为网络连接 |
| [SymPointV2](https://github.com/nicehuster/SymPointV2) / [VecFormer](https://github.com/WesKwong/VecFormer) | 矢量符号研究路线，涉及 CUDA 训练环境。[公开类别](https://github.com/nicehuster/SymPointV2/blob/master/gen_coco_ann.py)不能覆盖本项目弱电编号与端口语义。[FloorPlanCAD](https://floorplancad.github.io/)标注为 CC BY-NC 4.0 | 有合规自有标注和独立算力时再比较，不能用通用榜单推算本项目精度 |
| [RapidOCR](https://github.com/RapidAI/RapidOCR) / [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) | Apache-2.0，支持本地推理。RapidOCR 有 ONNX CPU 容器构建方式 | 仅对转曲、栅格或缺失可读文字的局部切片补证，映射回源坐标，冲突保留人工确认 |
| [ACadSharp](https://github.com/DomCR/ACadSharp) | C#、MIT，可读写 DWG/DXF | 真实 DWG 存在转换损失时用 .NET 容器对照块、属性和布局。本次参考 DXF 未经过 LibreDWG |

## 后续里程碑与验收

1. 固定参考图与独立工程留出集。标注二层实际内容、房间外环和孔洞、点位坐标、物理符号与多个编号、线路类型和端点，区分确实无对象、资料缺失和算法漏检。
2. 分别对照 V2、墙带法和 RGP。用同一份坐标、图层及图框快照比较，先核查三四层断墙与窗洞。符号实验独立比较项目模板和多编号分配，记录重复、冲突和缺号。
3. 可在现有独立 cad-converter 内引用轻量库。跨语言或重依赖模块使用内网计算容器，由 V2 统一调度，限量传入局部几何或切片，输出源坐标候选与证据。保留单执行槽、取消、超时、错误提示和人工保护。辅助模块不直接访问业务库。离线比较不增加生产双引擎。
4. 复用 [evaluate.py](../../cad-converter/cad_engine/evaluate.py)，按楼层和专业报告房间 IoU、点位精确率/召回率/F1、编号正确率、已匹配点及全量点的归属准确率、路线质量和人工修改量。核对原验收阈值，另验 4 CPU / 8 GiB 总资源、失败恢复及回滚。缺独立标注、原验收脚本和目标机证据，CAD-03/04/05 继续阻塞。
