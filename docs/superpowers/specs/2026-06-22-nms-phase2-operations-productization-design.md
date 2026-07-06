# NMS 阶段 2 运维产品化设计说明

## 1. 目标

阶段 2 的目标是把已有 NMS 核心能力做成可交付、可运维、可排障的产品闭环。实现范围包括告警闭环、MAC 监控、AP 桥接策略、VCT 检测、RBAC 与审计、服务健康、NMS 报表和面向运维人员的前端工作流。

本阶段继续使用当前项目技术栈：

- 后端：Spring Boot 3 + Java 17 + PostgreSQL + Redis。
- 前端：Vue 3 + TypeScript + Element Plus + Pinia + Vue Router。
- 部署：Docker Compose。

不切换到 Python，不重写已有后端。

## 2. 标准协议边界

`docs/线架系统功能需求与MQTT协议设计.md` 是 DTU 对接标准规范。阶段 2 不允许修改该规范，也不允许通过 NMS 功能反向要求 DTU 改协议。

NMS 只允许使用规范中的 MQTT 主题和命令：

- 上行：register、status、response、patchpanel event、patchpanel alarm、patchpanel status、jumper status、env sensor。
- 下行：SET_PORT_LED、READ_PANEL_STATUS、QUERY_JUMPER_STATUS、QUERY_ENV_SENSOR、SYNC_PORT_MAPPING、SYNC_ALL_MAPPING、QUERY_DTU_STATUS、OTA_UPGRADE、REBOOT。
- 广播：broadcast/dtu/discover、broadcast/dtu/config。

NMS 可以生成内部业务状态，例如 `SUSPECTED_MOVE`、`SWITCH_LINK_DOWN`、`MAC_FLAPPING`、`VCT_FAULT`，但这些状态只存在于 NMS 数据库、告警和前端展示中，不反向扩展 DTU MQTT 字段或告警类型。

## 3. 交互边界

运维人员的所有操作都从 Web 门户发起：

```text
运维人员 -> NMS Web -> NMS 后端 -> PostgreSQL
                           -> MQTT 标准协议 -> DTU
                           -> SNMP/Syslog/Trap -> 交换机
```

前端不直接连接 DTU、交换机或 MQTT Broker。每一个按钮都必须对应真实后端 API；后端 API 必须读写数据、下发标准 DTU 命令、触发 SNMP 采集或记录不支持原因。

## 4. 后端模块设计

### 4.1 告警闭环

新增统一告警聚合服务，处理来自 MQTT、SNMP、MAC、VCT 和关联分析的异常。

核心能力：

- 同源同类活跃告警合并，重复事件只更新最后时间、次数、严重级别和描述。
- 告警状态统一为 `ACTIVE / ACKED / PROCESSING / RECOVERED / IGNORED / CLOSED`。
- 告警动作统一记录到 `nms_alarm_actions`。
- 生成 WebSocket 推送记录到 `nms_alarm_push_records`。
- 告警详情提供定位链路：客户、楼栋、楼层、房间、机柜、DTU、配线架、配线架端口、交换机、交换机端口、信息点。

### 4.2 MAC 监控

MAC 服务基于 SNMP Worker 采集的 `nms_mac_snapshots` 做差异计算。

支持事件：

- `MAC_NEW`
- `MAC_LOST`
- `MAC_MOVED`
- `MAC_CHANGED`
- `MAC_OVER_LIMIT`
- `MAC_FLAPPING`

普通终端端口默认策略为 `STRICT_SINGLE`，AP 桥接口使用 `AP_BRIDGE` 角色，支持多 MAC、上限、白名单、黑名单和震荡检测。阶段 2 不默认自动下发交换机 MAC 限制，只记录策略和建议配置；只有交换机能力明确支持时，后续再接 SNMP SET、SSH 或厂商 API。

### 4.3 VCT 检测

VCT 检测依赖交换机能力。NMS 提供统一 API：

- 手动检测。
- 异常触发。
- 工单触发。

如果交换机或 MIB Profile 不支持 VCT，API 返回检测记录，状态为 `NOT_SUPPORTED`，并说明原因。如果支持，则通过 VCT Adapter 执行检测，记录线对状态、长度、故障距离和原始结果。

### 4.4 RBAC 与审计

角色：

- `ADMIN`：系统配置、用户管理、策略修改、导入导出、所有运维操作。
- `OPERATOR`：告警处理、SNMP 采集、VCT 检测、DTU 查询命令、工单处理。
- `VIEWER`：只读查看，不允许执行改变状态的操作。

模式：

- 工程模式：用于配置、调试、导入、策略维护。
- 指挥模式：用于告警大屏、定位、处置和闭环。

关键操作写入 `nms_operation_logs`，包括告警动作、DTU 指令、SNMP 采集、VCT 检测、MAC 策略修改、导入导出、用户和权限修改。

### 4.5 服务健康

新增运维健康接口和状态记录，覆盖：

- MQTT Consumer。
- SNMP Worker。
- 关联分析。
- MAC 分析。
- VCT Adapter。
- 调度任务。

每个组件记录状态、最后成功时间、最后失败时间、成功次数、失败次数、最近错误、是否启用。

### 4.6 报表增强

报表中心基于真实 NMS 数据重构，新增：

- 链路报表。
- 端口状态报表。
- MAC 事件报表。
- 告警闭环报表。
- VCT 检测报表。
- DTU 状态报表。
- 交换机采集报表。

所有报表支持筛选、表格、图表和 Excel 导出。

## 5. 前端工作流设计

阶段 2 前端不再以分散 CRUD 为主，而是围绕运维流程组织页面：

1. 运维健康页：先确认 MQTT、SNMP、关联分析、MAC 分析、调度任务是否正常。
2. NMS 核心闭环页：查看 DTU、RS-485、配线架端口、交换机端口和关联状态。
3. 告警中心：收到 WebSocket 大弹窗，点击后进入告警详情和定位链路。
4. 告警详情：执行确认、处理、忽略、关闭、恢复、SNMP 复采、VCT 检测、DTU 标准查询命令。
5. MAC 监控页：查看 MAC 看板、端口策略和事件时间线。
6. VCT 检测页：选择交换机端口，执行检测，查看结果和历史。
7. 报表中心：查看链路、端口、MAC、告警、VCT、DTU、交换机报表。
8. 系统设置：用户角色、审计日志、系统配置和策略配置。

## 6. 数据库设计原则

阶段 2 使用新增 Flyway migration，不修改历史 migration。已有表使用安全字段扩展，新增表包括：

- `nms_service_health`
- `nms_scheduler_runs`
- `nms_mac_policies`
- `nms_mac_policy_lists`
- `nms_mac_analysis_runs`
- `nms_vct_jobs`
- `nms_role_permissions`
- `nms_user_modes`

已有表增强：

- `alerts` 增加闭环状态、合并键、恢复时间、关闭时间、计数、定位摘要。
- `nms_mac_events` 增加 severity、relation_status、closed_at。
- `nms_vct_test_records` 增加 job_id、test_status、error_message、trigger_alert_id、trigger_work_order_id。
- `users` 增加工程/指挥模式和角色约束字段。

## 7. 验收标准

阶段 2 完成后应满足：

1. 告警能从事件产生、合并、WebSocket 推送、确认、处理、恢复或关闭形成闭环。
2. MAC 新增、丢失、漂移、变化、超限、震荡能形成事件和告警。
3. AP 桥接策略能区分普通终端口和多 MAC 端口。
4. VCT 检测入口可执行，不支持时有明确记录，支持时记录检测结果。
5. MQTT、SNMP、关联分析、MAC 分析、调度任务状态能在前端健康页展示。
6. ADMIN、OPERATOR、VIEWER 权限可控，关键操作有审计记录。
7. 报表中心能基于 NMS 真实数据生成表格、图表和导出文件。
8. README 面向正式交付说明镜像制作、配置修改、Docker Compose 启动、日志和持久化目录。
