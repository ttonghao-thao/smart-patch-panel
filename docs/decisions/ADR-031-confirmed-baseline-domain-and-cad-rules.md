# ADR-031：确认设备身份、集中运维、DTU配置与CAD规则边界

- 状态：Accepted
- 日期：2026-09-12

## 决定

1. 系统配置支持按当前租户全部DTU广播，也支持选择一台或多台DTU逐台下发APPLY_DTU_CONFIG。逐台命令分别记录发布与响应，不能把批次请求成功当作设备应用成功。
2. devices.device_id在全平台唯一，不因来源、设备类型或customer_id放宽。
3. 配线架资产身份由控制DTU与RS485 address共同决定。任一变化都创建新资产；仅机柜或U位变化继续使用原资产。
4. 当前是一个运维团队统一管理。customer_id承担MQTT路由和归属，不建立用户之间的客户数据隔离。
5. nms_port_relations、nms_terminal_macs、nms_relation_status_view和actual_port_links不再属于运行模型；新部署由迁移删除，规划与核验只使用当前主模型。
6. CAD成果用于定位房间和信息点，坐标保持图内百分比。未知单位不阻止发布，但系统不把坐标解释为真实长度。
7. CAD识别规则按楼栋维护，使用一个#表示数字后缀。规则变化只影响明确发起的重新识别，不静默覆盖已复核候选。

## 影响

- V17追加全局设备唯一索引、配线架identity_key、旧关系表清理及cad_recognition_rules。
- MQTT协议源与浏览器副本统一panel_id身份说明及APPLY_DTU_CONFIG命令。
- 旧信息点关联兼容查询返回410；旧关系计算服务和SNMP调用被移除。
- 新增CAD规则管理REST和页面入口，Backend把楼栋规则传给HTTP或embedded转换器。

历史ADR中与上述决定冲突的段落由本ADR替代，历史文件保留。
