# ARCHITECTURE

当前架构按已确认[CURRENT_STATE](CURRENT_STATE.md)整理。对象含义只见[DOMAIN_MODEL](DOMAIN_MODEL.md)，网络/数据契约只见[INTERFACES](INTERFACES.md)。

## 运行模块

```mermaid
flowchart LR
    Browser[Vue浏览器] <--> Proxy[Nginx / Vite代理]
    Proxy <--> Backend[Spring Boot单体]
    Backend <--> DB[(PostgreSQL)]
    Backend <--> Redis[(Redis缓存)]
    Backend --> CAD[Python转换器]
    Backend <--> Files[(上传目录)]
    CAD <--> Files
    Backend <--> MQTT[MQTT Broker]
    MQTT <--> DTU[外部DTU]
    DTU <--> Panel[RS485配线架]
    Backend <-->|SNMP / SSH| Switch[外部交换机]
```

| 模块 | 职责与代码入口 |
|---|---|
| Frontend | 页面、权限可见性、型号几何/机柜/楼层视图、异步任务反馈；[AdminLayout.vue](../frontend/src/layout/AdminLayout.vue)、[index.ts](../frontend/src/router/index.ts) |
| Backend | API、身份校验、业务事务、MQTT/SNMP/SSH适配、任务与审计；[pom.xml](../backend/pom.xml) |
| cad-converter | 源文件解析、候选识别与SVG输出；不负责用户权限或数据库发布；[app.py](../cad-converter/app.py) |
| PostgreSQL | 配置、设备投影、观测、任务和业务记录；Flyway依次执行final-schema V1～V16 |
| Redis | Spring缓存；用户详情短缓存和Excel预览各在Backend进程内，并不使用Redis共享 |
| 文件目录 | LocalStorageService承接上传与公开下载；HTTP转换模式与Backend共享同一路径 |
| Compose | 上述服务加可选Broker；[docker-compose.yml](../docker-compose.yml) |

## 源码职责

| 位置 | 负责内容 |
|---|---|
| frontend/src/pages、components | 业务页面与交互；api/types/utils负责请求、类型声明及视图转换 |
| backend/.../controller、common | REST处理器、公共CRUD基类；专用动作与继承方法同时决定可用接口 |
| backend/.../service、rack | 资源、导入、扫描、机柜上架、端口读模型、规划核验等业务 |
| backend/.../mqtt | Gateway、活动连接、入站收件箱、协议校验、消息投影、查询/response关联和超时 |
| backend/.../security、config | JWT、用户详情缓存、首次改密、角色、CORS和实时连接配置 |
| backend/.../service/snmp、service/vct | SNMP采集、固定厂商CLI适配、凭据加密、SSH执行和结果解析 |
| backend/.../resource、phase2、nms | 通用资源注册表、告警/通知及遗留底层服务；仍在同一应用中 |
| backend/src/main/resources/db/final-schema | 当前有序迁移；db/migration只是历史链，不能混跑 |

`phase2/phase3`是保留的实现/URL命名，不是独立服务。后台worker及定时任务仍在Backend进程，数据库任务表不代表独立调度集群。

## 数据流与事务

1. 人工资源：Vue → Axios → 专用Controller/Service或通用CRUD → PostgreSQL。业务校验不由前端独占；通用入口仍有约束缺口。
2. MQTT观测：Paho → 独立事务收件箱 → 协议/身份校验 → 业务投影和事实记录。未知DTU消息等待REGISTER重放，错误保留。[MqttInboundMessageService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttInboundMessageService.java)、[MqttMessageProcessor.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)。
3. 正式控制：业务服务 → 命令/等待集合/映射目标准备 → Gateway → 协议完成主题 → 状态或超时。通用commands/run绕过部分准备，不能套用正式路径保证。[NmsCommandDispatchService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java)、[CommandMqttService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java)。
4. SNMP：已配置资产 → 采集接口/MAC → 唯一物理绑定 → MAC分析和规划核验。VCT另走SSHworker，不用SNMP模拟检测。[NmsSnmpPollingService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[NmsVctWorker.java](../backend/src/main/java/com/smartpatch/panel/service/vct/NmsVctWorker.java)。
5. 规划：保存规划及PENDING → 提交后异步采集 → 合并RFID/SNMP证据 → 保存核验 → 推送变化。采集失败不回滚已保存的规划。[PlannedLinkVerificationWorker.java](../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationWorker.java)。
6. Excel：预校验保存进程内预览，提交按行事务，整批可部分成功。CAD：解析只产生候选/文件；人工复核后按版本一次数据库事务发布，文件系统不随SQL回滚。[TemplateExcelImportService.java](../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)、[CadImportService.java](../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)。

命令取消和部分工单动作并没有多SQL事务；MQTT/SSH外部副作用不能靠数据库回滚撤回。完整缺口与处置入口见[TASK_BOARD](TASK_BOARD.md)。

## 页面与实时读取

当前侧栏4组19个主入口：工作台2、资源台账6、运维闭环3、系统8；SPP运维、服务中心、帮助等使用页内导航。完整菜单由AdminLayout定义，不从旧README的功能列表推导。

端口概览以认证SSE接收失效通知再重读REST；机柜/告警WebSocket与DTU/CAD/扫描/VCT轮询并存。Origin控制和身份认证是不同机制，具体公开范围见[INTERFACES认证](INTERFACES.md#auth)。Three.js运营场景是程序构造的资源视图，不是实测BIM。

## 部署拓扑

Compose由Frontend/Nginx提供同站页面、API、上传和实时通道；Backend与转换器共享上传目录。开发时Vite代理到本地Backend，CAD可切换embedded子进程。端口、限额和变量由[INTERFACES运行配置](INTERFACES.md#config)维护。

[LocalStorageService.java](../backend/src/main/java/com/smartpatch/panel/service/impl/LocalStorageService.java)是唯一实际文件实现，Compose挂载Backend与转换器共享的上传目录。遗留NMS关系/健康服务仍有调用；它们不因产品页面下线而自动退役。真实部署、备份恢复和设备验收边界见[TASK_BOARD](TASK_BOARD.md#blocked)。
