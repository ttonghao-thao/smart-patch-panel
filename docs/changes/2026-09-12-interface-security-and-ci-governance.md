# 兼容接口安全与CI治理

- 日期：2026-09-12
- Issue：无
- Pull Request：无
- 状态：已实现，未提交

## 背景与问题

基线复查批次A、B包含C03～C08、C12、C27及S04-01。问题集中在通用入口泄露敏感字段或写入协议事实、旧动作绕过正式服务、实时握手缺少身份、工单审计与事务不完整，以及治理脚本和CI未覆盖当前迁移目录与converter。

## 最终行为

- 通用资源按phase限制，协议事实、观测和任务记录只读；MQTT/SMTP密码从所有通用读取路径移除，掩码或空密码更新保留原值。
- 旧commands run/cancel与HTTP heartbeat返回410；CommandManagePage只保留查询和导出。
- 告警、NMS查询、运维刷新和工单动作使用Principal审计；工单状态与日志原子提交，同告警并发转单由行锁串行化。
- WebSocket改为认证REST签发、握手一次性消费的30秒进程内票据；前端告警和机柜实时连接统一申请票据并处理连接竞态。
- 治理脚本改查`db/final-schema`；CI新增Python 3.12 converter测试，并把cad-converter源码纳入变更记录检查。

## 影响范围

Backend controller/resource/security/service及相应测试，Frontend通用CRUD、告警/机柜实时连接、命令/工单页面，CI、贡献指南和核心接口文档。未修改Schema、迁移或MQTT协议。

## 权限和兼容性

phase2通用写入只允许SUPER_ADMIN/ADMIN，phase3当前资源只读。告警处置、工单转单/process/close允许O，assign只允许A。三个旧动作对有权用户返回410；未知外部调用方需要迁移到正式控制入口。

WebSocket票据属于当前单Backend进程，多实例部署前需要共享或可验证方案。该变化不解决待裁决的全资源租户隔离。

## 自动测试与人工验收

- Backend：`mvn -q test`，437项通过；日志中的MQTT连接失败和CAD missing堆栈来自预期失败分支测试。
- Frontend：`npm test -- --run`，19个文件、138项通过；`npm run build`通过，保留约3.4 MiB大chunk警告。
- Converter：`python3 -m unittest discover -s cad-converter -p 'test_*.py'`，12项通过。
- final-schema：16个文件、16个唯一版本；Controller索引为47个。
- 本机无pwsh，未执行PowerShell治理脚本；协议源/发布副本的APPLY差异仍会使完整治理检查失败。未运行真实PostgreSQL、浏览器、Broker、设备、Docker或远端CI验收。

## 风险、回滚和后续事项

回滚需要同时恢复前后端WebSocket契约及旧入口行为，不能只恢复页面。发布前按[兼容接口与实时认证回归](../regression/compatibility-interface-security.md)执行真实角色、事务和代理验收；C/D/E/F仍按任务板独立确认。
