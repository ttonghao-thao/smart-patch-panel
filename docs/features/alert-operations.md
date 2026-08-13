# 告警、映射同步与批量配置广播

## 告警闭环

【服务中心 > 告警中心】以端口级告警为运维入口。每条告警详情包含精确位置、期望/实际 UID、关联 EVENT、平台规则命中、处理时间线和关联工单。运维人员可确认、定位到端口、进入受控 LED 定位、转工单及查看恢复结果，无需复制数据库 ID。

EVENT 是不可覆盖的物理变化事实，ALARM 是已应用期望映射下的合规偏离。平台规则将同端口 EVENT/ALARM 关联；同一 UID 在不同端口的短窗口出现时形成 `SUSPECTED_MOVE` 分析；同一活跃 WARNING 连续第三次发生时升级为 CRITICAL 并生成升级通知和日志。规则命中保存参与端口、时间窗口和证据，不覆盖原始 MQTT 事实。

只有后续正常 STATUS 与 DTU 已确认的 `applied_expected_jumper_uid` 一致，系统才自动恢复该精确端口的活动告警。恢复、升级、工单转入处理中均写告警操作时间线。告警转工单按 alert 幂等，重复点击返回同一工单。

## 映射同步

配线架端口详情中的“同步此关系到 DTU”调用关系级 API `POST /api/nms/port-relations/{relationId}/sync-to-dtu`。发布状态与最终 7.11 response 分离；只有匹配租户、DTU、命令和 `original_msg_id` 的 response 才写入 `APPLIED`。

## 批量配置广播

【系统配置 > DTU 批量配置广播】是 7.15 正式入口，采用结构化配置项和风险确认。目标 `customer_id` 从当前运行 MQTT 配置确定或验证，绝不硬编码。发布前先创建任务和每台当前 DTU 的目标记录；每个 `BROADCAST_CONFIG` response 更新该 DTU 的成功、失败或超时结果，任务汇总 `COMPLETED/PARTIAL/FAILED`。

协议没有独立的广播前预校验命令。页面明确要求先用控制接口测试对代表性 DTU 执行协议已有查询、确认在线和现场范围，不凭空发送未定义命令。

## 相关变更

- [P1 告警与运维闭环](../changes/2026-08-13-p1-alert-operations-closure.md)
