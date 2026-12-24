# 回归清单

回归清单覆盖跨模块、高风险或曾反复出错的用户链路。它不是单元测试列表，而是发布前可执行的业务验收步骤。

新增清单从 `docs/templates/regression.md` 复制。每一步包含前置数据、操作、预期结果和权限要求；修复重复缺陷时必须把复现步骤补入对应清单。

交付运行回归从[云端容器验收](../DEPLOYMENT.md#云端验收)进入。CI 证据、实际访问结果与硬件响应分别记录。

深色三栏、楼栋楼层机柜下钻及告警定位见[综合运营大屏回归](operations-screen-digital-twin.md)。

当前服务中心的指令、告警与工单闭环验收见[服务中心指令查询回归](service-center-command-query.md)。

通用资源、关闭的兼容动作、工单事务与WebSocket票据验收见[兼容接口与实时认证回归](compatibility-interface-security.md)。

DTU 配置下发范围（v3 起仅按租户广播）、设备/配线架身份、旧关系退役和CAD楼栋规则验收见[已确认基线决策回归](confirmed-baseline-decisions.md)。MQTT v3 的注册、回包形态、配置广播和 `.tar.gz` OTA 验收项并入[系统设备与 OTA 回归](system-device-and-ota.md)。

D08～D10、报表/类型及历史契约收尾验收见[最终基线契约回归](final-baseline-contracts.md)。

交换机运维、SNMP MAC 扫描、MAC 监控与 VCT 检测见 [SPP 运维工作台回归](spp-network-operations.md)。

- [IC01～IC13 信息点用途、设备接入与图标](../changes/2026-12-18-icons.md) 包含隔离环境、角色、操作和预期结果。

## RACK-04 机柜联动

按[验收记录](../changes/2026-12-21-rack-live.md)在隔离设备复测。VIEWER 不显示写操作，管理员在单柜和多柜定位同一端口，连续心跳和插拔期间保持选择与缩放。用不同机柜的面板构造旧期望和新标签，核对采集、取消、清除确认、版本改变、缺报阻断以及成功和失败后的物理复查。
