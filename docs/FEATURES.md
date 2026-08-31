# 功能说明索引

本目录描述“当前系统是什么”，是面向产品、开发、测试和运维的功能现状入口。历史需求与每次修改见 `docs/changes/`，长期决定见 `docs/decisions/`，重点验收步骤见 `docs/regression/`。

| 功能域 | 当前说明 | 重点回归 |
| --- | --- | --- |
| 页面框架 | [二级菜单内容页框架](features/secondary-menu-page-layout.md) | [后台壳层与帮助文档滚动](regression/page-shell-and-help-scroll.md) |
| 系统管理与帮助 | [系统管理](features/system-management.md) | [后台壳层与帮助文档滚动](regression/page-shell-and-help-scroll.md) |
| 容器部署 | [容器运行时与时区](features/deployment-runtime.md) | [容器时区](regression/container-timezone.md) |
| 系统管理 | [系统管理](features/system-management.md) | [系统设备与 OTA](regression/system-device-and-ota.md) |
| 设备资产 | [设备管理](features/device-management.md) | [系统设备与 OTA](regression/system-device-and-ota.md)、[机柜与端口链路](regression/rack-and-port-link.md) |
| 端口实例 | [端口管理](features/port-management.md) | [端口管理](regression/port-management.md)、[机柜与端口链路](regression/rack-and-port-link.md) |
| 楼栋资源 | [楼栋管理](features/building-management.md) | [楼栋与信息点](regression/building-information-point.md) |
| 楼栋 CAD | [楼栋 CAD 图纸识别](features/cad-building-import.md) | [CAD 图纸识别](regression/cad-building-import.md) |
| 信息点 | [信息点管理](features/information-point-management.md) | [楼栋与信息点](regression/building-information-point.md) |
| 机柜 | [机柜管理](features/rack-management.md) | [机柜与端口链路](regression/rack-and-port-link.md) |
| DTU/监控/OTA | [DTU 监控与固件升级](features/dtu-monitoring-and-ota.md) | [系统设备与 OTA](regression/system-device-and-ota.md) |
| SPP 运维 | [SPP 运维与 SNMP MAC 扫描](features/spp-operations.md) | [SPP 运维与 SNMP 扫描](regression/spp-operations-snmp-scan.md) |
| 服务中心 | [服务中心](features/service-center.md) | [服务中心指令查询](regression/service-center-command-query.md) |
| 告警事实与处置 | [告警事实与处置](features/alert-operations.md) | 服务中心与端口管理回归 |
| 工作台与大屏 | [工作台与综合运营大屏](features/operations-workbench.md) | 对应功能文档中的验收清单 |

## 维护原则

- 功能文档只保留当前有效行为，不按日期堆叠历史。
- 每次用户可见变化都建立独立变更记录，并从功能文档链接过去。
- 反复出错、跨模块或高风险链路必须维护回归清单。
- 协议内容以 `docs/线架系统功能需求与MQTT协议设计.md` 为最高依据。
- 功能说明与源码冲突时，先确认真实实现和产品决定，再在同一提交中修正文档或代码。
