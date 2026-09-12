# 后端 REST API 清单

> **历史资料，不是当前接口契约。** 本清单保留2026-06-23时期的接口取证，其中包含已删除、返回410、禁止写入或已被新流程替代的入口。当前开发和联调只使用 [INTERFACES.md](../../INTERFACES.md)；不得依据本文件恢复 `actual-links`、GIS、巡检、动态事件、旧关系CRUD或旧CAD接口。

日期：2026-06-23

说明：以下为当前后端控制器提供的主要 API。分页接口通常支持 `current`、`size`、`keyword` 参数。

## 基础与认证

- `GET /api/health`：健康检查。
- `POST /api/auth/login`：登录。
- `GET /api/auth/me`：当前用户。
- `POST /api/auth/change-password`：修改密码。
- `GET /api/users`、`GET /api/users/{id}`、`POST /api/users`、`PUT /api/users/{id}`、`DELETE /api/users/{id}`：用户管理。

## 首页与大屏

- `GET /api/dashboard/summary`：首页统计。
- `GET /api/dashboard/phase2-summary`：NMS/二期统计。
- `GET /api/screen/overview`：运营大屏数据。
- `GET /api/screen/config`、`PUT /api/screen/config`：大屏配置。

## 资源台账

- `/api/buildings`：楼栋 CRUD。
- `/api/floors`：楼层 CRUD。
- `GET /api/floors/options`：楼层选项。
- `/api/rooms`：房间 CRUD。
- `GET /api/rooms/{id}/three-scene`：3D 房间场景。
- `/api/racks`：机柜 CRUD。
- `GET /api/racks/{id}/visualization`：42U 机柜视图数据。
- `GET /api/racks/{rackId}/planned-links`、`POST /api/racks/{rackId}/planned-links`、`DELETE /api/racks/{rackId}/planned-links/{linkId}`：机柜计划链路。
- `GET /api/racks/{rackId}/actual-links`、`GET /api/racks/{rackId}/port-statuses`、`POST /api/racks/{rackId}/demo/events`：机柜实际链路和端口状态。
- `/api/devices`：设备 CRUD。
- `/api/ports`：端口 CRUD。
- `/api/info-points`：信息点 CRUD。
- `GET /api/mobile/info-points/{code}`：移动端信息点详情。

## 地图、GIS、CAD/DXF

- `GET /api/maps`、`GET /api/maps/{id}`、`POST /api/maps/upload`：楼层底图。
- `GET /api/gis/overview`、`GET /api/gis/floors/{floorId}/overview`：GIS/楼层概览。
- `GET /api/gis/layers`、`POST /api/gis/layers`、`PUT /api/gis/layers/{id}`、`DELETE /api/gis/layers/{id}`：GIS 图层。
- `GET /api/gis/layers/{id}/features`、`POST /api/gis/layers/{id}/features`、`PUT /api/gis/features/{id}`、`DELETE /api/gis/features/{id}`：GIS 要素。
- `POST /api/cad/imports`、`GET /api/cad/imports`、`GET /api/cad/imports/{id}`：CAD/DXF 导入任务。
- `POST /api/cad/imports/{id}/parse`、`PUT /api/cad/imports/{id}/layers`、`PUT /api/cad/imports/{id}/calibration`、`POST /api/cad/imports/{id}/convert`：CAD/DXF 解析、选层、校准、转换。
- `GET /api/cad/imports/{id}/failures`、`GET /api/cad/imports/{id}/artifacts/{type}`：失败明细与产物。

## 链路与静态/动态跳线

- `/api/links`：链路 CRUD。
- `GET /api/links/trace`：链路追踪。
- `/api/static-links`：静态链接追踪。
- `GET /api/static-links/{id}/trace`、`GET /api/static-links/{id}/trace/detail`、`GET /api/static-links/trace`：静态链接追踪。
- `POST /api/dynamic-events/mock`：动态跳线 mock 事件。
- `GET /api/relations`、`GET /api/relations/{id}`、`POST /api/relations`、`PUT /api/relations/{id}`、`DELETE /api/relations/{id}`：端口关联。
- `POST /api/relations/{id}/recalculate`、`POST /api/relations/recalculate`：关联分析。
- `GET /api/relations/topology`：关联拓扑/状态视图。

## DTU 与 MQTT

- `GET /api/dtus`、`GET /api/dtus/{id}`：DTU 列表和详情。
- `POST /api/dtus/{id}/heartbeat`：记录 DTU 心跳。
- `GET /api/dtus/{id}/rs485-chain`：DTU RS-485 链路。
- `POST /api/dtus/{id}/query-status`：下发 `QUERY_DTU_STATUS`。
- `POST /api/dtus/{id}/query-jumpers`：下发 `QUERY_JUMPER_STATUS`。
- `POST /api/mqtt/broadcast/discover`：广播发现 DTU。
- `GET /api/mqtt/broadcast/config/options`：读取已注册 DTU 的非空租户 ID选项。
- `POST /api/mqtt/broadcast/config`、`GET /api/mqtt/broadcast/config/{messageId}`：按租户广播 DTU 配置并查询 7.11 response 汇总。
- `POST /api/commands/{id}/run`、`POST /api/commands/{id}/cancel`：指令运行/取消。

## 交换机、配线架、MAC、VCT

- `GET /api/switches`、`GET /api/switches/{id}`：交换机列表和详情。
- `POST /api/switches/{id}/discover`、`POST /api/switches/{id}/poll`：SNMP 发现/采集。
- `GET /api/switches/{id}/ports`：交换机端口。
- `GET /api/switches/{id}/mac-table`：交换机 MAC 表快照。
- `GET /api/switch-ports/{id}`：交换机端口详情。
- `POST /api/switch-ports/{id}/vct-test`：端口 VCT 检测。
- `GET /api/patch-panels/{id}`：电子配线架详情。
- `GET /api/patch-panels/{id}/ports`：电子配线架端口。
- `POST /api/patch-panels/{id}/ports/{portId}/led`：端口指示灯。
- `GET /api/patch-panel-ports/{id}/events`：配线架端口事件。
- `GET /api/patch-panel-ports/{id}/alarms`：配线架端口告警。
- `GET /api/nms-mac/dashboard`、`POST /api/nms-mac/analyze`、`GET /api/nms-mac/timeline`、`GET /api/nms-mac/policies`：MAC 监控。
- `POST /api/nms-vct/manual`、`POST /api/nms-vct/from-alert/{alertId}`、`GET /api/nms-vct/history`：VCT CLI/SSH 异步检测；写接口必须携带 `impactConfirmed=true`。
- `POST /api/nms-operations/snmp/switches/{id}/poll`、`POST /api/nms-operations/snmp/poll-all`：SNMP 运维任务。
- `POST /api/nms-operations/correlation/evaluate-all`：关联分析任务。
- `GET /api/nms-topology/overview`、`GET /api/nms-topology/relation-status`、`GET /api/nms-topology/rs485-topology`：NMS 拓扑聚合。

## 告警、工单、巡检

- `GET /api/alerts`、`POST /api/alerts/{id}/ack`、`POST /api/alerts/{id}/ignore`、`POST /api/alerts/{id}/resolve`、`POST /api/alerts/{id}/process`、`POST /api/alerts/{id}/recover`、`POST /api/alerts/{id}/close`：告警处理。
- `GET /api/alerts/{id}/detail`、`GET /api/alerts/{id}/actions`、`GET /api/alerts/summary`、`GET /api/alerts/export`：告警详情、动作、统计、导出。
- `/api/alarms`：告警兼容别名，支持列表、详情、确认、忽略、恢复、定位、建议。
- `POST /api/alerts/{id}/to-work-order`：告警转工单。
- `POST /api/work-orders/{id}/assign`、`POST /api/work-orders/{id}/process`、`POST /api/work-orders/{id}/close`、`GET /api/work-orders/{id}/logs`：工单动作。
- `GET /api/inspection/qr-lookup`、`POST /api/inspection/exceptions/{id}/to-work-order`：扫码巡检与异常转工单。

## 导入导出、二维码、报表

- `GET /api/exports/info-points`：信息点管理使用的 15 列 XLSX 导出。
- `GET /api/exports/commands`：控制接口测试使用的指令 CSV 导出。
- `GET /api/qrcodes/info-points/{id}.png`：信息点二维码。
- `POST /api/qrcodes/batches/download`：二维码批量下载。
- `GET /api/reports/{type}`、`GET /api/reports/{type}/export`、`GET /api/reports/{type}/drilldown`：报表查询、导出、钻取。

## 分析与集成

- `GET /api/analysis/overview`、`GET /api/analysis/info-point-trend`、`GET /api/analysis/port-usage-trend`、`GET /api/analysis/rack-u-usage-trend`、`GET /api/analysis/dtu-offline`、`GET /api/analysis/alert-top`、`GET /api/analysis/department-resources`、`GET /api/analysis/capacity-suggestions`：智能分析。
- `POST /api/analysis/rebuild-snapshots`：重建分析快照。
- `POST /api/webhooks/{id}/test`：Webhook 测试。
- `GET /api/nms-audit/logs`：操作审计。
- `GET /api/search`、`GET /api/search/global`：全局搜索。

## 通用 CRUD 资源

- `/api/phase2/{resource}`：二期资源 CRUD。
- `/api/phase3/{resource}`：三期资源 CRUD。
- `/api/nms/{resource}`：NMS 资源 CRUD。

常用 NMS 资源包括：`customers`、`mib-profiles`、`switches`、`switch-ports`、`patch-panels`、`dtu-rs485-nodes`、`patch-panel-ports`、`jumpers`、`port-relations`、`terminal-macs`、`mac-snapshots`、`mac-events`、`vct-tests`、`operation-logs`、`system-configs`、`alarm-actions`、`alarm-push-records`。
