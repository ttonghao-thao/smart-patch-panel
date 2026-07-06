# LinkPanel NMS 前端 WEB 运维门户 Codex 执行设计文档

> 适用对象：Codex / Cursor / VSCode Agent / 本地前端开发代理  
> 目标：在已有后端代码基础上，实现 LinkPanel NMS 前端 WEB 运维门户。  
> 重要限制：本文件不是让 Codex 立即写代码，而是要求 Codex 先审查现有项目，再输出用户操作流程、测试设计，确认后再实现。  
> 后端状态：后端代码已实现，前端必须接入真实后端 API；若某接口缺失，必须明确标记为 mock 或待联调，不允许静态假按钮。  
> 前端目标：覆盖运维人员从空间建模、信息点管理、机柜设备配置、端口关系、电子地图、告警定位到报表查看的完整操作闭环。
> 概念说明：LinkPanel NMS即本项目smart-patch-panel，前端web展示LinkPanel NMS

---

## 0. 总体约束

### 0.1 本次任务范围

实现 NMS 前端 WEB 运维门户，包含：

1. 登录与主布局。
2. 首页大屏 / 运维工作台。
3. 大楼、楼层、房间、配线间管理。
4. 楼层电子地图。
5. 信息点管理与二维码。
6. 配线间 / 机柜视图。
7. DTU 与 RS-485 链路视图。
8. 配线架管理与端口图形展示。
9. 交换机管理与端口图形展示。
10. 端口关系管理。
11. 链路拓扑视图。
12. 告警中心与告警定位。
13. MAC 监控。
14. VCT 检测。
15. 导入导出中心。
16. 系统配置、用户与权限。

### 0.2 严禁行为

Codex 实现时禁止：

```text
1. 不写静态假按钮。
2. 不写无行为弹窗。
3. 不写只展示不提交的表单。
4. 不写无法触发真实接口的操作。
5. 不把状态颜色写死在 UI 中，必须由数据字段映射得出。
6. 不跳过 loading / disabled / error / retry。
7. 不直接处理 MQTT / SNMP 底层协议，前端只调用后端 API。
8. 不绕过权限校验。
9. 不在未写测试前直接实现复杂页面。
```

### 0.3 允许 mock 的条件

只有在后端接口确实不存在时才允许 mock，并且必须满足：

```text
1. mock 文件位置明确。
2. mock 数据结构与计划接口一致。
3. 页面上或 README 中明确标注“待后端联调”。
4. 所有 mock 必须集中管理，不允许散落在组件内。
5. mock 必须可以被真实 API 替换，不得影响业务流程。
```

---

## 1. 第一步：先阅读当前项目，不要直接写代码

Codex 启动后必须先执行代码审查，输出《前端实现前置审查报告》，不得直接创建页面。

### 1.1 必须检查的项目内容

请检查当前项目：README、.env.example、docker-compose.yml，以及前后端代码目录

### 1.2 必须确认的技术栈

请确认：

```text
1. 前端框架：Vue 3 / React。
2. 是否使用 TypeScript。
3. 路由方案：Vue Router / React Router。
4. 状态管理：Pinia / Redux / Zustand / 其他。
5. UI 组件库：Element Plus / Ant Design Vue / Ant Design React / 其他。
6. API 封装：axios / fetch / request client。
7. 权限实现：路由守卫 / 菜单权限 / 按钮权限。
8. 测试框架：Playwright / Vitest / Storybook / Testing Library。
9. 是否已有布局组件。
10. 是否已有登录页。
11. 是否已有 WebSocket 封装。
12. 是否已有表格、表单、上传、抽屉、弹窗、图表组件。
```

### 1.3 必须输出的前置审查报告

Codex 必须先输出：

```text
1. 当前项目目录结构摘要。
2. 已有路由列表。
3. 已有页面列表。
4. 已有组件列表。
5. 已有 API 封装方式。
6. 已有状态管理方式。
7. 已有权限控制方式。
8. 已有测试框架和测试目录。
9. 可以复用的组件。
10. 需要新增的组件。
11. 需要新增的路由。
12. 需要新增的 API client。
13. 需要 mock 或待联调的接口。
14. 风险点和建议实现顺序。
```

只有完成该报告后，才进入第二步。

---

## 2. 第二步：输出用户操作流程

Codex 必须为每个核心页面先输出用户操作流程，不允许直接实现。

每个流程必须包含：

```text
1. 用户从哪个入口进入。
2. 每一步点击什么。
3. 页面展示什么状态。
4. 调用哪些接口。
5. 成功后如何变化。
6. 失败后如何提示。
7. loading / disabled / retry 怎么处理。
8. 权限不足怎么处理。
```

---

# 3. 核心用户流程设计

## 3.1 登录与进入首页大屏

### 入口

用户打开系统地址：

```text
/login
```

### 操作流程

1. 用户输入用户名和密码。
2. 点击“登录”。
3. 前端调用登录接口。
4. 登录按钮进入 loading，表单 disabled。
5. 成功后保存 token 和用户权限。
6. 跳转到 `/dashboard`。
7. dashboard 加载统计数据和最近告警。

### 调用接口

```text
POST /api/auth/login
GET /api/auth/me
GET /api/dashboard/summary
GET /api/alarms?status=ACTIVE&limit=10
GET /api/dashboard/trends
```

### 成功状态

```text
1. 显示大楼、楼层、房间、配线间、机柜、DTU、配线架、交换机、信息点数量。
2. 显示当前告警数量。
3. 显示设备在线率。
4. 显示端口使用率。
5. 显示最近告警列表。
```

### 失败状态

```text
1. 用户名或密码错误：提示“用户名或密码错误”。
2. 网络错误：提示“网络异常，请重试”。
3. 服务器错误：提示“系统暂不可用，请稍后再试”。
```

### loading / disabled / retry

```text
1. 登录中按钮显示 loading。
2. 登录中禁止重复提交。
3. 网络失败后允许点击重试。
```

### 权限不足

登录成功但没有任何菜单权限时：

```text
提示“当前账号未分配系统权限，请联系管理员”。
停留在空状态页面。
```

---

## 3.2 大楼初始化流程

### 入口

```text
左侧菜单：空间管理 -> 大楼管理
路由：/buildings
```

### 操作流程

1. 用户进入大楼管理页。
2. 页面调用大楼列表接口。
3. 点击“新增大楼”。
4. 打开大楼表单弹窗或抽屉。
5. 填写大楼编号、大楼名称、地址、楼层数量、备注。
6. 上传大楼图片。
7. 点击“保存”。
8. 调用新增接口。
9. 成功后关闭弹窗，刷新列表。
10. 新大楼卡片显示图片和统计信息。

### 调用接口

```text
GET /api/buildings
POST /api/buildings
PUT /api/buildings/{id}
DELETE /api/buildings/{id}
POST /api/files/upload
```

### 表单校验

```text
1. 大楼编号必填。
2. 大楼名称必填。
3. 楼层数量必须为正整数。
4. 图片格式限制 jpg/png/svg。
5. 图片大小超限要提示。
```

### 成功状态

```text
1. 新增成功 toast。
2. 列表刷新。
3. 新大楼可点击进入楼层管理。
```

### 失败状态

```text
1. 编号重复：提示“大楼编号已存在”。
2. 上传图片失败：提示“图片上传失败，可重试”。
3. 保存失败：保留表单内容，不关闭弹窗。
```

### loading / disabled / retry

```text
1. 保存中按钮 loading。
2. 保存中禁用表单提交按钮。
3. 图片上传失败显示重试按钮。
4. 列表加载失败显示空状态和重试按钮。
```

### 权限不足

```text
1. 无查看权限：路由拦截，显示 403。
2. 无新增权限：隐藏或禁用“新增大楼”按钮。
3. 无编辑权限：隐藏编辑按钮。
4. 无删除权限：隐藏删除按钮。
```

---

## 3.3 楼层与房间 / 配线间配置流程

### 入口

```text
大楼管理 -> 点击某大楼 -> 楼层管理
路由：/buildings/:buildingId/floors
```

### 操作流程

1. 用户点击某个大楼。
2. 页面进入楼层管理。
3. 点击“新增楼层”。
4. 输入楼层名称，如 1F / 2F / 3F / B1。
5. 上传楼层电子地图，可后续上传。
6. 保存楼层。
7. 点击某楼层进入房间管理。
8. 点击“新增房间”。
9. 选择房间类型：配线间 / 弱电间 / 办公室 / 会议室 / 教室 / 设备间 / 其他。
10. 若是配线间，后续允许添加机柜。
11. 若是普通房间，后续允许添加信息点。

### 调用接口

```text
GET /api/buildings/{buildingId}/floors
POST /api/floors
PUT /api/floors/{id}
DELETE /api/floors/{id}

GET /api/floors/{floorId}/rooms
POST /api/rooms
PUT /api/rooms/{id}
DELETE /api/rooms/{id}
POST /api/files/upload
```

### 页面状态

```text
1. 楼层卡片显示房间数、配线间数、信息点数、机柜数、告警数。
2. 房间列表按房间类型显示图标。
3. 配线间显示机柜入口。
4. 普通房间显示信息点入口。
```

### 失败与权限

同大楼流程。删除楼层或房间前必须检查是否存在下级资源；若存在，不允许删除并提示原因。

---

## 3.4 楼层电子地图流程

### 入口

```text
楼层管理 -> 点击“电子地图”
路由：/floors/:floorId/map
```

### 操作流程

1. 用户进入楼层电子地图。
2. 页面加载楼层地图、房间、配线间、信息点坐标、告警点位。
3. 若未上传地图，显示上传引导。
4. 用户点击“上传地图”。
5. 上传 JPG / PNG / SVG。
6. 上传成功后展示地图。
7. 左侧展示未定位信息点。
8. 用户拖拽信息点到地图上。
9. 点击“保存点位”。
10. 调用坐标保存接口。
11. 成功后点位变为已定位。
12. 用户点击点位，右侧打开详情抽屉。

### 调用接口

```text
GET /api/floors/{floorId}/map
POST /api/floors/{floorId}/map
GET /api/floors/{floorId}/map-objects
PUT /api/info-points/{id}/position
PUT /api/info-points/positions/batch
GET /api/info-points/{id}
GET /api/info-points/{id}/link
```

### 页面展示状态

```text
1. 地图加载中：骨架屏。
2. 无地图：空状态 + 上传按钮。
3. 有地图：显示地图画布。
4. 未定位点位：左侧列表。
5. 已定位点位：地图图标。
6. 告警点位：红色闪烁。
7. 搜索命中：黄色光圈 + 红色闪烁。
```

### loading / disabled / retry

```text
1. 地图上传中按钮 loading。
2. 保存坐标时禁用保存按钮。
3. 保存失败时保留本地拖拽位置并提示重试。
4. 地图加载失败显示“重新加载”。
```

### 权限不足

```text
1. 无地图查看权限：403。
2. 无点位编辑权限：禁止拖拽，提示只读模式。
3. 无上传权限：隐藏上传按钮。
```

---

## 3.5 信息点管理流程

### 入口

```text
左侧菜单：信息点管理
路由：/info-points
```

### 操作流程

1. 用户进入信息点列表。
2. 默认加载第一页信息点。
3. 用户可按大楼、楼层、房间、信息点编号、姓名、电话、MAC、IP 查询。
4. 点击“新增信息点”。
5. 填写信息点编号、所属大楼、楼层、房间、姓名、电话、部门、MAC、IP、VLAN、终端类型。
6. 保存后刷新列表。
7. 点击某信息点编号，打开详情抽屉。
8. 点击“定位地图”，跳转到楼层地图并高亮点位。
9. 点击“查看链路”，展示信息点到配线架端口、交换机端口、MAC/IP 的链路。
10. 鼠标悬停二维码图标，显示二维码预览。
11. 点击“下载二维码”，下载该信息点二维码。

### 调用接口

```text
GET /api/info-points
POST /api/info-points
PUT /api/info-points/{id}
DELETE /api/info-points/{id}
GET /api/info-points/{id}
GET /api/info-points/{id}/link
GET /api/info-points/{id}/qrcode
GET /api/info-points/qrcodes/download
POST /api/imports/info-points
GET /api/imports/{taskId}
```

### 表单校验

```text
1. 信息点编号必填且唯一。
2. 所属大楼、楼层、房间必填。
3. 电话格式可配置，不强制中国手机号。
4. MAC 地址格式校验。
5. IP 地址格式校验。
6. VLAN 为 1~4094 的整数。
```

### 成功后变化

```text
1. 列表刷新。
2. 总量更新。
3. 若新增时带坐标，地图可显示。
4. 若绑定链路，详情显示完整链路。
```

### 失败提示

```text
1. 编号重复：提示信息点编号已存在。
2. 房间缺失：提示必须选择房间。
3. 接口失败：保留表单内容。
4. 导入失败：显示失败行下载。
```

---

## 3.6 信息点导入流程

### 入口

```text
信息点管理 -> 导入
路由：/info-points/import
```

### 操作流程

1. 用户点击“下载模板”。
2. 填写 Excel。
3. 上传 Excel。
4. 前端显示上传中。
5. 后端解析后返回导入任务。
6. 前端轮询任务状态或通过 WebSocket 接收结果。
7. 显示总行数、成功行数、失败行数。
8. 若有失败行，显示下载失败行按钮。
9. 导入成功后可跳转信息点列表。

### 调用接口

```text
GET /api/import-templates/info-points
POST /api/imports/info-points
GET /api/imports/{taskId}
GET /api/imports/{taskId}/failed-rows
```

### 测试重点

必须覆盖：

```text
1. 文件格式错误。
2. 必填字段缺失。
3. 部分行失败。
4. 全部成功。
5. 接口失败。
6. 重试上传。
```

---

## 3.7 配线间 / 机柜视图流程

### 入口

```text
房间管理 -> 点击配线间 -> 机柜视图
或：左侧菜单 -> 机柜与设备 -> 机柜视图
路由：/wiring-rooms/:roomId/racks
```

### 操作流程

1. 用户选择大楼、楼层、配线间。
2. 页面加载该配线间下机柜列表。
3. 若无机柜，显示空状态和“新增机柜”。
4. 点击“新增机柜”。
5. 输入机柜编号、名称、高度、排序、备注。
6. 保存后新增机柜展示在页面。
7. 点击机柜某个 U 位。
8. 选择添加设备：DTU / 配线架 / 交换机。
9. 填写设备信息。
10. 保存设备。
11. 设备出现在对应 U 位。
12. 拖拽设备到其他 U 位。
13. 系统检测 U 位冲突。
14. 保存新 U 位。
15. 点击设备打开详情。
16. 点击配线架/交换机端口查看端口详情。

### 调用接口

```text
GET /api/wiring-rooms/{roomId}/cabinets
POST /api/cabinets
PUT /api/cabinets/{id}
DELETE /api/cabinets/{id}

GET /api/cabinets/{id}/rack-view
POST /api/devices
PUT /api/devices/{id}
DELETE /api/devices/{id}
PUT /api/devices/{id}/rack-position

GET /api/patch-panels/{id}/ports
GET /api/switches/{id}/ports
```

### 页面状态

```text
1. 机柜加载中显示骨架屏。
2. 机柜为空显示新增引导。
3. 设备正常显示绿色边框。
4. 设备离线显示蓝灰色。
5. 设备告警显示红色边框闪烁。
6. U 位冲突显示红色不可放置。
7. 合法 U 位显示绿色可放置。
```

### 权限不足

```text
无编辑权限时：
1. 机柜和设备只读。
2. 禁止拖拽。
3. 隐藏新增和删除按钮。
```

---

## 3.8 DTU 与 RS-485 链路流程

### 入口

```text
DTU 管理 -> 点击某 DTU -> RS-485 链路
路由：/dtus/:id/rs485-chain
```

### 操作流程

1. 用户进入 DTU 列表。
2. 点击某 DTU。
3. 页面加载 DTU 详情和 RS-485 链路节点。
4. 按 position 顺序展示配线架。
5. 在线节点绿色。
6. 离线节点蓝灰色。
7. 若 position 后续连续离线，提示疑似链路断点。
8. 点击配线架节点可跳转机柜视图并高亮配线架。
9. 点击“查询 DTU 状态”调用后端命令接口。
10. 点击“查询跳线状态”刷新配线架端口状态。

### 调用接口

```text
GET /api/dtus
GET /api/dtus/{id}
GET /api/dtus/{id}/rs485-chain
POST /api/dtus/{id}/query-status
POST /api/dtus/{id}/query-jumpers
```

### 失败处理

```text
1. DTU 不在线：操作按钮 disabled，并提示 DTU 离线。
2. 命令下发失败：提示失败原因，可重试。
3. 响应超时：显示“命令已下发但未收到响应”，允许刷新。
```

---

## 3.9 配线架端口流程

### 入口

```text
机柜视图 -> 点击配线架
或：配线架管理 -> 配线架详情
路由：/patch-panels/:id/ports
```

### 操作流程

1. 页面展示 24 口配线架图。
2. 端口颜色由数据字段决定。
3. 点击端口打开详情抽屉。
4. 查看 actual_jumper_uid、expected_jumper_uid、physical_status、compliance_status。
5. 点击“点灯”。
6. 选择红闪/绿闪/蓝闪/关闭。
7. 调用点灯接口。
8. 成功后提示“点灯命令已下发”。
9. 点击“同步映射”调用同步接口。
10. 点击“查看链路”进入链路拓扑。

### 调用接口

```text
GET /api/patch-panels/{id}
GET /api/patch-panels/{id}/ports
POST /api/patch-panels/{id}/ports/{portId}/led
POST /api/relations/{id}/sync-to-dtu
GET /api/patch-panel-ports/{id}/events
GET /api/patch-panel-ports/{id}/alarms
```

### 颜色映射

颜色不允许写死在 DOM 中，必须通过状态映射函数：

```text
physical_status + compliance_status + relation_status -> color token
```

---

## 3.10 交换机端口流程

### 入口

```text
交换机管理 -> 点击交换机 -> 端口
路由：/switches/:id/ports
```

### 操作流程

1. 用户进入交换机列表。
2. 点击“SNMP 发现”。
3. 按钮 loading。
4. 后端采集 sysDescr、端口、ifIndex 等。
5. 成功后端口面板刷新。
6. 点击端口查看 ifName、ifOperStatus、MAC、VLAN、LLDP、绑定关系。
7. 点击“立即轮询”刷新端口状态。
8. 点击“VCT 检测”进入检测流程。

### 调用接口

```text
GET /api/switches
POST /api/switches/{id}/discover
POST /api/switches/{id}/poll
GET /api/switches/{id}/ports
GET /api/switches/{id}/mac-table
GET /api/switch-ports/{id}
POST /api/switch-ports/{id}/vct-test
```

---

## 3.11 端口关系管理流程

### 入口

```text
链路管理 -> 端口关系管理
路由：/relations
```

### 操作流程

1. 用户进入端口关系列表。
2. 按大楼、楼层、房间、信息点、配线架、交换机筛选。
3. 点击“新增关系”。
4. 选择信息点。
5. 选择配线架端口。
6. 选择交换机端口。
7. 可填写 expected_jumper_uid。
8. 保存。
9. 调用创建关系接口。
10. 成功后刷新关系表。
11. 点击“同步到 DTU”。
12. 调用同步接口。
13. 状态更新为同步中 / 已同步 / 同步失败。
14. 点击“查看链路”显示拓扑。

### 调用接口

```text
GET /api/relations
POST /api/relations
PUT /api/relations/{id}
DELETE /api/relations/{id}
POST /api/relations/{id}/recalculate
POST /api/relations/{id}/sync-to-dtu
GET /api/relations/{id}/topology
POST /api/imports/port-relations
```

---

## 3.12 告警中心流程

### 入口

```text
左侧菜单 -> 告警中心
路由：/alarms
```

### 操作流程

1. 用户进入告警中心。
2. 页面加载活动告警。
3. 用户按级别、类型、大楼、楼层、房间、机柜、状态筛选。
4. 点击告警行打开详情抽屉。
5. 查看告警对象、定位路径、处理建议。
6. 点击“定位现场”。
7. 根据信息跳转楼层地图、机柜视图、DTU 链路视图或 MAC 轨迹页。
8. 点击“确认”。
9. 调用确认接口。
10. 点击“忽略”或“恢复”处理告警。
11. WebSocket 收到新告警时弹出大图弹窗。

### 调用接口

```text
GET /api/alarms
GET /api/alarms/{id}
POST /api/alarms/{id}/ack
POST /api/alarms/{id}/ignore
POST /api/alarms/{id}/recover
GET /api/alarms/{id}/location
GET /api/alarms/{id}/suggestions
```

### 大图弹窗

```text
WebSocket event: ALARM_CREATED
```

弹窗必须包含：

```text
1. 告警级别。
2. 告警标题。
3. 位置路径。
4. 关联对象。
5. 查看详情按钮。
6. 定位现场按钮。
7. 确认按钮，严重告警必须人工确认。
```

---

## 3.13 全局搜索流程

### 入口

```text
顶部全局搜索框
```

### 操作流程

1. 用户输入信息点编号、姓名、电话、房间、MAC、IP、交换机端口、配线架端口。
2. 前端 debounce。
3. 调用搜索接口。
4. 结果按类型分组显示。
5. 用户点击结果。
6. 系统跳转对应页面并高亮对象。
7. 信息点结果跳楼层地图。
8. 交换机端口结果跳机柜或交换机端口页。
9. 告警结果跳告警详情。

### 调用接口

```text
GET /api/search?q=
```

### loading / error

```text
1. 搜索中显示 spinner。
2. 无结果显示空状态。
3. 搜索失败显示重试。
```

---

# 4. 第三步：先写测试

Codex 必须先写测试，再实现页面。

## 4.1 测试类型

```text
1. 复杂页面：Playwright E2E。
2. 单组件：Storybook interaction test。
3. 表单：必须覆盖校验失败和接口失败。
4. API client：单元测试或集成测试。
5. 状态颜色映射：单元测试。
```

## 4.2 Playwright E2E 测试清单

至少创建以下 E2E：

```text
e2e/login.spec.ts
e2e/building-flow.spec.ts
e2e/floor-room-flow.spec.ts
e2e/info-point-flow.spec.ts
e2e/floor-map-flow.spec.ts
e2e/cabinet-rack-flow.spec.ts
e2e/relation-flow.spec.ts
e2e/alarm-location-flow.spec.ts
e2e/global-search.spec.ts
```

### 4.2.1 登录测试

覆盖：

```text
1. 登录成功跳转 dashboard。
2. 密码错误提示。
3. 登录接口失败提示。
4. 登录中按钮 disabled。
5. 无权限显示 403 或空权限页。
```

### 4.2.2 大楼流程测试

覆盖：

```text
1. 进入大楼管理。
2. 新增大楼成功。
3. 大楼名称为空校验失败。
4. 图片上传失败。
5. 新增接口失败。
6. 无新增权限时按钮不可见或 disabled。
```

### 4.2.3 楼层房间流程测试

覆盖：

```text
1. 新增楼层。
2. 新增配线间。
3. 新增普通房间。
4. 配线间显示机柜入口。
5. 普通房间显示信息点入口。
6. 删除存在下级资源的房间失败。
```

### 4.2.4 信息点流程测试

覆盖：

```text
1. 信息点列表加载。
2. 新增信息点。
3. 必填项缺失。
4. MAC 格式错误。
5. IP 格式错误。
6. 接口失败保留表单。
7. 点击定位地图。
8. 二维码预览。
```

### 4.2.5 楼层地图测试

覆盖：

```text
1. 无地图时显示上传引导。
2. 上传地图成功。
3. 未定位信息点拖拽到地图。
4. 保存坐标成功。
5. 保存坐标失败可重试。
6. 告警点位闪烁。
7. 搜索命中点位自动高亮。
```

### 4.2.6 机柜视图测试

覆盖：

```text
1. 加载机柜列表。
2. 新增机柜。
3. 点击 U 位添加设备。
4. U 位冲突提示。
5. 拖拽设备到合法 U 位。
6. 拖拽到非法 U 位失败。
7. 点击设备打开详情。
```

### 4.2.7 端口关系测试

覆盖：

```text
1. 关系列表加载。
2. 新增关系。
3. 重复绑定失败。
4. 同步到 DTU 成功。
5. 同步到 DTU 失败。
6. 查看链路拓扑。
```

### 4.2.8 告警定位测试

覆盖：

```text
1. 告警列表加载。
2. 点击告警打开详情。
3. 信息点告警定位到楼层地图。
4. 配线架端口告警定位到机柜。
5. DTU 告警定位到 RS-485 链路。
6. 确认告警成功。
7. 确认告警失败。
8. WebSocket 新告警触发大图弹窗。
```

## 4.3 Storybook interaction test 清单

需要为以下组件写 Storybook：

```text
BuildingCard
FloorCard
RoomTypeTag
InfoPointTable
InfoPointForm
FloorMapCanvas
RackView
RackUnit
DeviceBlock
PatchPanelPortGrid
SwitchPortGrid
RelationStatusTag
AlarmPopup
AlarmDetailDrawer
GlobalSearchBox
ImportTaskResult
```

每个组件至少覆盖：

```text
1. 正常状态。
2. loading 状态。
3. empty 状态。
4. error 状态。
5. disabled 状态。
6. 权限不足状态。
7. 关键交互。
```

## 4.4 表单测试要求

以下表单必须测试校验失败和接口失败：

```text
登录表单
大楼表单
楼层表单
房间表单
机柜表单
设备表单
信息点表单
端口关系表单
MQTT 配置表单
SNMP 配置表单
告警规则表单
```

---

# 5. 第四步：测试确认后再实现页面

Codex 必须按以下顺序实现：

```text
1. 创建或补齐 API client。
2. 创建或补齐类型定义。
3. 创建状态颜色映射函数及测试。
4. 创建基础 layout。
5. 创建权限守卫。
6. 实现登录。
7. 实现大楼 / 楼层 / 房间 / 配线间。
8. 实现信息点管理。
9. 实现机柜视图。
10. 实现端口关系。
11. 实现告警中心。
12. 实现楼层电子地图。
13. 实现 DTU / 配线架 / 交换机端口图。
14. 实现 MAC / VCT / 报表 / 系统配置。
```

每完成一个模块必须运行对应测试。

---

# 6. 第五步：实现要求

## 6.1 API 接入要求

所有接口必须：

```text
1. 有统一 request client。
2. 有统一错误处理。
3. 有 token 注入。
4. 有 401 处理。
5. 有 403 处理。
6. 有 loading 状态。
7. 有成功提示。
8. 有失败提示。
9. 有 retry 策略。
```

## 6.2 状态颜色要求

必须定义统一状态颜色映射：

```text
NORMAL -> success
UNBOUND -> default
PLANNED -> warning
PANEL_DISCONNECTED -> danger
SWITCH_LINK_DOWN -> orange
PANEL_ILLEGAL_CONNECT -> danger
PANEL_ILLEGAL_DISCONNECT -> danger
SWITCH_ADMIN_DOWN -> warning
MAC_CHANGED -> purple
MAC_OVER_LIMIT -> purple
UNKNOWN -> info
CONFLICT -> danger
```

状态颜色必须从数据字段计算，不允许在页面中写死。

## 6.3 权限要求

所有页面必须支持：

```text
1. 菜单权限。
2. 页面访问权限。
3. 按钮权限。
4. 数据权限。
```

按钮权限示例：

```text
building:create
building:update
building:delete
info-point:import
info-point:update
cabinet:update
device:create
relation:sync
alarm:ack
vct:execute
system:config
```

## 6.4 Loading / Error / Empty 规范

每个页面必须有：

```text
1. loading：骨架屏或 spinner。
2. error：错误信息 + 重试按钮。
3. empty：空状态 + 可执行引导。
4. disabled：提交中或无权限禁用。
```

## 6.5 WebSocket 要求

用于接收：

```text
ALARM_CREATED
ALARM_RECOVERED
DEVICE_STATUS_CHANGED
PANEL_PORT_CHANGED
SWITCH_PORT_CHANGED
MAC_EVENT_CREATED
RELATION_STATUS_CHANGED
IMPORT_TASK_FINISHED
```

WebSocket 断开时：

```text
1. 显示连接状态。
2. 自动重连。
3. 重连失败显示提示。
4. 不影响基础页面 REST 查询。
```

---

# 7. 第六步：完成后输出说明

Codex 完成后必须输出《前端实现完成说明》，包含：

```text
1. 用户流程是否完整。
2. 哪些测试覆盖了操作逻辑。
3. 哪些接口已接入。
4. 哪些接口仍是 mock。
5. 哪些功能待后端联调。
6. 已实现的页面路由。
7. 已实现的组件。
8. 已实现的权限点。
9. 已实现的 loading / error / empty 状态。
10. 如何运行前端。
11. 如何运行测试。
12. 已知问题。
```

---

# 8. 页面路由建议

```text
/login
/dashboard
/workbench

/buildings
/buildings/:buildingId
/buildings/:buildingId/floors
/floors/:floorId/map
/rooms
/wiring-rooms
/wiring-rooms/:roomId/racks

/info-points
/info-points/import
/info-points/:id

/cabinets
/cabinets/:id/rack

/devices
/dtus
/dtus/:id
/dtus/:id/rs485-chain

/patch-panels
/patch-panels/:id
/patch-panels/:id/ports

/switches
/switches/:id
/switches/:id/ports
/switches/:id/mac-table

/relations
/relations/import
/topology
/topology/:relationId

/mac
/mac/events
/mac/trace/:mac

/vct
/alarms
/alarms/:id

/reports
/imports

/system/settings
/system/mqtt
/system/snmp
/system/mib-profiles
/system/users
/system/roles
/audit-logs
```

---

# 9. 建议组件结构

```text
src/
  api/
    auth.ts
    buildings.ts
    floors.ts
    rooms.ts
    infoPoints.ts
    cabinets.ts
    devices.ts
    dtus.ts
    patchPanels.ts
    switches.ts
    relations.ts
    alarms.ts
    imports.ts
    search.ts
    settings.ts
  components/
    layout/
    common/
    status/
    map/
    rack/
    ports/
    alarms/
    search/
    import/
  views/
    login/
    dashboard/
    buildings/
    floors/
    rooms/
    info-points/
    map/
    racks/
    dtus/
    patch-panels/
    switches/
    relations/
    topology/
    alarms/
    mac/
    vct/
    reports/
    system/
  stores/
    auth.ts
    permission.ts
    app.ts
    websocket.ts
  utils/
    request.ts
    statusColor.ts
    permissions.ts
    validators.ts
```

---

# 10. 竞品参考功能吸收

前端设计需要吸收附件中的以下能力：

```text
1. 登录后进入日常大屏，展示大厦基本信息、点位信息、告警信息。
2. 点击中心入口进入后台管理界面。
3. 大厦管理支持编辑编号、名称、层数、备注、建筑物图片。
4. 通过大厦、楼层、配线间筛选进入机柜视图。
5. 42U 机柜支持滚动查看。
6. 点击 U 位可添加交换机等设备，并填写设备编号、别名、IP、SNMP 版本、SNMP 团体字。
7. 设备支持拖拽调整 U 位。
8. 支持只显示有设备机架。
9. 支持导入静态链接。
10. 支持静态链接视图查看信息配线架至面板、交换机配线架至交换机端口链接。
11. 支持添加多台机柜并排展示。
12. 支持楼层电子地图导入。
13. 支持信息点拖拽到电子地图。
14. 支持按大厦、楼层、房间查询信息点。
15. 支持导入信息点姓名、部门、电话等。
16. 支持信息点二维码预览和批量下载。
17. 支持通过信息点编号、电话、姓名模糊查询。
18. 搜索命中后进入楼层电子地图并红光闪烁定位。
19. 告警发生时有显示效果并可点击查看。
20. 支持账户密码修改和帮助文档入口。
```

---

# 11. 最终验收标准

前端实现必须满足：

```text
1. 运维人员可以从零开始创建大楼、楼层、房间、配线间。
2. 运维人员可以在配线间创建机柜并添加 DTU、配线架、交换机。
3. 运维人员可以在普通房间创建和导入信息点。
4. 运维人员可以上传楼层电子地图并拖拽信息点定位。
5. 运维人员可以导入端口关系。
6. 运维人员可以查看信息点到配线架端口、交换机端口的链路。
7. 运维人员可以查看机柜、设备和端口状态。
8. 运维人员可以处理告警并一键定位现场。
9. 所有新增、编辑、删除、导入、同步、查询按钮都有真实行为。
10. 所有接口失败都有错误提示和重试方式。
11. 所有表单都有校验。
12. 所有复杂页面都有 E2E 测试。
13. 所有关键组件有 Storybook interaction test。
14. 所有状态颜色来自后端数据字段或统一状态映射函数。
15. 无权限用户不能看到或执行无权限操作。
```
