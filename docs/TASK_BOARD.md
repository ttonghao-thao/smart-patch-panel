# TASK_BOARD

## NOW

- O01～O06、单一V1 Schema和活动文档精简已完成；单一V1已在远端CI的空PostgreSQL 16上执行通过。当前没有尚未编码的已授权事项。实现与验证见[2026-09-12变更记录](changes/2026-09-12-optimization-and-schema-reset.md)。

## NEXT

- 暂无。新增能力必须先有明确需求、设备清单或部署目标，再进入开发。

<a id="blocked"></a>
## BLOCKED

- P01 Windows原生生产部署：用户明确暂缓；不开发服务安装、启停、升级和恢复脚本。历史设计仅在恢复该需求时从[归档](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)读取。
- 实环境验收：真实浏览器角色/WebSocket/CAD/导入/报表、Linux整栈重启与备份恢复、Broker断线、多层Topic、DTU/配线架RFID/LED/OTA及交换机SNMP/SSH/VCT仍需对应环境和设备；自动化测试不能替代这些证据。

## KNOWN ISSUES

- WebSocket一次性票据和Excel预览均为单Backend进程范围；横向扩容前必须设计共享或可验证状态。Excel当前以TTL、容量限制和重新校验控制风险。
- SNMP采集只支持v1/v2c；旧v3记录可查看但必须改为受支持版本后才能保存，完整v3凭据链未实现。
- CAD交付只承诺在图内找到房间和信息点，不提供真实尺度、一符号多点或通用DWG/GIS能力。
- 报表不保存历史时点快照；设备报表是当前明细，其他报表按当前或明确事件时间统计。
