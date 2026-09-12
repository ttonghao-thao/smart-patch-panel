# O01～O06修复、单一Schema与文档精简

## 需求与结果

用户要求完成O01～O06，处理未实现能力与验收缺口，P01继续暂缓；项目以空数据库重新开局，将运行Schema V1～V17合并为一个，并在全部编码验证后推送main。

## 最终行为

- 报表保存最近一次成功生成的类型与筛选快照。筛选变化后禁止导出/下钻并提示重新生成；乱序响应不会覆盖新结果，失败不保留可能被误解的旧结果。
- 报表下钻支持`page/size`、总数和页数，单页最多100条；设备清单只显示表格，不绘制不存在count含义的零值图。
- 交换机SNMP配置和后端校验只接受采集器真实支持的v1/v2c。旧v3值可查看并明确提示，必须修正后才能保存。
- Excel预览默认30分钟过期、最多100份且合计50000行，定时回收；容量满返回429。提交开始原子占用importId，重复或并发提交只有一个执行。预览响应和两个页面显示expiresAt。
- 全部业务页面改为Vue Router动态导入。相同构建环境下，原记录约3.41MB/gzip1.06MB的单主JS改为入口约1.11MB/gzip366KB，并产生按页面加载的chunk；ECharts/Three.js/OpenLayers随对应页面加载。构建仍提示两个按需大chunk超过500KB，它们不再是单一首屏业务包。
- `db/final-schema`只保留合并后的`V1__final_schema.sql`。原17份脚本按顺序折叠以保持功能与初始化逻辑；仅支持空库，不提供升级。V1本次发布后，后续变化从V2追加。
- 四阶段报告、旧日期报告、superpowers设计、已完成计划和14份旧feature专题移入archive；删除FEATURES/PLANNED/feature模板等重复入口。AGENTS只引导核心文档、任务板和任务相关章节。

## 未实现能力与验收缺口

- P01 Windows原生生产部署保持DEFERRED，没有加入脚本或服务包装。
- 单Backend WebSocket票据、SNMPv3、历史时点报表、CAD真实尺度/一符号多点及Excel跨重启持久化属于已明确的当前边界，不伪装为已实现，也不在没有新需求时恢复历史模块。
- 本机没有PostgreSQL客户端/服务、Docker或Podman，因此无法执行空库V1和Linux整栈恢复；真实浏览器、Broker、DTU/配线架、交换机SNMP/SSH/VCT仍需对应环境验收。自动化结果只覆盖代码契约。

## 主要文件

- `frontend/src/pages/ReportCenterPage.vue`
- `frontend/src/utils/reportRequestState.ts`
- `frontend/src/router/index.ts`
- `backend/src/main/java/com/smartpatch/panel/controller/ReportController.java`
- `backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java`
- `backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java`
- `backend/src/main/resources/db/final-schema/V1__final_schema.sql`
- `docs/INTERFACES.md`、`docs/ARCHITECTURE.md`、`docs/TASK_BOARD.md`
- `docs/decisions/ADR-033-reset-to-single-final-schema.md`

## 验证

- Backend `mvn -q clean test`通过：108个测试套件、455项测试，0失败、0错误、0跳过。
- Frontend `npm test -- --run`通过：22个测试文件、145项测试；`npm run build`通过并包含`vue-tsc --noEmit`。构建入口约1.11 MB/gzip 366 KB，业务页面已拆成按路由加载的chunk；仍有两个共享/按需chunk超过500 KB告警。
- CAD converter `python3 -m unittest discover -s cad-converter -p 'test_*.py'`通过：14项测试。
- 1262个本地Markdown链接检查无缺失；46份归档文件和1份历史源码的manifest摘要匹配；MQTT源与前端发布副本逐字节一致；CI YAML可解析；`git diff --check`通过。
- 首次实现提交`440dbd9`的[远端CI](https://github.com/ttonghao-thao/smart-patch-panel/actions/runs/34696468551)全部通过；其中Backend作业在空PostgreSQL 16上直接执行单一V1后再运行全量测试。真实浏览器、Linux整栈、Broker和现场设备验收仍保留在TASK_BOARD/BLOCKED。
