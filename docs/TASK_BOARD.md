# TASK_BOARD

## NOW

- SPP 运维四页完成编码、迁移和隔离验收。现场 SNMP、VCT 及云端整栈待验。[实施与证据](changes/2026-12-09-spp-network-operations.md)

- 基础资料、系统配置及 DTU 下发闭环已实施。隔离环境验证通过，当前交换机样张识别与现场验收仍待完成。[实施与验收](changes/2026-12-09-basic-data-system-config.md)

- 设备型号支持背面样张，机柜支持双面查看和缩放，柜体间距为 60 px，U 位字号随缩放调整，端口管理后台同步移除加载遮罩。[变更与验收](changes/2026-12-08-rack-rear-and-port-refresh.md)

- 二维机柜按实物安装尺寸校准，交换机 SNMP 两字段改为选填。[变更与验收](changes/2026-12-07-rack-dimensions-optional-snmp.md)

- 部署反馈整改见[全柜显示与 CAD 发布归属复核](changes/2026-12-07-rack-fit-cad-floor-review.md)。

- 机柜二维正视图按参考样张重构，实施与验收见[机柜可视化方案](rack-visualization-redesign.md#实施与验收记录)。

- 规划链路已改为配线架 RFID 核验，交换机 SNMP 独立诊断。目标云端待验真实状态回包和交换机端口变化。[变更与验收](changes/2026-12-03-panel-rfid-ledger.md)

- 云端部署已统一入口，目标环境待更新和验收。[部署步骤](DEPLOYMENT.md)
- 前端五页原型已实现，待云端容器部署后确认。[前端 UI 设计与验收](FRONTEND_UI.md)
- 综合运营大屏已按深色三栏方案改造，目标云端需部署新版本并验收真实告警与机柜定位。[大屏变更](changes/2026-11-30-operations-screen.md)
- 跳线汇总重复生成配线架关系已定位并修复，待云端部署后核对台账、MQTT 回包和同地址重注册。[现场证据和修复](changes/2026-11-30-jumper-status-panel-identity.md)
- CAD Recognition Engine V2 在现有识别入口替换旧解析链路。升级步骤、自动化及现场待验项见[替换与验证](changes/2026-12-01-cad-recognition-v2.md)。
- CAD V2 第二轮已复验参考原图，并推进编号证据、差异采纳、几何投影和生命周期整改。逐项状态及证据见[验收整改追溯](changes/2026-12-01-cad-v2-remediation.md#第二轮整改)。
- CAD 独立启动与 DTU 心跳恢复已合入，目标云端仍需用原图和设备复验。[现场取证与验证](changes/2026-12-01-cad-resource-dtu-recovery.md)
- 设备管理页已支持运行状态自动与手动刷新，待目标云端核对真实 DTU 和配线架状态变化。[刷新验证](changes/2026-11-30-device-runtime-refresh.md)
- 设备管理已修复已有活动 DTU 关联的配线架首次上架失败，待目标云端更新 Backend 后复验。[上架修复与验证](changes/2026-11-30-device-panel-placement.md)

## NEXT

- 原型确认后，推广到设备型号编辑及其余业务页面。

<a id="blocked"></a>
## BLOCKED

- CAD V2 最终验收等待独立验收报告与 280 项原矩阵、参考工程图的人工标注、可强制执行 4 CPU / 8 GiB 的目标 Linux Compose 环境及现网回滚备份。[待完成项与上线影响](changes/2026-12-01-cad-v2-remediation.md#生产切换待完成项) · [回归清单](regression/cad-building-import.md)
- CAD V2 首轮独立交付验收未通过，原报告记录 Compose 健康检查、复核保留、坐标、几何及拓扑缺陷。[独立验收报告与矩阵](changes/2026-12-01-cad-v2-independent-acceptance.md)
- P01 Windows 原生生产部署暂缓。[历史设计](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)
- 现场验收待环境与设备。覆盖浏览器权限和实时通道、CAD/导入/报表、整栈重启和备份恢复、Broker 断线和多层 Topic、DTU/配线架及交换机。[回归清单](regression/README.md)

## KNOWN ISSUES

- WebSocket一次性票据和Excel预览均为单Backend进程范围；横向扩容前必须设计共享或可验证状态。Excel当前以TTL、容量限制和重新校验控制风险。
- SNMP 采集支持 v1/v2c。旧 v3 版本可查看，保存前可清空或改为受支持的版本。[采集与保存契约](INTERFACES.md#switch)
- CAD 已声明单位仍用于图内识别。现场长度和物理端口连通性由测量、资产及设备观测确认。二层参考图的点位稀疏仍需标注核对。
- 报表不保存历史时点快照；设备报表是当前明细，其他报表按当前或明确事件时间统计。
