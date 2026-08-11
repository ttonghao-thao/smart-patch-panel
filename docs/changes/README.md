# 变更记录

每项需求、缺陷修复或重构建立一个独立 Markdown 文件，命名为 `YYYY-MM-DD-主题.md`。记录“为什么改、最终改成什么、影响哪里、怎样验证”，避免后续只能从提交或聊天中猜测。

新记录从 `docs/templates/change.md` 复制。一个文件对应一个可验收主题，可关联多个提交，但应链接唯一 Issue/PR。功能当前状态仍写在 `docs/features/`，这里保留历史上下文和反复修改原因。

## 索引

- [2026-08-11 修复设备管理楼层字段查询](2026-08-11-device-management-floor-query.md)
- [2026-08-10 机柜链路状态与7.10状态响应闭环](2026-08-10-rack-link-status-command-reconciliation.md)
- [2026-08-10 DTU 配线架关系与设备管理双视图](2026-08-10-device-management-dtu-panel-topology.md)
- [2026-08-09 静态链路导入与规划创建统一](2026-08-09-static-link-import-planning-alignment.md)
- [2026-08-09 信息点导入导出 15 列对齐](2026-08-09-information-point-import-export-alignment.md)
- [2026-08-09 全新环境最终数据库基线](2026-08-09-final-database-schema-baseline.md)
- [2026-08-05 7.10 控制接口测试入口](2026-08-05-control-interface-test.md)
- [2026-08-04 二级标题、工作台与运营大屏数据优化](2026-08-04-secondary-title-dashboard-screen-assets.md)
- [2026-08-03 设备与端口身份统一及链路规划闭环](2026-08-03-rack-link-planning-and-identity.md)
- [2026-08-02 机柜设备详情编辑按钮修复](2026-08-02-rack-device-edit-button.md)
- [2026-08-02 移除默认核心机柜种子数据](2026-08-02-remove-default-rack-seed.md)
- [2026-08-02 楼层地图标记与图例图标统一](2026-08-02-floor-marker-legend-icons.md)
- [2026-08-02 设备型号、上架实例与机柜端口对齐](2026-08-02-device-model-rack-instance-port-alignment.md)
- [2026-08-02 OTA 协议闭环审计与 manifest 模板](2026-08-02-ota-protocol-audit.md)
- [2026-08-02 首页快捷操作与楼栋刷新布局](2026-08-02-dashboard-building-actions.md)
- [2026-08-02 系统配置与固件升级页面精简](2026-08-02-system-config-firmware-page-cleanup.md)
- [2026-08-02 Compose 容器与宿主机时区统一](2026-08-02-container-timezone.md)
- [2026-08-01 后台菜单与帮助文档独立滚动](2026-08-01-independent-navigation-help-scroll.md)
- [2026-08-01 认证用户短缓存与 DTU 监控分频刷新](2026-08-01-auth-cache-monitor-refresh.md)
- [2026-08-01 登录页系统名称与提示精简](2026-08-01-login-page-copy.md)
- [2026-08-01 MQTT Gateway 永久装配与单一运行配置](2026-08-01-mqtt-single-active-runtime.md)
- [2026-07-31 Compose 内置 MQTT Broker 容器开关](2026-07-31-compose-mqtt-broker-profile.md)
- [2026-07-31 MQTT 入站可靠性、未知 DTU 重放与发现闭环](2026-07-31-mqtt-inbound-reliability.md)
- [2026-07-31 MQTT 配置编辑密码掩码](2026-07-31-mqtt-password-edit-mask.md)
- [2026-07-31 MQTT 配置租户 ID 改为选填](2026-07-31-mqtt-config-optional-customer-id.md)
- [2026-07-31 MQTT 配置编辑空密码 SQL 修复](2026-07-31-mqtt-config-edit-postgres-null-cast.md)
- [2026-07-31 Backend MQTT 双向 DEBUG 日志](2026-07-31-mqtt-debug-logging.md)
- [2026-07-31 DTU监控大屏自定义 DTU 管理](2026-07-31-dtu-custom-management.md)
- [2026-07-30 DTU监控大屏主动发现入口](2026-07-30-dtu-monitor-discovery.md)
- [2026-07-29 MQTT 系统配置环境同步与联通测试](2026-07-29-mqtt-system-config-runtime.md)
- [2026-07-26 二级菜单页面标题统一](2026-07-26-secondary-menu-page-layout.md)
- [2026-07-26 信息点创建后图标不显示修复](2026-07-26-information-point-marker-persistence.md)
- [2026-07-26 服务器源码部署包](2026-07-26-deployment-source-package.md)
- [2026-07-25 综合运营大屏楼栋数字孪生重构](2026-07-25-operations-building-digital-twin.md)
- [2026-07-24 仓库协作与知识治理](2026-07-24-repository-governance.md)
- [2026-07-23 系统与资源管理集中交付](2026-07-23-system-resource-management.md)
