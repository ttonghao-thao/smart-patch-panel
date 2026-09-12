# 已确认基线决策实现

## 为什么改

四阶段基线复查中的C02、C09、C10、C11、C16、C20、C21已由用户明确裁决，需要把分歧从“待判断”转成可运行约束，同时保持当前规划、核验和运维逻辑。

## 最终实现

- 系统配置支持选择一个、多个或当前租户全部DTU。指定目标逐台创建APPLY_DTU_CONFIG正式命令，返回每台发布成功或失败；全部目标保留BROADCAST_CONFIG响应追踪。
- V17将devices.device_id改为全局唯一；dtu_panels增加DTU+RS485 address身份键。DTU或地址变化形成新设备资产，机柜/U位变化不改身份。
- 明确当前是集中运维模式，customer_id不作为登录用户的数据隔离边界。
- V17删除nms_port_relations、nms_terminal_macs、nms_relation_status_view、actual_port_links及关系同步/计算残留；SNMP继续触发planned_link_verifications，旧信息点link兼容接口返回410。
- CAD继续发布图框百分比位置并明确仅用于查找房间/信息点；新增楼栋级识别规则CRUD和页面入口。#代表数字后缀，规则经Backend传给HTTP/embedded converter，用户可明确重新识别未发布任务。
- MQTT协议源和浏览器发布副本已同步APPLY及配线架身份说明。

## 主要影响文件

- Backend：MqttBroadcastService/Controller、MqttMessageProcessor、CadRecognitionRuleService/Controller、CadImportService/Worker、NmsSnmpPollingService、V17迁移。
- Frontend：SystemConfigPage、CadImportPage。
- Converter：app.py及test_app.py。
- 文档：DOMAIN_MODEL、INTERFACES、ARCHITECTURE、DECISIONS、TASK_BOARD、PLANNED和基线复查报告。

## 验证

- `backend`: `mvn -q test`，441项通过，0失败/错误/跳过。
- `frontend`: `npm test -- --run`，19个文件、138项通过；`npm run build`通过，保留既有大chunk提示。
- 仓库根：`python3 -m unittest discover -s cad-converter -p 'test_*.py'`，14项通过。
- 协议源/发布副本逐字一致；final-schema V1～V17版本唯一；48个Controller均进入INTERFACES索引；核心、变更、决策及回归文档552个本地链接无缺失；运行源码无已删除旧关系模型引用；`git diff --check`通过，仅提示既有PowerShell文件未来换行转换。

真实PostgreSQL/Flyway、Broker与真实DTU/配线架响应、浏览器交互和真实项目DXF效果仍需部署环境验收。

项目按已确认范围重新构建部署，因此V17不提供既有库中重复`device_id`或重复DTU/address记录的自动改名、合并和数据保留迁移。发布前按[已确认基线决策回归](../regression/confirmed-baseline-decisions.md)在空库及真实设备环境验收。
