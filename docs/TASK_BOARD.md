# TASK_BOARD

## NOW

- 云端部署已统一入口，目标环境待更新和验收。[部署步骤](DEPLOYMENT.md)
- 前端五页原型已实现，待云端容器部署后确认。[前端 UI 设计与验收](FRONTEND_UI.md)
- 综合运营大屏已按深色三栏方案改造，目标云端需部署新版本并验收真实告警与机柜定位。[大屏变更](changes/2026-11-30-operations-screen.md)
- 跳线汇总重复生成配线架关系已定位并修复，待云端部署后核对台账、MQTT 回包和同地址重注册。[现场证据和修复](changes/2026-11-30-jumper-status-panel-identity.md)
- CAD 属性块展开、图框选择和超时回包已修复，待目标云端更新 Backend 与转换器后重试原 DXF。[本地验证和现场验收](changes/2026-11-30-cad-conversion-timeout.md)
- 设备管理页已支持运行状态自动与手动刷新，待目标云端核对真实 DTU 和配线架状态变化。[刷新验证](changes/2026-11-30-device-runtime-refresh.md)
- 设备管理已修复已有活动 DTU 关联的配线架首次上架失败，待目标云端更新 Backend 后复验。[上架修复与验证](changes/2026-11-30-device-panel-placement.md)

## NEXT

- 原型确认后，推广到 CAD 图纸识别、设备型号编辑及其余业务页面。

<a id="blocked"></a>
## BLOCKED

- CAD Recognition Engine V2 验收未通过。当前为旧 ASCII DXF 解析器，替代引擎、全局持久化调度和完整空间识别缺失。质量验收还缺少人工标注及多格式真实图纸。[验收矩阵与现有链路实测](changes/2026-11-30-cad-engine-verification.md)
- P01 Windows 原生生产部署暂缓。[历史设计](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)
- 现场验收待环境与设备。覆盖浏览器权限和实时通道、CAD/导入/报表、整栈重启和备份恢复、Broker 断线和多层 Topic、DTU/配线架及交换机。[回归清单](regression/README.md)

## KNOWN ISSUES

- WebSocket一次性票据和Excel预览均为单Backend进程范围；横向扩容前必须设计共享或可验证状态。Excel当前以TTL、容量限制和重新校验控制风险。
- SNMP采集只支持v1/v2c；旧v3记录可查看但必须改为受支持版本后才能保存，完整v3凭据链未实现。
- CAD交付只承诺在图内找到房间和信息点，不提供真实尺度、一符号多点或通用DWG/GIS能力。
- 报表不保存历史时点快照；设备报表是当前明细，其他报表按当前或明确事件时间统计。
