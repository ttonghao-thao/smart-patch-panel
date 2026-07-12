# 项目实现快照

> 用途：作为从 Git 仓库同步到新设备后的开发起点。本文件记录当前已实现的能力、模块边界和验证入口；产品规则与 MQTT 协议仍以 `线架系统功能需求与MQTT协议设计.md` 为准。

## 开始前的阅读顺序

1. `AGENTS.md`：项目协作和变更约束。
2. `README.md`：技术栈、运行方式和完整功能清单。
3. `docs/DECISIONS.md`：已确认、不能随意重新定义的架构决策。
4. `docs/TASK_BOARD.md`：已完成工作和最近验证记录。
5. `docs/线架系统功能需求与MQTT协议设计.md`：设备、MQTT Topic、报文与状态机的唯一行为依据。

`docs/smart-patch-panel功能描述表-v1.xlsx` 是当前功能概览缓存；`docs/smart-patch-panel功能描述表-all.xlsx` 保留为完整功能清单参考。

## 当前实现基线

- 前端：Vue 3 + TypeScript + Vite + Element Plus，页面在 `frontend/src/pages`，路由在 `frontend/src/router/index.ts`，接口封装在 `frontend/src/api`。
- 后端：Spring Boot 3 + Java 17 + PostgreSQL + Flyway。业务接口位于 `backend/src/main/java/com/smartpatch/panel/controller`，MQTT 边界位于 `backend/src/main/java/com/smartpatch/panel/mqtt`，数据库演进位于 `backend/src/main/resources/db/migration`。
- 认证：前端 JWT，后端 Spring Security。新增菜单、页面的写操作必须同时验证前端可见性、后端 `@PreAuthorize` 和实际 API 返回结果。
- 运行时：MQTT Broker 只负责消息转发；数据库才是业务主数据来源。前端不能直连 MQTT 或 DTU。

## 已落地功能模块

| 模块 | 已实现能力 | 主要入口 |
| --- | --- | --- |
| 资源台账 | 楼栋、楼层、房间、户型图标记、信息点、二维码、导入导出与扫码巡检 | `frontend/src/pages`、`backend/.../resource` |
| 设备与前面板 | 品牌、型号、模板、`1000x120` 标准前面板、端口坐标识别与保存 | 设备模板页面、`backend/.../rack` |
| 机柜工作台 | U 位安装校验、设备编辑、前面板比例渲染、端口热区、规划/实际链路和 WebSocket 更新 | `frontend/src/components/rack`、`backend/.../rack` |
| NMS 与智能跳线 | 交换机、配线架、端口关联、SNMP、MAC、VCT、跳线事件、告警与关联分析 | `backend/.../nms`、`backend/.../service/snmp` |
| 系统运维 | 用户、MQTT 配置、告警、工单、巡检、GIS/CAD、报表与运营大屏 | `frontend/src/pages`、对应 controller/service |
| DTU 管理 | DTU 注册/心跳/RS-485 状态、环境数据、固件包解析、单台/批量 `OTA_UPGRADE` | `/system/dtus`、`NmsDtuPortalController` |
| 综合运维大屏 | DTU 选择、实时快照、CPU/内存/硬件温度、环境温湿度、趋势和命令刷新 | `/system/ops-monitor`、`OpsMonitorController` |

## DTU 和 MQTT 关键边界

- DTU 的业务身份是 `customer_id + dtu_id`；页面展示标识就是 `dtu_id`，不使用 SN 码。
- 后端订阅 `register`、`status`、`response`、`patchpanel`、`jumper`、`env/sensor` Topic，详细 Topic 和报文见协议文档第 7 章。
- 综合运维大屏刷新通过后端向 `线架系统/{customer_id}/dtu/{dtu_id}/control` 下发 `QUERY_DTU_STATUS` 与 `QUERY_ENV_SENSOR`，并返回可追踪的命令号。
- 固件升级同样经后端下发 `OTA_UPGRADE`。固件文件须为后端可访问的 HTTP/HTTPS 地址，不能使用浏览器 `blob:` URL。
- 环境温湿度保存到 `dtu_env_readings`；CPU、内存、硬件温度保存到 `dtu_status_metric_readings`。两类历史数据自动保留最近 7 天。

## 前端/后端协作规则

- 端口坐标使用 `xRatio`、`yRatio`、`widthRatio`、`heightRatio`，范围均为 `0~1`。
- 端口识别页按照原图和标准画布编辑；机柜页在同一设备图片容器中以比例坐标渲染 overlay。设备 U 高度只能来自设备模板。
- 所有 DTU/NMS 写操作均通过后端 API 和 MQTT 命令服务闭环，界面按钮不得伪造成功状态。
- 任何 MQTT 历史、设备状态或运维指标查询都必须按 `customer_id + dtu_id` 隔离。

## 本地验证入口

在项目根目录执行：

```bash
cd backend && mvn test
cd ../frontend && npm test && npm run build
```

涉及 DTU/MQTT 变更时，优先覆盖 `MqttMessageProcessorTest`、`CommandMqttServiceTest`、`NmsDtuPortalControllerTest` 和 `OpsMonitorControllerTest`；涉及两个运维页面时，同时运行 `dtuFirmware.test.ts` 与 `opsMonitor.test.ts`。

## 文档维护约定

- 功能完成、修复和验证结果追加到 `docs/TASK_BOARD.md`。
- 只有形成新的持久架构/产品决定时才更新 `docs/DECISIONS.md`。
- 变更 MQTT 字段、Topic、控制指令或状态机前，先以协议文档为准进行核对，再同步更新 README 和相应测试。
