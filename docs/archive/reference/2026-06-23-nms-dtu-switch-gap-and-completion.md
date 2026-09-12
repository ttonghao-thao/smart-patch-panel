# NMS 与 DTU / 交换机实现审查与完成记录

日期：2026-06-23

## 审查结论

当前项目底层模型已经覆盖 DTU、RS-485 电子配线架、交换机、交换机端口、MAC 快照、MAC 事件、VCT 检测、端口关联、MQTT 消息与指令记录。主要差距不在表结构，而在“面向运维人员的可执行 API”和前端操作闭环。

## DTU 方向

### 已具备

- MQTT Topic 路由、消息校验、REGISTER / STATUS / EVENT / ALARM / RESPONSE 处理。
- commands 指令记录、MQTT CONTROL 下发、command_logs 记录。
- DTU 控制器、心跳、绑定、端口状态、RS-485 节点、电子配线架端口数据表。
- DTU 发现广播和配置广播。

### 本次补齐

- `GET /api/dtus`：门户侧 DTU 列表。
- `GET /api/dtus/{id}`：DTU 详情。
- `GET /api/dtus/{id}/rs485-chain`：DTU 下 RS-485 串接节点。
- `POST /api/dtus/{id}/query-status`：生成并发布 `QUERY_DTU_STATUS` MQTT 指令。
- `POST /api/dtus/{id}/query-jumpers`：生成并发布 `QUERY_JUMPER_STATUS` MQTT 指令。
- `POST /api/patch-panels/{id}/ports/{portId}/led`：生成并发布 `SET_PORT_LED` 指令。
- 修正前端 NMS 核心页广播配置 payload，按 MQTT 标准使用 `config_version` 和 `items`。

## 交换机方向

### 已具备

- SNMP 采集服务，可采集交换机系统信息、端口状态、MAC 表并落库。
- 端口关联分析服务，可从配线架端口、交换机端口、MAC、跳线状态计算关系状态。
- NMS 运维健康记录和调度记录。

### 本次补齐

- `GET /api/switches`、`GET /api/switches/{id}`：门户侧交换机列表和详情。
- `POST /api/switches/{id}/discover`、`POST /api/switches/{id}/poll`：触发 SNMP 发现/采集。
- `GET /api/switches/{id}/ports`：交换机端口状态。
- `GET /api/switches/{id}/mac-table`：交换机 MAC 快照。
- `GET /api/switch-ports/{id}`：交换机端口详情。
- `POST /api/switch-ports/{id}/vct-test`：从端口触发 VCT 检测。
- MAC 监控分析服务：新增、丢失、漂移、变化、超限事件识别。
- VCT 检测服务：生成检测作业、写入检测记录、按 MIB 能力判断支持情况。

## 关系与告警方向

### 本次补齐

- `GET /api/relations`、`POST /api/relations`、`PUT /api/relations/{id}`、`DELETE /api/relations/{id}`。
- `POST /api/relations/{id}/recalculate`、`POST /api/relations/recalculate`。
- `GET /api/relations/topology`：链路/关系聚合视图。
- `GET /api/search?q=`：符合门户文档的全局搜索入口。
- `GET /api/alerts`：告警列表。
- `/api/alarms`：告警兼容别名，支持列表、详情、确认、忽略、恢复、定位和建议。

## 前端本次补齐

- DTU 管理页增加 DTU 列表、RS-485 链路、状态查询、跳线查询。
- 新增交换机运维页 `/nms/switch-ops`，支持发现、采集、端口状态、MAC 表、VCT 检测。
- 新增 MAC 监控页 `/nms/mac-monitor`，支持立即分析、指标卡和事件时间线。
- 新增 VCT 线缆检测页 `/nms/vct`，支持按交换机端口查询历史和手动检测。
- 新增标准门户路由别名 `/alarms` 和 `/search`。

## 后续仍建议深化

- 厂商级 VCT SNMP OID 适配：当前已完成作业闭环与能力判断，实际线对长度/故障距离仍依赖厂商 MIB 模板和 OID 采集实现。
- 细粒度 RBAC：当前页面入口已具备，按钮级权限和工程模式/指挥模式仍需按角色细化。
- E2E 与 Storybook：门户设计文档要求复杂页面 E2E 和关键组件交互测试，目前还需要补齐。
- 告警定位联动：接口已提供定位数据，前端还可继续增强为地图自动跳转和红光闪烁。
