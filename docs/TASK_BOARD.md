# Task Board

## Done

- 2026-07-12: 建立 Mac/Windows 双设备开发的核心文档和 Git 同步流程，统一项目记忆入口，并通过 `.gitattributes` 固定跨平台文本换行规则。
- 2026-07-12: 清理不再维护的历史需求与样张附件，新增跨设备开发用的项目实现快照和功能描述工作簿缓存；README 已补充连续开发入口。
- 2026-07-10: 审计并修复【综合运维大屏】和【DTU 管理】DTU 接口闭环，确保写操作按钮对应真实后端 API、返回可验证命令号，并按 `ADMIN/OPERATOR` 角色开放。
- 2026-07-10: 修复 DTU 管理 MQTT 历史读取的租户隔离问题，注册、心跳和 OTA 状态统一按 `customer_id + dtu_id` 查询。
- 2026-07-10: 修复 OTA 进度状态报文处理，避免缺少配线架在线数字段时覆盖数据库非空字段；前端将 `SUCCESS` OTA 状态识别为已升级。
- 2026-07-09: 改造【DTU 管理】页面为固件版本与升级工作台，展示 DTU 当前硬件版本、固件版本、在线状态和 OTA 状态。
- 2026-07-09: 新增 DTU 固件 ZIP 上传解析接口，后端校验 `manifest.yml`、固件 `.bin`、文件大小和 MD5/SHA256 checksum 后生成 DTU 可下载的 HTTP 固件地址。
- 2026-07-09: 新增 DTU `OTA_UPGRADE` 下发接口，按照 MQTT 协议传递 `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type` 和 `force_upgrade`。
- 2026-07-09: DTU 管理页面支持单台升级、批量升级、状态查询、固件包解析结果展示、升级进度展示和操作结果提示。
- 2026-07-09: 增加固件包解析服务单测、OTA 下发接口单测和前端固件升级状态工具测试。
- 2026-07-07: 新增【系统 > 综合运维大屏】菜单和页面。
- 2026-07-07: 综合运维大屏支持选择 DTU，设备标识统一显示 `DTU ID`，不使用 SN 码。
- 2026-07-07: 大屏展示 DTU 注册信息、心跳状态、RS-485 状态、配线架在线/离线数量、CPU、内存、硬件温度、环境温度、环境湿度。
- 2026-07-07: 新增大屏刷新接口，下发 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR` 到 `线架系统/{customer_id}/dtu/{dtu_id}/control`。
- 2026-07-07: 新增 DTU 硬件状态指标历史表，DTU 状态报文中的 CPU、内存和硬件温度会写入历史记录。
- 2026-07-07: 增加 DTU 状态指标和环境传感器记录的 7 天自动老化任务。
- 2026-07-07: 增加后端和前端测试覆盖综合运维大屏接口、指标入库、菜单路由和 DTU ID 显示约束。
- 2026-07-07: 修复综合运维大屏趋势接口 SQL 拼接缺少空格导致 PostgreSQL `selectdate_trunc` 语法错误的问题，并增加回归测试。

## Verified

- `mvn test`
- `npm test`
- `npm run build`
- `mvn -Dtest=MqttMessageProcessorTest,NmsDtuPortalControllerTest,OpsMonitorControllerTest test`
- `npm test -- dtuFirmware.test.ts opsMonitor.test.ts`
- `mvn -Dtest=DtuFirmwarePackageServiceTest,NmsDtuPortalControllerTest test`
- `npm test -- dtuFirmware.test.ts`
- `mvn -Dtest=OpsMonitorControllerTest test`
