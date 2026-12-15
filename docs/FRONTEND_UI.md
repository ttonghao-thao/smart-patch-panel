# 前端 UI 设计与实施

## 五页原型与推广状态

| 里程碑 | 交付与验证 |
|---|---|
| 基线 | 运行改造前的 Git 版本。用同一隔离环境与数据采集设备、机柜、端口、楼栋和 DTU 监控五个页面的截图和布局数据 |
| 原型 | 五个页面共用 CSS 变量、Element Plus 主题和分栏。历史原型已完成隔离验证，云端仍需核对 1920×1080、1440×900、1366×768 下的布局、角色和实时更新 |
| 推广 | 云端原型确认后，将规范应用到 CAD 导入、设备型号编辑及其余业务页面 |

推广顺序及当前状态见 [UI-01 / UI-02](TASK_BOARD.md#platform)。原型实施依据为[补充实施约束](https://chatgpt.com/s/t_6b0bfcc6c4e8819187cc83a4ecdf8f56)及[技术架构补充](https://chatgpt.com/s/t_6b0bff883d80819187f8c6d6f3c8c12d)。

## 参考与取舍

- 全局视觉取紧凑导航、低对比度分隔和清晰的状态层次，参考厂商的 Devices 截图。[UniFi Switch 8 Datasheet，第 3 页](https://dl.ui.com/datasheets/unifi/UniFi_Switch_8_DS.pdf#page=3)
- 机柜和布线场景采用资源、正视图和属性联动，参考按资源定位的机柜与布线视图。[NetBox Visual Explorer](https://netboxlabs.com/docs/visual-explorer/)
- 机柜立面使用参数化 SVG 柜体和独立的设备、端口、链路图层。尺寸、示例截图和验收步骤见[机柜可视化方案](rack-visualization-redesign.md#实施与验收记录)。
- 工程上把主题集中在样式入口，业务页复用 Element Plus 和现有 API。[vue-element-plus-admin 源码目录](https://github.com/kailong321200875/vue-element-plus-admin)
- 空间工作台将图纸工具放在画布相邻区域，支持折叠资源面板释放画布空间。[AutoCAD Web 界面说明](https://help.autodesk.com/view/ACADWEB/ENU/?caas=caas%2Fsfdcarticles%2Fsfdcarticles%2FIs-it-possible-to-customize-the-AutoCAD-Web-App-interface.html)

取舍依次考虑业务正确性、操作效率、空间利用率、视觉效果。组件命名、信息层级、配色和图形采用本项目自身的设计。

## 设计约定

- 主题使用本地系统字体、冷灰底色、白色面板和蓝色操作强调色。顶部栏 48px，导航展开 208px、折叠 56px，桌面页距 16px。正文 13–14px、辅助文字 12px、页面标题 20px、分区标题 14–16px。
- 筛选靠近数据，新增入口置于工具栏右侧。使用可见的选中、焦点、禁用和加载状态。普通表格行高 36–40px，常规控件 32px，紧凑控件 28px。窄屏下允许工具栏换行，长表格和画布在自己的容器内滚动。
- 工作台由资源导航、主画布及详情组织。保留各业务页面的工具和对象操作。折叠、拖动与键盘调宽、恢复布局及画布全屏应保持对象选择和组件状态。分栏宽度和显示偏好按页面在当前浏览器保存。
- 设备在线、端口物理状态、规划核验、告警、命令和 UI 选中各自使用业务字段及文本。规划核验的通过、错误、未知、核验中、空闲分别用绿、红、琥珀、蓝、灰。设备图使用现有型号、U 位、端口及 Overlay 尺寸计算。
- 通用控件以现有 Element Plus 为基础。工作台使用 Vue、CSS Grid 与 Flexbox，设备面板和链路复用已有 SVG 组件。ECharts 的图例、轴文字和指标配色读取同一份主题变量，楼层空间与 3D 继续使用已有渲染入口。
- 开发环境的 UI Gallery 用于检视主题与组件状态。隔离数据和浏览器测试仅用于验证 UI 与本地接口，真实设备和部署验收见[任务板](TASK_BOARD.md#blocked)。

## 浏览器验证

按[云端容器部署](DEPLOYMENT.md)启动后，从有访问权限的云端验证环境连接部署地址。准备管理账号、装有设备的机柜、带端口的已上架配线架、带平面图和标记的楼层，以及 DTU 指标记录。命令从验收机的仓库 `frontend` 目录运行。

```sh
npm ci
npx playwright install chromium
UI_E2E_PRODUCTION=1 npm run test:ui
```

通过环境变量设置云端 `UI_E2E_URL`、`UI_E2E_PASSWORD` 和可选的 `UI_E2E_USER`。测试从 API 读取资源，也可用 `UI_E2E_RACK_ID`、`UI_E2E_FLOOR_ID`、`UI_E2E_PANEL_ID` 指定评审记录。前后对比使用同一组数据、浏览器版本、分辨率和字体。

同一环境中的截图基线保存在 `build/ui-snapshots`。加入截图比对时执行以下命令。

```sh
UI_E2E_PRODUCTION=1 UI_VISUAL=1 npm run test:ui -- --update-snapshots
UI_E2E_PRODUCTION=1 UI_VISUAL=1 npm run test:ui
```

`/dev/ui-gallery` 由 Vite 开发环境注册。生产构建验证应检查路由和 Gallery 页面模块均已从产物移除。

## 机柜和设备样张

设备布局与显示机柜共用 RackCanvas。安装面、U 位、正背面、端口热区及规划线坐标见 [二维机柜规范](rack-visualization-redesign.md#安装面与坐标)。宽度专项及完整浏览器矩阵见 [样张宽度验证](changes/2026-12-10-rack-panel-width.md#验证)；当前风险由 [RACK-03](TASK_BOARD.md#assets) 跟踪。

## 设备管理运行状态

端口管理通过配线架查看 DTU 归属，不单列控制器。设备管理和端口管理的“其他设备”均排除 DTU、配线架和交换机，类型名称取基础资料。设备管理的离线删除操作需要二次确认，删除 DTU 的提醒包含筛选隐藏的配线架。失败时保留当前行并提示原因。

设备管理页打开后，每 10 秒按已应用的筛选条件查询设备概览。上一轮请求仍在处理时跳过本次轮询。点击“刷新”立即发起新查询，设备概览返回后更新在线、离线及筛选结果。离开页面后停止轮询。DTU 与配线架状态以服务端记录为准。[设备刷新验证](changes/2026-11-30-device-runtime-refresh.md)

## 综合运营大屏

工作台菜单按综合运营大屏、DTU 监控大屏排列。登录默认仍进入 /screen。机柜和端口概览用独立的直连状态，不以空闲或 RFID 匹配代替。

`/screen` 默认浅色，按浏览器和账号保存深浅主题。图纸背景独立，保留六项全局指标。三栏保留楼栋与容量、楼宇数字孪生、活跃告警与最新事件。已登记资产在空间未建档时仍可查看。楼层和机柜操作沿用现有工作台，告警定位以明确的资产关联为据。[专项设计](https://chatgpt.com/s/t_6b0c490a37cc8191b9bcbaf4f757e1ba) · [容器浏览器验收](regression/operations-screen-digital-twin.md)

## 系统配置与基础资料

基础资料提供设备类型、品牌、端口类型、信息点类型和房间类型。系统配置包含 MQTT、DTU 参数、邮件、通知记录、控制测试和测试指令。DTU 参数可从可刷新链接打开任务详情，历史和设备状态读取持久化数据。运维账号可进入控制测试和测试指令记录。旧页面链接保留重定向。

## SPP 运维

沿用「运维闭环 → SPP 运维」的四个入口。四页采用全宽列表、同侧操作栏、可独立滚动的表格和任务详情抽屉。交换机默认显示配置端口，扫描默认显示任务，MAC 监控默认显示事件，VCT 默认显示全网历史。设备选择器按名称、编码或 IP 服务端搜索与翻页。辅助列可从列设置恢复，列顺序、可见性和宽度按账号及表格保存在当前浏览器。

只有业务操作按钮触发采集、扫描、分析或检测。刷新按已应用筛选读取数据，表格页大小不影响后端统计。数字 0 只用于有值的统计；无数据用破折号。未采集、历史、失败、未知分别显示；详情中可查看原始时间并复制。无时区时间按服务端运行时区展示，带偏移时间转为 Asia/Shanghai。三种分辨率的验收入口与数据要求见 [SPP 运维回归](regression/spp-network-operations.md)。

## 网络拓扑

SPP 运维首个页签为网络拓扑。复用 WorkbenchLayout，左侧按范围过滤，中间自上而下的 SVG 画布按资产身份合并，右侧选择逐端口路径。单击节点展开，搜索自动展开，支持拖动、缩放、小地图、全屏和 SVG/PNG 导出。管理视图与业务分离。刷新默认 30 秒，可选手动、10、30、60、120 秒。接口失败保留上次快照并提示。详情的机柜、楼层、MAC、诊断、端口、VCT 和告警跳转使用已有实体 ID 或 MAC。
