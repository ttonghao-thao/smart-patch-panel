# P2 菜单清理与真实 SNMP MAC 扫描

## 最终行为

- 删除链路工作台、空间可视化、巡检、智能分析、系统集成、NMS 核心闭环和高级台账页面；【NMS 运维】改为【SPP 运维】，报表、告警和工单保留。
- 历史链路/空间/巡检/分析/NMS 底层 URL 重定向正式入口；快速查询的信息点定位改到楼栋管理，楼层底图和信息点坐标能力保留。
- 删除通用链接、动态链路、空间扩展、巡检、分析和集成 Controller、Service、资源配置及最终 Schema 表；运营大屏改用真实 MQTT EVENT，并使用程序化机柜布局。
- SNMP 扫描由固定三条 Mock 改为真实异步 MAC 表采集，只使用设备管理中已明确配置的交换机。无配置、范围外和无效 IP 不进入候选；无响应设备不写结果。
- 扫描结果增加交换机、端口、ifIndex、SNMP 版本、采集时间和扫描任务来源，并继续写入 MAC 快照供监控使用。

## 权限与结果

- 扫描按钮仅对 `SUPER_ADMIN/ADMIN/OPERATOR` 可用，Backend `POST /api/scan-jobs` 执行同样校验；查看任务和结果要求登录。
- 前端轮询 `PENDING/RUNNING` 任务，以 `SUCCESS/PARTIAL_FAILED/FAILED`、成功/失败交换机数和真实结果行反馈操作结果。
- 工单通用接口补齐登录和写角色限制；已删除页面不再保留通用可写 CRUD。

## 数据库影响

- 新增最终 Schema `V8__p2_menu_cleanup_and_snmp_mac_scan.sql`，保留 `static_links`、`planned_port_links`、`planned_link_verifications`、`map_assets` 和 `floor_plan_markers`。
- V8 会删除已下线模块的数据表，并清空旧扫描任务/结果以移除 Mock 历史。该迁移不可逆，已有环境应用前必须备份数据库。

## 验证边界

- 自动测试覆盖 IPv4 区间、只选择已配置交换机、空候选不建任务、扫描结果来源字段、删除范围、菜单契约和楼栋定位保留。
- 后端测试、前端测试和生产构建通过后，仍需在部署环境使用真实交换机验证 SNMP 认证、超时、MAC/端口映射和任务耗时；自动测试不等于现场设备验收。
