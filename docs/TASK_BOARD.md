# 项目任务台账

## 恢复检查点

- CAD-18 · 2026-12-27 · fix/spp-v3，V40。[选择性入账](changes/2026-12-27-cad18.md) M1–M5 本地完成。后端 782、前端 214 与构建、转换器 47、Chromium 96、WebKit 36 通过。真实 DXF 验证 F1 转 F2、只发图、手工补录及部分入账。部署后核对现场 51 点旧任务。

- CAD-17 · 2026-12-27 · fix/spp-v3，V40。复核入口置灰及移除 CAD 页园区光缆快捷入口已完成。前端 214 项、生产构建、受控接口 Chromium 三视口 CAD/GIS 87 项通过。部署后复查历史失败和已取消任务。

- GIS-02 · 2026-12-27 · fix/spp-v3，V40。[菜单与删除](changes/2026-12-27-gis02.md) M1–M3 本地完成。后端 779、前端 214、生产构建、浏览器 84 项通过。部署后核对已发布资产及审计。

- GIS-01 · 2026-12-27 · fix/spp-v3，V39。[实施与验收](changes/2026-12-27-gis01.md) M1–M4 本地完成。后端 778、前端 214 与构建、转换器 47、浏览器 75+6 项通过。真实 DWG 联调与发布回读、只读权限、换图保护及恢复通过。部署须重建转换器，待 Linux 容器及现场接续核验。

- CAD-16 · 2026-12-27 · fix/spp-v3，V38。[图纸比例](changes/2026-12-27-cad16.md) M1–M3 本地完成，后端 775 项、前端 211 项、转换器 45 项、浏览器 75 + 9 项通过。目标部署后按已知尺寸核对。

- CAD-15 · 2026-12-27 · fix/spp-v3，V37。[逐层入账](changes/2026-12-27-cad15.md) M1–M4 本地通过。后端 770、前端 208 和构建、转换器 45、Chromium 66、WebKit 15。五层解析成果逐层抽样回放通过。待部署后核对密集图纸和双菜单回读。

- CAD-14 · 2026-12-27 · fix/spp-v3，V37。房间分配遇楼层冲突时可在清单编辑楼层或确认后重新预览。前端 208 项和构建通过，Chromium 三视口 57 项、WebKit 分配专项 6 项通过。待部署后以实际图纸核对目标楼层与保存回读。

- AUTH-02 · fix/spp-v3，V37。[M1–M3 权限复核](changes/2026-12-27-menu-audit.md)本地完成。后端 764、前端 201 和构建通过，权限专项三视口 18 项通过，真实账号验证 72 次页面访问和 1104 次拒绝。CI 由用户离线确认，目标环境待验。

- CAD-13 · [运维复核](changes/2026-12-26-cad13.md) M5–M7 · fix/spp-v3，V37。真实 DXF 浏览器上传、提前确认、5 层发布及首层同源更新完成。后端 767、前端 208、转换器 45、CAD 三视口 54 项通过。相关浏览器 85 项通过、5 项条件跳过。待目标环境、资源限制和独立盲测。

- AUTH-01 · fix/spp-v3，V37。[M1–M3 账号与菜单授权](changes/2026-12-26-account-access.md)本地完成。后端 129 类 758 项、前端 193 项与构建、三视口权限测试及真实账号联调通过。升级前重点审核旧运维员权限，CI 用户离线确认。

- POINT-UI-01 · 信息点管理工具栏合并，本地完成。仅前端，191 项测试通过。Chromium 使用受控接口验证默认列表，1280、1366、1440、1896px 均为单行，1024、768、390px 换行且工具栏无横向溢出。部署后复核现场布局。

- CAD-12 · [房名定位及复核](changes/2026-12-26-cad12.md) M0–M5 · fix/spp-v3，V36。实图同编号 553 个，522 有符号，418 预填，142 可批量复核。后续用独立标注核验误配与漏检，重点检查走廊、多口和仅文字点。

- SEARCH-01 · 2026-12-26 · fix/spp-v3，V36 无迁移。[M0～M3 顶部搜索与拓扑定位](changes/2026-12-26-global-search.md)本地完成。后端 128 类 752 项，前端 191 项及构建、三视口定向测试和四视口真实 API 联调通过。现场复验检索规模、角色与实际关联路径，CI 用户离线确认。

- CAD-11 · 2026-12-26 · fix/spp-v3，V36。[M0–M3 与实图对照](changes/2026-12-26-cad11.md)本地联调完成，后端 751、前端 190、转换器 40、CAD 浏览器 39 项通过。大屏需独立空库及专用数据，分项复测通过。保留 CAD-03、CAD-04 现场验收。

- RACK-10 · 2026-12-26 · fix/spp-v3。机柜工具栏合并为一行，DTU 定位移至详情。前端 189 项、生产构建、三视口机柜回归 60 项和 60 秒实时更新回归通过。仅前端，无迁移。现场按[机柜回归](regression/rack-and-port-link.md#rack-10-机柜工具栏)复验，CI 用户离线确认。

- MQTT-PORT-02 / SSE-01 · 2026-12-25 · fix/spp-v3 本地修复和回归完成，无迁移。[现场回放与断连验收](changes/2026-12-25-u2-sse.md)。后端 128 类 744 项全通过，前端 189 项和构建、转换器 35 项通过。部署后核对 U2 多轮上报、机柜及端口概览断连日志，CI 用户离线确认。

- CAD-10 · 2026-12-25 · 已快进合入 `fix/spp-v3` 并推送，开发分支 `feat/cad-batch-review` 基于 `f4dfd46`。按 [ADR-037](decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md)完成复核批量操作与分级确认，无迁移，详见[变更记录](changes/2026-12-25-cad-batch-review.md)。本地临时 PostgreSQL 启用全部集成用例，后端 127 类、740 项零失败、零错误、零跳过，基线由 734 提高到 740；前端 189 项、构建和 CAD 浏览器三视口 33 项通过；转换器 35 项通过。真实图纸上的图层同义词、图框偏移配准和“建议确认”待部署后核对。推送 `fix/spp-v3` 不触发 CI，需对 `main` 开 PR 后由用户离线确认。

- MQTT-V3 · 2026-12-24 · 分支 `fix/spp-v3`，基于 `fix/cad-recognition-audit` @ `c0601a3`，已推送。按 [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) 和[适配方案](SPP-mqtt-v3-design.md)完成 v3 适配（MQTT-V3-01～07），无迁移，详见[变更记录](changes/2026-12-24-mqtt-v3.md)。独立空库启用全部集成用例，后端 127 类、734 项零失败、零错误、零跳过，基线由 684 提高到 734；前端 185 项和构建通过；协议源与副本一致。本机无 Redis 和 Docker，浏览器冒烟未验证。现场待验：v3 固件注册、状态、READ_PANEL_STATUS 回包、1011、非法拔出与告警恢复、OTA。六项待设备方或用户确认，见变更记录末节。CI 用户离线确认。

- MQTT-PORT-01 · 2026-12-23 · fix/cad-recognition-audit。[端口快照隔离](changes/2026-12-23-port-snapshot.md)覆盖 3.5、3.6（v3 章节号）。部署后核对 3 号架 7 口、5 号架 13 口及相邻口，确认读卡异常不误报拔出。其中 `ILLEGAL + 空 UID` 的口径已由 MQTT-V3 按 v3 改为可信空采样。CI 用户离线确认。

- CI-01 · 2026-12-22 · [大屏基线隔离](changes/2026-12-22-screen-ci.md)已实施，按推送 SHA 核对五项作业和三组截图。

- RACK-09 · 2026-12-22 · fix/cad-recognition-audit。链路台账增加管理 / 操作列，复用机柜快照。前端 185 项、构建、三视口台账和诊断 9 项通过，现场 SNMP 待核，CI 用户离线确认。

- PORT-02 · 2026-12-22 · fix/cad-recognition-audit。[交换机端口详情](changes/2026-12-22-switch-port-details.md)前端本地通过。无迁移和接口变更。现场核对 SNMP、配线架读数及跨页定位，CI 用户离线确认。

- RACK-08 · 2026-12-22 · fix/cad-recognition-audit。[电子配线架五色](changes/2026-12-22-rfid.md)本地完成。V35 无迁移，MQTT 不变。后端 674、前端 181、三视口 63 项和独立 60 秒增量通过。现场插拔与灯色待核，CI 用户离线确认。

- RACK-07 · 2026-12-22 · fix/cad-recognition-audit。机柜链路诊断抽屉已分为概览、规划路径、四页签及固定操作栏。仅前端，无迁移或协议变化。前端 181 项、构建、三视口机柜与统一诊断 60 项及独立 60 秒增量回归通过。待现场核对实际插拔、单端采样和 3.8 回包。CI 用户离线确认。

- RACK-06 · 2026-12-22 · fix/cad-recognition-audit。单柜自动适配、多柜只读概览、按配线架复核与型号图片拉伸。无迁移。后端 673、前端 181、三视口 54 通过。待实机核对未选项保留与 3.8 回包，CI 用户离线确认。
- RACK-05 · 2026-12-21 · [三视图、九张截图和两段视频](changes/2026-12-21-rack-ui.md) · fix/cad-recognition-audit，V35 无迁移。后端 672、前端 181、机柜三视口 51、关联 15 及独立 60 秒增量测试通过。用户离线核对 CI。待授权环境检查真实插拔、硬件采样及 3.8 回包。

- RACK-04 · 2026-12-21 · [底部台账、增量观测和实时下发](changes/2026-12-21-rack-live.md) · V35，本地隔离验证。交付 fix/cad-recognition-audit，用户离线核对 CI。下一步在获授权的测试 DTU 上核对采样、插拔及写后响应。采集判定按 v3 3.5 不变。

- RACK-03 · 2026-12-21 · 已修复样张加载期间端口及灯位坐标被截断。[复现与验证](changes/2026-12-12-device-panel-port-editor.md#加载期间坐标截断)。待部署后核对现场原图及历史已保存坐标。

- MR-04 · [多柜详情与跨柜分道](changes/2026-12-21-multi-rack-routing.md) · 前端 178 项、构建、三视口 31 项通过，基准截图按分辨率跳过 2 项。无迁移。交付分支 fix/cad-recognition-audit，CI 由用户离线确认。

- MIB-02 / MR-03 · [标准 MIB T01–T15 与机柜复审](changes/2026-12-21-mib-rack-audit.md) · V34 无迁移。后端 663、前端 176、浏览器 27 项及三视口 MIB 联调通过，旧基准截图 3 项条件跳过。分支 fix/cad-recognition-audit，用户离线确认 CI。下一步核对生产等效副本、真实交换机及跨柜级联和 RFID 回包，未部署。

- MIB-01 · [标准 MIB 增强](changes/2026-12-21-mib.md) · V34 · A–D 本地完成。后端 658、前端 174 项、三视口通过。下一步按记录核对生产副本和 H3C、Huawei、Cisco 实机。交付分支 fix/cad-recognition-audit，CI 由用户离线确认，未部署。

- MR-01 · [多机柜协同](changes/2026-12-20-multi-rack.md) M5 · 2026-12-21 本地实现及隔离验收完成。V32–V33，后端 649 项、前端 172 项、Playwright 42 项通过。交付分支为 fix/cad-recognition-audit，CI 由用户离线确认。下一步按明细完成生产等效副本、目标环境及真实设备验收，MR-02 独立待办。

- DEP-05 · 2026-12-20 · [独立 MQTT Broker](changes/2026-12-20-mqtt-independent.md) 已拆分。旧部署按[迁移步骤](DEPLOYMENT.md#broker)保留数据和设备入口，待现场验证 DTU 上报与响应。

- DEP-04 · 2026-12-20 · [基础镜像预装和按需构建](DEPLOYMENT.md#local-images)在隔离 ARM64 Linux 验证通过。已补齐[完全分步操作](DEPLOYMENT.md#step-by-step)，按 DEP-05 区分 SPP 五服务与独立 Broker。日常使用 `./scripts/build-and-redeploy.sh --local --no-cache --skip-cad`，CAD 变化时去掉 --skip-cad。

- DEP-03 · 2026-12-20 · [Windows 10 与 ARM 服务器方案](changes/2026-12-20-platform-deployment-plan.md)中 Linux 双架构共用 Temurin 17 Noble。ARM64 隔离源码及离线部署通过，amd64 运行层模拟验证通过。原生 x86 及目标机待验，P01 仍暂缓。

- CAD-09 · 2026-12-20 · [候选删除](changes/2026-12-20-cad-candidate-deletion.md)本地通过，沿用 V31。部署后验证正式资产不变、关联重审和重识别差异。
- CAD-08 · [空间优化方案](changes/2026-12-19-cad-spatial-plan.md)仅设计，明确暂缓。CAD-03 仍需二层真值、房间边界及符号编号标注。[CAD 任务](#cad)
- 当前工作区以 Git 为准。生产提交、镜像、Flyway 和配置待 [DEP-01](#platform) 现场确认。远端 CI 由用户离线复核。[专题入口](#topics) · [近期任务记录](#近期任务记录)

## 近期任务记录

- MR-02 · P1 交换机互联规划独立待办。独立建模、全局端口互斥、无虚构配线架或 RFID 副作用。

- DTU-35 · 2026-12-19 · [级联位置按设备上报展示](changes/2026-12-19-status-position.md)。沿用 V31。部署后等待新 Panel STATUS，复核 dtu_001 级联位置 3、5、非阻断提示与真实通信状态。v3 中 REGISTER 的 position 为列表顺序、Panel STATUS 默认等于 address，平台维持较新样本覆盖、不换算。

- ASSET-05 · 2026-12-19 · 基础资料移除设备分类和用途显示颜色入口，保留历史值。前端单测 172 项、三种视口下的隔离浏览器测试 6 项和构建通过，待部署复核。

- DTU-34 · 2026-12-19 · [全链路离线与首段排查](changes/2026-12-19-first-hop-diagnosis.md)本地验证通过。沿用 V31，待现场核对真实 RS-485 状态、首段故障及分步恢复。

- DTU-33 · 2026-12-19 · [级联中断告警定位](changes/2026-12-19-cascade-interruption.md)本地验证通过。沿用 V31，待现场复核位置 2 断链、下游影响及分步恢复。

- DTU-32 · 2026-12-19 · V31 [按物理位置核对级联](changes/2026-12-19-position-inventory.md)本地验证通过。部署后用注册位置 1、2 和地址 3、5 复核顺序、旧告警恢复及实际断链。

- DTU-31 · 2026-12-19 · [物理顺序只读及设备位置展示](changes/2026-12-19-panel-position.md)本地实施。沿用 V30，现场用 DTU 发现获取新注册并核对真实级联顺序。

- DTU-30 · 2026-12-19 · V30 [非连续地址与运行缺报](changes/2026-12-19-sparse-addresses.md)本地验证通过。现场复核 3、5 双向离线和恢复，地址提示已由 DTU-32 取消。

- DTU-29 · 2026-12-19 · V29 [多 DTU 单管理口级联](changes/2026-12-19-dtu-overview.md)本地实施。部署前核对固件编号、地址和历史归属，现场复核断线重连与级联告警。

- DTU-28 · 2026-12-19 · [运行缺报、告警和删除](changes/2026-12-19-runtime-offline.md)本地实施，V28。现场待核实 DTU 汇总和逐台成功轮询时钟、告警恢复及删除影响。

- DTU-27 · 2026-12-19 · V27 [注册缺报告警](changes/2026-12-19-register-gaps.md)已实施。本地后端 598、前端 172、浏览器 3 项通过，隔离 Broker 验证告警与恢复。待现场固件核对。自本次起由用户离线确认 GitHub CI。

- DTU-26 · 2026-12-19 · V26 [级联监控](changes/2026-12-19-cascade.md)已实施，按交付 SHA 核验五项 CI。现场需复核实际地址上报、断线重连和告警恢复。

- BASIC-25 · 2026-12-18 · [菜单与历史用途清理](changes/2026-12-18-basic-navigation.md)已实施。按推送 SHA 核对 CI，现场升级后核对残留用途引用。

- ICON-01 / ACCESS-05 · 2026-12-18 · [执行记录](changes/2026-12-18-icons.md) · T6 本地完成。V24 已验证，后端 588/588、前端 172/172、浏览器回归 10/10 及隔离联调通过。交付按本提交对应 push 的五项 Actions 结果核对，不含生产发布。

- ACCESS-05 · 2026-12-17 · 已核对信息点用途、设备类型、接入登记和采集证据。后续实施见 ICON-01。

- VCT-02 · 2026-12-17 · [H3C 接口视图与 Trap 拒收诊断](changes/2026-12-17-h3c-vct.md)已实施，按交付 SHA 核对五项 CI。现场需分别验证两台交换机的接口提示符与 Trap 实际源地址。

- LOG-01 · 2026-12-17 · [SPP 失败日志与现场取证](changes/2026-12-17-failure-logs.md)已实施。按交付 SHA 核对五项 CI，升级后用隔离交换机核对 Trap、VCT 和日志容量。

- ACCESS-01～04 · 2026-12-17 · V23 [本地实施与验证](changes/2026-12-17-access.md)。按交付 SHA 核对五项 CI，现场需核对逐台采集和多级归属。

- PORT-01 · 2026-12-16 · [交换机实例用途与 SNMP 提示](changes/2026-12-16-switch-port-purpose.md) V22 本地通过，按交付 SHA 核对五项 CI。现场升级后仅核实目标实例端口。

- LINK-03 · 2026-12-16 · [直连预检与错误反馈](changes/2026-12-16-direct-precheck.md)本地通过，与 NET-01 同分支交付。按交付 SHA 核对五项 CI，现场按 PORT-01 对目标实例单独确认用途并复测。

- NET-01 · 2026-12-15 · `fix/cad-recognition-audit` · [网络拓扑](changes/2026-12-15-topology.md)本地验证通过，数据库仍为 V21。待交付 SHA 五项 CI 与现场 LLDP、CAPWAP、管理链路核验。

- LINK-02 · 2026-12-15 · `fix/cad-recognition-audit` · V21 直连与静态导入、SSH/Telnet、Trap 简化及大屏排序已实施。按[验证与现场步骤](changes/2026-12-15-direct-cli.md)核对交付 SHA 五项 CI。部署前备份，实机和生产验收待补。

- SPP-02 · 2026-12-14 · SW1 探测主机指纹时 TCP 连接被拒绝，用户确认管理地址为 `192.168.98.240`。SW2 的只读 SSH 测试阶段仍待取证。V20 统一交换机运维失败反馈，现场部署后核对 SW1 的监听及管理网策略，再复测两台交换机。[取证与本地验证](changes/2026-12-14-vct-ssh-diagnostics.md)

- CI-01 · 2026-12-14 · `fix/cad-recognition-audit` 已启用全部 PostgreSQL 测试和 Surefire 报告检查。本地 550 项通过。按[修复记录](changes/2026-12-13-ci.md)和交付 SHA 核对五项远端作业及后端零跳过。

- LINK-01 · 2026-12-13 · `fix/cad-recognition-audit` · T01–T04 本地通过，目标部署与实机待验。升级前核对 V19 和采集开关，按[协同运维记录](changes/2026-12-13-link-health.md)复验现场触发与恢复。

- ASSET-04 · 2026-12-13 · 分支 `fix/cad-recognition-audit`。本地验证通过。部署后核对 V18、历史事件可追溯性和离线归属。[进度和恢复步骤](changes/2026-12-13-asset-ownership.md)

- SPP-TRAP · 2026-12-13 · 基于 `fix/cad-recognition-audit` 的 `ff678e2`，已完成接收与明细、配置和部署手册，本地验证通过。恢复时核对 V16–V17、管理网 UDP 来源、数据库容量和实机复查。[实施与验证](changes/2026-12-13-trap.md) · [配置](CONFIGURATION.md)

- SCREEN-01 · 2026-12-12 · 基于 `12876ea` 完成双主题与楼层图纸适配。[本地回归](regression/operations-screen-digital-twin.md#图纸专项) 后仍需目标云端实图和长时间值守验证。

- MON-01 · 2026-12-13 · 基于 `12876ea` 的设备监控与主动运维。[阶段记录](#mon-01)和[验收范围](regression/spp-network-operations.md#monitor-evidence)。本地通过，现场阻塞，未准入。恢复时先核对工作区和后续 SPP-TRAP 迁移，再补真实设备及云端验证。
- RACK-10 本地完成。按[机柜管理](FRONTEND_UI.md#机柜管理)核对单行工具栏、域筛选与详情定位。
- RACK-09 本地完成。按[链路台账端口状态](FRONTEND_UI.md#链路台账端口状态rack-09)核对现场采集时间和状态组合。
- RACK-08 本地完成。按[回归清单](regression/rack-and-port-link.md#rack-08-电子配线架五色)验收真机。
- RACK-07 本地完成。按[链路详情与诊断](FRONTEND_UI.md#链路详情与诊断rack-07)与[回归清单](regression/rack-and-port-link.md#rack-07-链路详情与诊断)复核现场。
- RACK-06 本地完成。按[复核接口](INTERFACES.md)与[机柜回归](regression/rack-and-port-link.md)检查跨柜采样、选择范围及设备响应。
- RACK-05 本地验收完成。按[机柜回归](regression/rack-and-port-link.md)复核现场。
- RACK-04 已完成本地实现。现场验收按[专项清单](changes/2026-12-21-rack-live.md)执行。
- RACK-03 本地候选已完成 1U/2U/4U 样张优化、内置端口校准与连续补录。隔离 PostgreSQL 和 WebKit 复验已覆盖保存、上架及实际显示比例。7 张内置 1U 样张已统一至 3200 × 300，校准与机柜显示通过本地专项验证。 [型号样张验收](changes/2026-12-12-device-panel-port-editor.md#本地验证) · [1U 素材优化](changes/2026-12-12-device-panel-port-editor.md#内置-1u-样张清晰度)
- RACK-03 的 2U 交换机正背面已统一至 3200 × 600，默认背面和 52 个端口的校准通过本地专项验证。 [2U 素材优化](changes/2026-12-12-device-panel-port-editor.md#内置-2u-样张清晰度)
- RACK-03 的 S5755E、S5735R 自定义正面样张已在本地按 1U、2U 规格处理。 [自定义素材](changes/2026-12-12-device-panel-port-editor.md#自定义交换机正面样张)
- RACK-03 的五种默认型号已映射至十张 `default-*` 正背面。隔离环境验证 V10→V11 及 OPERATOR 三种 U 高的正背面上传尺寸。 [默认样张映射](changes/2026-12-12-device-panel-port-editor.md#默认样张映射)
- DOC-02 已完成基线、专题、台账及恢复验证，随治理记录所在提交交接。 [检查记录](changes/2026-12-12-document-governance.md)

## 状态口径

| 状态 | 判定 |
|---|---|
| 待确认 | 原始范围、授权或历史证据尚需判定 |
| 待实施 | 范围已明确，尚未开始实施或补测 |
| 实施中 | 正在按任务推进 |
| 阻塞 | 缺必要环境、输入、前置任务或授权，禁止据此宣告验收 |
| 编码完成 | 实现已交付到代码，规定验证仍有失败或未完成 |
| 验证通过 | 已注明范围的验证通过，剩余现场或上线门槛见同一行 |
| 验收完成 | 规定环境、数据及责任方的验收证据都已归档 |
| 延期 | 有明确暂停决定，保留恢复条件 |
| 取消 | 有明确撤销决定，保留来源和依据 |

下面按项目执行单元计数。CAD 原报告的 280 项逐条证据通过行内原编号链接追溯，独立于本表计数。P0 为发布/验收门槛，P1 为当前质量与运行工作，P2 为后续能力或范围核查。编号分配后保持稳定。

<a id="blocked"></a>
<a id="cad"></a>
## CAD

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| GIS-01 园区总图 | 本地完成 · 待部署 | [方案](GIS-01.md) | [实施与验收](changes/2026-12-27-gis01.md) | 实际管线与端接、目标镜像及资源限制待核对 |
| CAD-01 重识别差异与坐标 | 待实施 · P0 · CAD-03 标注 | D02/D03，跨版本保留人工复核和正式资产位置 | V3 人工保护、房间孔洞投影、图框/楼层采纳及事务复验。 [第二轮整改](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 补跨文件稳定匹配、资产/管线差异及未检出旧图框的显式处理；用多图改版验证候选 ID、历史坐标、主辅图切换和正式发布。 |
| CAD-02 跨图识别与版本化契约 | 待实施 · P1 · CAD-01 | D09/D11，按原设计核对跨图模板、融合和完整请求契约 | 已有选区提取、CAD 尺寸证据、嵌套验证及队列选项快照。 [约束与缺口](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 先按原矩阵拆分实现和实图验收项。覆盖跨图批量、设计院/工程作用域、立面 U 位、跨层连接、复杂图元和 REST 配置版本，明确失败反馈与回滚。 |
| CAD-03 真实图纸质量与指标 | 阻塞 · P0 · 标注集、原设计与 E01–E13 | D07/D12 和 F113，冻结质量分母及分楼层/专业标注 | 首轮结论和 280 项矩阵已入库，第二轮保留来源证据并验证编号冲突。 [原矩阵](archive/reference/2026-12-01-cad-v2-independent-acceptance.md#9-需求追溯矩阵) · [实图对照](changes/2026-12-01-cad-v2-remediation.md#同一原图的实际候选对照) | [同图复测与开源对照](changes/2026-12-19-cad-open-source-evaluation.md)后，二层应检数、低置信文字和归属/线路仍待验。取得独立标注和原脚本后重跑，按原阈值报告精确率、召回率、F1、归属与解析覆盖率。候选数不能替代准确率。 |
| CAD-04 目标 Linux 资源与执行恢复 | 阻塞 · P0 · DEP-01 目标机及真 cgroup | D01/D10，冷构建与 4 CPU/8 GiB 实际限制 | Python 健康探针已替换旧命令，隔离运行验证单槽、取消及 CAD/Backend 重启。 [执行证据](changes/2026-12-01-cad-v2-remediation.md#linux-资源证据与外部阻塞) | 受控环境的 `CgroupDriver=none`。用独立 cgroup 跑冷构建、四格式、并行负载、OOM/重启和临时文件清理。 [部署命令](DEPLOYMENT.md#cad-v2-升级) |
| CAD-05 正式发布、退役与回滚 | 阻塞 · P0 · CAD-01、CAD-03、CAD-04、LINK-01、旧发布备份 | D08/T27，当前源码维持单引擎，生产切换须通过质量和回滚验收 | V1 可由历史提交离线对照，隔离库已验证部分发布和备份恢复。 [生产切换条件](changes/2026-12-01-cad-v2-remediation.md#生产切换待完成项) | 取得旧镜像、同点数据库和上传目录，在目标隔离环境验证正式规划 Link、真实 MQTT/SNMP 并行、恢复及业务对账，再提交准入结论。 |
| CAD-06 几何、模板、拓扑及队列整改 | 验证通过 · P1 · CAD-03、CAD-04、CAD-05 | D04/D05/D06/D13，拒绝非法边界、防误用缩放、保留真实连通、保证队列原子性 | 已有孔洞、模板尺寸、T 接入与选区裁剪、真实 PostgreSQL 入队及事务回归。 [整改与复验](changes/2026-12-01-cad-v2-remediation.md#原缺陷与复验) | 跨单位历史模板、复杂参照、跨专业/层线路与正式发布仍依赖真实样本。按回归验明失败不会写入正式对象。 |
| CAD-07 B 级交付说明与实际能力对照 | 待确认 · P1 · CAD-01、CAD-02 | 交付说明要求稳定图框、主图、房间和点位复核，并曾描述栅格瓦片降级与底图切换预览。 [B 级说明](<CAD-DXF文件交付与系统处理说明（B级）.docx>) | 当前确认以已建楼栋、候选复核、SVG 与事务发布为准。 [现行接口](INTERFACES.md#cad) | 尚无瓦片降级的代码/验收证据，底图换版全流程仍有 CAD-01 缺口。先核对 B 级条款适用范围和实际失败路径，需保留的差异进入实现排期。 |
| CAD-08 实际轮廓与多视图 | 延期 · P1 · CAD-03 | 用户要求先设计、暂不执行 | [空间识别、工作台、楼层图及大屏方案](changes/2026-12-19-cad-spatial-plan.md) | 明确启动后按 M0–M5 验证，不计入现有能力。 |
| CAD-09 候选删除 | 验证通过 · P1 | 删除误识别的房间、信息点 | [实现及验证](changes/2026-12-20-cad-candidate-deletion.md) | 云端实图验收待部署。 |
| CAD-10 复核批量操作与分级确认 | 验证通过 · P1 · CAD-09 | 非专业运维人员减少逐项操作，低置信图纸少落回人工处理 | 批量删除、不采用与恢复、按原因成组选中、按房间边界选点、建议确认与原因码。 [实现及验证](changes/2026-12-25-cad-batch-review.md) · [ADR-037](decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md) | 云端实图验收待部署：图层同义词、图框偏移配准和建议确认的命中情况。准确率仍依赖 CAD-03 标注集；忽略清单、符号学习闭环未实施。 |
| CAD-18 运维复核 | 本地回归 · 现场待验 | 零确认、部分入账、批选、图表联动、精简工具和楼层编号校正 | [实施验收](changes/2026-12-27-cad18.md) | 现场核对旧草稿、手工编号及发布后回读。 |
| CAD-17 复核入口与菜单 | 本地回归 · 现场待验 | 失败、已取消任务禁用复核，园区地图独立进入 | [页面规则](FRONTEND_UI.md#cad-识别记录) | 部署后核对历史任务和 GIS 导航。 |
| CAD-16 图纸比例 | 本地回归 · 现场待验 | 声明单位、两点校准与直线测距 | [实施与验证](changes/2026-12-27-cad16.md) | 核对 V38、已知尺寸、换图及恢复。 |
| CAD-15 运维复核简化 | 本地回归 · 现场待验 | [图层、分配与台账更新](SPP-cad-review-design.md) | [实施与验证](changes/2026-12-27-cad15.md) | 目标环境核对密集图纸、逐层更新及两页回读。 |
| CAD-14 房间分配楼层核对 | 本地回归 · 现场待验 | [冲突处理与分配确认](FRONTEND_UI.md#cad-复核) | 现场核实 2F.dxf 与一层图名冲突，确认归属后复查点位状态。 |
| CAD-13 运维复核 | 本地回归 · 现场待验 | 页内双页签、逐层保存和原图保护 | [实施与矩阵](changes/2026-12-26-cad13.md) | 本地队列与发布已实测，目标环境复测并核对人工耗时、误配及漏检。 |
| CAD-12 房名定位 | 本地回归 · 现场待验 | 无需重建真实范围，分开归属建议和确认 | [实施与数据](changes/2026-12-26-cad12.md) | 高可信覆盖未达标，继续跨工程盲测与人工计时。 |
| CAD-11 图纸识别与运维复核改版 | 本地验证完成 · 依赖 CAD-03、CAD-04 | 减少误识别、手工拆图与逐点复核 | [方案](changes/2026-12-26-cad-review-design.md) · [实测](changes/2026-12-26-cad11.md) | 继续核验跨工程精度、运维计时和目标环境资源峰值。 |

<a id="assets"></a>
## 资源、机柜及样张

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| RACK-01 机柜尺寸、正背面、全柜和端口刷新 | 编码完成 · P1 · RACK-03、DEP-01 | 实物尺寸图、双面和刷新反馈，保持热区、U 位和链路对齐 | 已有参数化 SVG、安装面校准、双面及全柜模式。设备样张横向统一到安装面外沿，三种视口的专项浏览器回归通过。 [设计](rack-visualization-redesign.md) · [样张宽度修复](changes/2026-12-10-rack-panel-width.md) | 现基线仍有浏览器用例失败。先处理 RACK-03，再用现场样张及安装耳复验真实比例、切柜/缩放/移动、背面只读和端点误差 ≤2 CSS px。 |
| RACK-02 交换机 SNMP 选填 | 编码完成 · P1 · RACK-03、SPP-02 | 用户确认先登记/上架、配置齐后再采集 | 前端表单和后端保存可空，采集端只纳入活动且配置完整的 v1/v2c；已复验 21 项定向后端测试。 [代码与历史证据](changes/2026-12-07-rack-dimensions-optional-snmp.md) | 设备表单既有 Playwright 用例失败。核对创建、上架、部分保存、清空停采及补齐恢复，再对真实交换机验收。 |
| RACK-03 型号样张尺寸、识别和连续补录 | 验证通过 · P0 · DEP-01 目标部署和实物样张 | 用户报告 P27 左上角、48 口坐标偏位、补录重叠，确认 1U/2U/4U 等宽、等倍高度，并要求优化内置 1U 和 2U 图 | 已修复样张加载时的坐标截断。优化正背面上传，校准内置端口并支持连续框选保存。浏览器和隔离 PostgreSQL 验证 1U/2U/4U 的实际显示及端口身份。7 张 1U 图和 2 张 2U 图通过本地专项验证。 [样张验收](changes/2026-12-12-device-panel-port-editor.md#本地验证) · [1U 素材](changes/2026-12-12-device-panel-port-editor.md#内置-1u-样张清晰度) · [2U 素材](changes/2026-12-12-device-panel-port-editor.md#内置-2u-样张清晰度) | 目标环境上传真实图片并复核识别和手工保存。旧设备移动、尺寸预设及 SNMP 表单用例的遗留回归见 RACK-01/02 与 [历史宽度回归](changes/2026-12-10-rack-panel-width.md#验证)。 |
| LINK-01 物理链路与交换机协同运维 | 本地通过 · DEP-01 | 事件关联、改线提示、统一健康和告警收敛 | [V19 与验证](changes/2026-12-13-link-health.md) | 真实插拔、换线、管理故障、VCT 与恢复待验 |
| ASSET-05 基础资料字段精简 | 本地通过 · P1 · ASSET-01 | 设备类型、接入登记及信息点用途 | [页面规则](FRONTEND_UI.md#系统配置与基础资料) · [浏览器回归](../frontend/e2e/basic-data-fields.pw.ts) | 部署后核对接入选项与存量用途配色 |
| ASSET-04 离线资产与 MAC 定位 | 本地通过 · P1 · DEP-01 | 门户截图、离线删除和动态分类 | [V18 与回归](changes/2026-12-13-asset-ownership.md) | 云端核对原始事件及 DTU 归属，禁止用生产资产试删 |
| ASSET-01 基础资料与设备身份 | 验证通过 · P1 · DEP-01、RACK-03 | 基础资料 T01–T05，确认动态类型、品牌、房间/信息点、CAD 代入和资产身份 | V6/V7 与基础资料工作流已经通过隔离验证。CAD 按现有楼栋选择楼层和户型，未配置室/资料的资产保留业务边界。 [变更](changes/2026-12-09-basic-data-system-config.md) · [发布反馈整改](changes/2026-12-07-rack-fit-cad-floor-review.md) | 用生产备份隔离升级，核对既有编码和授权，再用现场图纸验证 CAD 发布到目标楼层；交换机样张单列 RACK-03。 |

<a id="operations"></a>
## 交换机、DTU、链路与现场设备

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| MQTT-V3 按 MQTT 协议 v3 适配 | 本地通过，现场待验 · P0 · DTU-02、DEP-01 | v3 为最新规范，系统按 v3 修改和适配。MQTT-V3-01 协议源切换、02 入站校验与回包形态、03 端口状态语义、04 身份放宽、05 配置任务收窄、06 OTA 固件包、07 文档与基线 | [变更记录](changes/2026-12-24-mqtt-v3.md) · [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)。无迁移 | 现场用 v3 固件核对注册、状态、READ_PANEL_STATUS 回包、1011、非法拔出与告警恢复、OTA 下载及重启后的 REGISTER。四项待设备方确认，见变更记录 |
| MQTT-PORT-01 端口快照隔离 | 已实施，现场待验 · P0 | 单口异常不阻断整架，读卡失败不推断拔出 | [改动和验证](changes/2026-12-23-port-snapshot.md)。`ILLEGAL + 空 UID` 已由 MQTT-V3 按 v3 改为可信空采样 | 现场核对读卡、拔出和告警恢复 |
| ACCESS-01 接入关系 | 本地通过，现场待验 · P0 · NET-01 | 设备身份、关系、观测和历史基础 | [实施范围](changes/2026-12-17-access.md) | 验证台账兼容、人工确认与关系失效 |
| ACCESS-02 接入识别与策略 | 本地通过，现场待验 · P0 · ACCESS-01 | 级联、电话、终端与 MAC 监控 | [实施范围](changes/2026-12-17-access.md) | 验证反查、证据不足和误报防护 |
| ACCESS-03 逐设备采集 | 本地通过，现场待验 · P1 · ACCESS-01 | 多 AC、可选 AP 及路由器适配 | [实施范围](changes/2026-12-17-access.md) | 核对兼容升级、来源冲突及实机能力 |
| ACCESS-04 拓扑与历史联动 | 本地通过，现场待验 · P1 · ACCESS-02，无线依赖 ACCESS-03 | 多级路径、漫游、告警联动 | [实施范围](changes/2026-12-17-access.md) | 核对计数、历史、权限与规模 |
| ACCESS-05 信息点与接入设备管理 | 见 ICON-01 执行记录 | 区分用途、设备身份、接入关系与观测 | [接入边界](changes/2026-12-17-access.md) | 核对信息点模板、资产复用、接入角色与转发模式 |
| PORT-02 交换机端口详情 | 本地通过 · PORT-01 | 运维与端口管理按来源区分管理、运行和配线核验 | [验证记录](changes/2026-12-22-switch-port-details.md) | 现场核对读数和权限 |
| PORT-01 交换机实例用途 | 本地通过 · LINK-03 | 型号默认与实例单独设置，SNMP 采集提示 | [验证记录](changes/2026-12-16-switch-port-purpose.md) | 现场升级与直连待验 |
| NET-01 网络拓扑 | 本地通过 · LINK-02 | 全局物理、动态接入与管理路径 | [实现与验证](changes/2026-12-15-topology.md) | 实机与大规模现场验收待补 |
| SPP-01 四页运维工作台 | 验证通过 · P1 · SPP-02 | 用户 T01–T09，真实扫描、MAC 策略、VCT 与台账联动 | V9/V10、隔离 PostgreSQL 和三分辨率 15 项浏览器验证。 [原方案](archive/plans/2026-12-09-spp-network-operations-original.md) · [交付证据](changes/2026-12-09-spp-network-operations.md#验收证据) | 继续 SPP-02 现场验收，确认运行中恢复、快照与稳定端口身份、权限、告警联动和现场截图。 |
| SPP-02 真实 SNMP、SSH 与 VCT | 阻塞 · P0 · DEP-01、现场交换机及 VCT 维护窗口 | SPP T08 与 ADR-025/027，确认目标机型的实机兼容性 | 隔离验证覆盖扫描、定向重试、权限和 V20 的交换机失败反馈。H3C 转发表乱序已修复，后续 SNMP 超时据现场反馈已消除。[SNMP 诊断](changes/2026-12-11-snmp-collection-diagnostics.md) · [运维失败反馈](changes/2026-12-14-vct-ssh-diagnostics.md) | 在目标部署复验 SNMP、SW1 指纹探测和两台交换机的只读 SSH 测试，核对真实端口绑定、MAC 流转与厂商 VCT 回包。[现行回归](regression/spp-network-operations.md) |
| DTU-01 系统配置与 DTU 下发任务 | 验证通过 · P1 · DTU-02、DEP-01 | 基础资料及系统配置 T06–T09，保留租户范围、任务及设备级结果 | V7 审计与 V8 任务闭环通过隔离验证。 [实现及验证](changes/2026-12-09-basic-data-system-config.md) | 核对实际 MQTT 租户、邮件、控制测试及真实成功/部分失败/超时；用固件原始回包验证配置版本，不能以发布成功作为设备成功。v3 起只支持按租户广播，指定下发与重试入口已关闭，现场核对页面提示、历史任务展示及 1011 跳过记录。 |
| LINK-01 RFID 台账与端口链路现场复验 | 验证通过 · P1 · DTU-02、SPP-02 | ADR-034、JUMPER_STATUS 重复登记、配线架首次上架及后台刷新 | RFID 台账独立于交换机诊断；重复登记与首次上架修复已有专项证据。 [台账](changes/2026-12-03-panel-rfid-ledger.md) · [身份](changes/2026-11-30-jumper-status-panel-identity.md) · [首次上架](changes/2026-11-30-device-panel-placement.md) | 用真实 DTU/RFID 复验同地址重注册、预期 UID 与跳线台账、端口实时刷新、独立 SNMP 变化及回滚。 |
| OPS-01 告警、工单与通知现场闭环 | 阻塞 · P1 · DEP-01、DTU-02、目标 SMTP 与真实告警 | 原 P1-1～P1-6 的告警证据、处置、幂等及通知，逐条核对仍适用范围。 [历史候选 PR](https://github.com/ttonghao-thao/smart-patch-panel/pull/14) | 当前 V1 有告警事实、规则证据、时间线及工单唯一约束，API 已覆盖转单、处置与日志。映射/下发回归分别见 LINK-01、DTU-01。 [原证据](changes/2026-08-14-alert-evidence-timeline.md) | 先区分当前实现与未合并 PR 的独有行为。现场核对真实告警证据、角色、一次转单、状态日志、邮件及失败记录。 [业务回归](regression/service-center-command-query.md) |
| DTU-02 Broker、心跳、LED 与 OTA | 阻塞 · P0 · DEP-01、现场 Broker/固件/硬件 | MQTT 协议与设备、监控回归，设备执行按真实证据确认 | 隔离验证已覆盖 DTU 心跳恢复、入站与查询，多层 Topic 和后台刷新有专项记录。 [恢复](changes/2026-12-01-cad-resource-dtu-recovery.md) · [刷新](changes/2026-11-30-device-runtime-refresh.md) · [设备验收](regression/system-device-and-ota.md) | 接入现场 Broker 与设备，验证断线重连、重注册、回包时序、LED/OTA 和异常补偿。保存原始消息、命令与实际设备结果。v3 回包形态（1008、失败 result 为空、READ_PANEL_STATUS 回包落在面板状态主题）和 .tar.gz OTA 待现场核对。 |

<a id="platform"></a>
## 部署、前端及治理

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| AUTH-02 权限复核 | 本地联调 | 菜单隔离、只读操作、共享查询与撤权 | [实施和验证](changes/2026-12-27-menu-audit.md) | 多实例跨进程撤权待单独验证 |
| AUTH-01 用户授权 | 本地联调 | 固定 admin、两类可分配角色、按菜单授权 | [实施和验证](changes/2026-12-26-account-access.md) | 云端升级前复核现有账号权限 |
| DEP-05 独立 Broker | 本地验证 | SPP 独立启停，30 秒最多重试 10 次，启用行测试恢复订阅 | [实施记录](changes/2026-12-20-mqtt-independent.md) | 待现场迁移与 DTU 验证 |
| DEP-04 基础镜像与按需构建 | 验证通过 · 隔离 ARM64 | 基础镜像单独导入、跳过 CAD、无缓存更新和分步启停 | [脚本与验证](changes/2026-12-20-platform-deployment-plan.md#dep04) · [分步手册](DEPLOYMENT.md#step-by-step) | 待原生 x86 及目标机复验 |
| DEP-03 Linux ARM64 支持 | 验证通过 · 本地隔离 | x86 与 ARM64 统一 JRE，保留 Compose 入口 | [实施和回归](changes/2026-12-20-platform-deployment-plan.md) | 待原生 x86 整栈、目标 ARM、设备和恢复验收。Windows 仍按 P01 延期。 |
| DEP-01 云端版本和整栈验收 | 阻塞 · P0 · 目标 Linux、访问及备份 | Linux Compose 正式交付、整栈重启、备份和恢复 | 已统一构建发布入口，V1–V10 空库、V8→V10 升级在隔离 PostgreSQL 有证据。 [部署](DEPLOYMENT.md) · [SPP 验收](changes/2026-12-09-spp-network-operations.md#验收证据) | 先只读确认提交、镜像、Flyway、容器和配置版本。再对获准目标核对 Nginx、角色、实时通道、CAD、导入/报表、Broker、重启和同点备份恢复。[取证](DEPLOYMENT.md#生产基线只读取证) |
| DEP-02 主线与发布候选选择 | 待确认 · P0 · DEP-01 生产版本、CI-01、候选发布授权 | 本次发现主线回退、分支未合并和历史 PR 的迁移冲突，保持现有分支 | 主线和开发分支对象已核对。主线回退后自动合并模拟无文本冲突，旧告警 PR 存在内容和 V8 冲突。 [分支证据](changes/2026-12-12-document-governance.md#基线与分支) | 发布前由责任方明确目标分支/提交和机柜回退适用范围，核对证据与迁移版本。对 PR #14 单独判定保留需求，禁止复用其 V8；经对应 CI、隔离升级和验收后确认候选。 |
| CI-01 工作流解析与远端诊断 | 已拆分大屏基线 · P0 | 分支推送后执行完整 CI | [工作流修复和验证](changes/2026-12-13-ci.md) | 用户离线按交付 SHA 核实五项作业结论及后端全量执行数、失败、错误和跳过数 |
| SEARCH-01 后台全局搜索 | 本地通过，现场待验 | 管理菜单共用搜索，综合大屏除外，信息点直达网络拓扑 | [方案与验收](SPP-global-search-design.md) · [离线原型](spp-global-search-prototype.html) | [实施记录](changes/2026-12-26-global-search.md) · [部署回归](regression/README.md#search)。 |
| UI-01 五页 UI 原型 | 验证通过 · P1 · DEP-01 | 前端原型方案，建立统一主题、分栏和权限 | 五页原型已实现并有本地验证。 [原型记录](changes/2026-11-29-frontend-ui-prototype.md) | 云端按三种分辨率验证实际数据、角色及实时刷新，确认后解锁 UI-02。 |
| UI-02 UI 规范推广 | 待实施 · P2 · UI-01 云端确认 | 项目原 NEXT：将已确认规则应用到型号编辑等页面 | SPP 等专项已有独立交付，不视为所有页面已推广。 [UI 规范](FRONTEND_UI.md) | 先明确剩余页面和各页验收范围，再按影响逐页实施。复验表格、操作入口、权限与布局。 |
| SCREEN-01 综合运营大屏 | 验证通过 · P1 · DEP-01、现场告警 | 双主题三栏、图纸 3D/2D、告警定位及六项指标 | 本地隔离浏览器验证，生产实图待验。 [专项变更](changes/2026-11-30-operations-screen.md) | 在目标云端验证真实告警、设备定位、楼层下钻和不同角色的可见性。 [回归](regression/operations-screen-digital-twin.md) |
| REQ-01 历史需求适用性及边界 | 待确认 · P2 · 需求责任方 | 早期功能表包含 SNMP/LLDP、全网链路和跨楼宇 GIS，保留来源与现行状态映射 | 已核对功能表、旧缺口分析、PROJECT_CORE 和有效 ADR；当前 SNMP、规划链路与独立诊断已有实现。两份工作簿的第 6、8 行对楼层电子地图及弱电间描述有差异。 [历史差异](archive/reference/2026-06-09-full-requirements-gap-analysis.md) · [有效边界](PROJECT_CORE.md) | 用户明确恢复前保持当前范围。复核实际比例、放线估算、图纸导入范围、多柜跨柜连接及旧表其他条款；按原始逐行覆盖保留未确认项。 [原始覆盖表](archive/baseline-2026-09-12/reports/CODE_DOCUMENTATION_CONSISTENCY.md#82-功能工作簿逐行覆盖判定) |

## 延期

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| P01 Windows 原生生产部署 | 延期 · P2 · 用户重新授权 | 已确认暂缓，保留 Windows 开发和 Linux Compose 分工 | 原方案与暂停决定保留。 [决定](DECISIONS.md#superseded边界) · [设计归档](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md) | 仅在用户恢复需求时重核服务、数据库、Broker、升级与恢复，不影响现有 Linux 发布。 |

## 历史结项和范围边界

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| DOC-01 文档、任务与上下文治理 | 验收完成 · P1 · 无 | 首轮治理，归并入口、保留未完任务并建立检查点 | 文档归档与链接验证完成，`77978ab` 和 `fc39040` 已发布。 [治理记录](changes/2026-12-09-document-governance.md) | 当轮交付已闭合。遗留业务验收由当前条目跟踪。 |
| DOC-02 项目文档、生产基线与上下文治理 | 验收完成 · P1 · DOC-01 | 2026-12-12 用户委托，校准当前有效知识、恢复和生产证据 | 分支/源码/历史证据对照，校准唯一台账、运行基线和阅读入口，文档治理检查通过。 [本轮记录](changes/2026-12-12-document-governance.md) | 治理文档随当前分支独立提交交接。生产基线与现场由 DEP-01 等条目跟踪。 |

- C 系列保留原编号，待验收 C02 对应 DTU-01、C10 对应 LINK-01/DTU-02、C20/C21 对应 CAD-01/03/05。S04-01 对应 DEP-01 中的现场权限/实时通道验收。历史 D01–D10 保留裁决，O01–O06 已完成当期验证。 [C/D 核对](archive/baseline-2026-09-12/reports/BASELINE_REVIEW_AND_REMEDIATION.md) · [O01–O06](changes/2026-09-12-optimization-and-schema-reset.md)
- WebSocket 一次性票据和 Excel 预览仍按单 Backend 进程工作。横向扩容或跨重启持久化是需确认前置的方案，不列为已支持能力。历史时点存量报表、SNMPv3 及未经确认的历史模块范围见 [系统边界](PROJECT_CORE.md) 和 [有效决策](DECISIONS.md)。

<a id="topics"></a>
## 按专题查阅

| 主题 | 先读 | 按需证据 |
|---|---|---|
| CAD | [接口契约](INTERFACES.md#cad) · [领域模型](DOMAIN_MODEL.md#informationpoint与导入候选) | [整改](changes/2026-12-01-cad-v2-remediation.md) · [CAD 回归](regression/cad-building-import.md) |
| 机柜与资产 | [二维机柜](rack-visualization-redesign.md) · [领域模型](DOMAIN_MODEL.md) | [机柜回归](regression/rack-and-port-link.md) |
| MQTT、DTU、SPP | [MQTT 接口](INTERFACES.md#mqtt-topic与payload) · [v3 适配方案](SPP-mqtt-v3-design.md) · [SPP 接口](INTERFACES.md#spp-operations) | [架构](ARCHITECTURE.md#mqtt-v3) · [回归](regression/README.md) · [协议源](线架系统功能需求与MQTT协议设计v3.md) · [设备与 Modbus 协议](线架系统功能需求与MQTT协议设计.md) |
| 告警、工单、大屏 | [REST 目录](INTERFACES.md#rest) · [运维记录](DOMAIN_MODEL.md#operations) | [服务中心回归](regression/service-center-command-query.md) · [大屏回归](regression/operations-screen-digital-twin.md) |
| 部署与验收 | [部署](DEPLOYMENT.md) · [运行配置](INTERFACES.md#config) | [CI](../.github/workflows/ci.yml) · [回归](regression/README.md) |
| 设计分歧、提交历史或任务起因 | [决定](DECISIONS.md) · [变更索引](changes/README.md) | [归档索引](archive/README.md) |

### MON-01

- ① 归属保护完成。REGISTER 不再批量停用，冲突与旧样本不覆盖现行映射，修复迁移键。PostgreSQL 16.9 隔离执行 V1–12 成功，定向 78 项通过。既有 inactive 数据需现场确认，禁止批量激活。H3C 超时现场反馈已消除，待独立复核。
- ② DTU 明细、归属跳转和管理口已接入。管理口与顺序由管理员确认，缺少确认不按地址推断。后端定向 10 项、前端 155 项通过，浏览器验收留第六阶段。
- ③ 级联分析与告警中心联动，定向 13 项通过。已覆盖全离线、部分在线、未知、下游连续、非连续以及上级不可达。现场拓扑与通知收敛待验。
- ④ 20 项 SNMP/Trap 测试通过，隔离 PostgreSQL Flyway V1–13 成功，回环 UDP 204 条输入，20 条入队合并成 4 行，错误身份及未知 OID 未触发复查。用户确认历史 H3C 超时消除，尚无独立实机证据。未完成厂商适配和生产压测。
- ⑤ MAC、SNMP 相关 22 项测试通过，前端构建通过。V14 升级成功。交换机总览、Trap、策略、趋势及告警跳转已接入。待隔离联调验证和厂商邻居适配。
- ⑥ 恢复核对 2026-12-13。隔离 V1–15 包括空库及历史升级，后端 531 项无跳过，前端 155 项及构建通过，三分辨率浏览器 9 项通过。上次浏览器后改动了状态口径、设备周期及调度，需补验最终页面。代码未提交，原有 SCREEN-01 独立保留。待补齐状态收敛、采集证据、部署说明和现场准入。
- ⑥a 补验归属与收敛。隔离 PostgreSQL 和规则测试 14/14 通过，在线上游不再挂下游故障，采样丢失保留原告警，恢复心跳才解除。补齐通信反复变化稳定后的自动恢复。下一步核对交换机重启、事件复核与物理证据。
- ⑥b 27 项交换机、Trap 和数据库用例通过。出队再核对采集期限，保留末次成功 MAC 样本，仅在完整复查后标记 REVIEWED。运行时间回退需同窗口已核验启动事件才告警。下一步补不同 VLAN 观测、MAC 迁移与跳线证据。
- ⑥c VLAN、不同端口同时观测、五次迁移、交换机启动、MAC 和受控 VCT 等定向 14 项通过。跳线同期事件按已确认物理端口查证，缺证留空。生产地址重新检查仍为 HTTP 403，未发送口令。下一步验证最终构建、浏览器及现场部署边界。
- ⑥d 后端全量 535 项通过、零跳过，策略分页回显与字段保留修复后相关 13 项通过（含新增回归，数量不相加）。前端 155 项通过，构建通过，最终 Chromium 9 项通过。策略 API、物理跳线关联、MAC 复核、Trap 与周期同时到期及重启后状态已做隔离验证。详见[证据](regression/spp-network-operations.md#monitor-evidence)。
- 部分完成 · 私有 Trap 已逐包归档，只有显式映射的私有类型安排复查，厂商健康列需设备配置。当前按交换机做全表复查，尚未做单接口轻量复查。周期采样不能保证重建短时震荡。未知用途观察，电话、AP 和虚拟化端口不按单终端限制。跳线无事件不能推定未变化。
- 待验与阻塞 · 访问目标页面 HTTP 403。无独立实机及生产证据、维护窗口、现网配置和恢复演练。H3C 超时现场反馈已消除。下一步由现场在可信管理网络对照[部署清单](DEPLOYMENT.md#monitoring)补齐实机断电、断链、换端、私接、Trap 和回退测试，再评估准入。未发布，未修改现场。
