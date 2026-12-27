# 历史资料与归档建议

当前工作入口为根目录[AGENTS](../../AGENTS.md)。本目录不是默认阅读清单；只有当前核心文档不能解释某个决定时才查询历史。

- [截至 2026-12-27 的旧检查点](checkpoints-2026-12-27.md)仅用于追溯，不作为当前待办。

## 已保留的重建前快照

2026-09-09第四阶段覆盖四份入口文档前，保留了以下历史依据。来源工作区HEAD为f8779a648d71729bcb0912f283b622b2bf5239f4；这里的内容不代表当前规则。

| 原路径 | 历史副本 |
|---|---|
| AGENTS.md | [AGENTS.previous.md](baseline-2026-09-09/AGENTS.previous.md) |
| docs/PROJECT_CORE.md | [PROJECT_CORE.md](baseline-2026-09-09/PROJECT_CORE.md) |
| docs/DECISIONS.md | [DECISIONS.md](baseline-2026-09-09/DECISIONS.md) |
| docs/TASK_BOARD.md | [TASK_BOARD.md](baseline-2026-09-09/TASK_BOARD.md) |

正文及行号保留，只有Markdown相对链接按归档位置重定位；旧AGENTS使用.previous名称，避免被解释为归档子目录的工作指令。[manifest.json](baseline-2026-09-09/manifest.json)记录原始与归档SHA-256及链接替换清单，逆向替换可恢复原始字节。第一、二阶段报告中引用这些旧文件的证据链接已指向副本，避免重写后行号指到新内容。

[SYSTEM_INVENTORY](baseline-2026-09-12/reports/SYSTEM_INVENTORY.md)、[一致性报告](baseline-2026-09-12/reports/CODE_DOCUMENTATION_CONSISTENCY.md)、[CURRENT_STATE](baseline-2026-09-12/reports/CURRENT_STATE.md)和[整改复查](baseline-2026-09-12/reports/BASELINE_REVIEW_AND_REMEDIATION.md)已移入2026-09-12基线归档。其日期、阶段状态和测试记录只描述形成时的事实；当前待办只见[TASK_BOARD](../TASK_BOARD.md)。

后续清理已确认未接入的MinIO占位时，删除的原Java类按原始字节保存在[sources/MinioStorageService.previous.java](baseline-2026-09-09/sources/MinioStorageService.previous.java)，供前三阶段证据引用；该文件不是可恢复启用的实现。

## 2026-09-12文档精简

根目录旧长版 README 的原始字节和既有摘要保存在[文本存档](baseline-2026-09-12/README.previous.txt)，旧 Markdown 路径保留导航页。四阶段报告位于`baseline-2026-09-12/reports/`，旧日期报告位于`reference/`，旧superpowers设计位于`designs/`，完成计划位于`plans/`，原feature专题位于`features/`。完整原路径、归档路径与摘要见[cleanup-manifest.json](baseline-2026-09-12/cleanup-manifest.json)；相对链接为归档可读性做过重定位，逐字节历史以Git为准。

| 材料 | 当前处理 |
|---|---|
| 旧API清单、审计报告和设计 | 已归档；只在核心文档无法解释决定时查询 |
| 旧feature专题 | 已归档；当前行为由核心文档、源码和回归清单维护 |
| ADR、regression、changes | 保留原位按需读取；失效决定在当前DECISIONS标记Superseded |
| MQTT源与前端帮助副本、运行手册 | 仍有运行或文档消费者，保留并持续校验源与发布副本一致 |
| Windows原生生产部署设计 | 已归档且P01保持暂缓；恢复需求时再读取 |

`docs/FEATURES.md`、`docs/PLANNED.md`和feature模板等重复入口已删除；历史内容仍可由归档和Git恢复。AGENTS不要求默认读取本目录。

## 2026-11-29 Windows 旧工作区

[旧说明](reference/WINDOWS_SETUP.previous.md)保留原始内容，包含当时的工具、机器路径和权限处理。现行 Windows 开发说明见 [WINDOWS_SETUP](../WINDOWS_SETUP.md)。

## 2026-12-09 设计与验收证据归档

代码基线为 `5170bac`。当前规则集中在各专题文档，开放任务统一在 [任务台账](../TASK_BOARD.md)。

| 归档材料 | 原路径与归档原因 | 现行入口 |
|---|---|---|
| [机柜原设计、阶段尺寸和截图](designs/2026-12-06-rack-visualization-redesign.md) | 原 `docs/rack-visualization-redesign.md` 混合提案、首版尺寸和当期测试。保留设计、视觉验收标准与证据，清除日常阅读中的历史尺寸冲突。 | [二维机柜](../rack-visualization-redesign.md) |
| [CAD V2 首轮独立报告及 280 项矩阵](reference/2026-12-01-cad-v2-independent-acceptance.md) | 原 `docs/changes/2026-12-01-cad-v2-independent-acceptance.md` 属早期基线实测，保留未通过的原始判定，现直接引用归档。 | [整改追溯](../changes/2026-12-01-cad-v2-remediation.md) |
| [旧 SPP 回归清单](features/spp-operations-snmp-scan-regression.md) | 原 `docs/regression/spp-operations-snmp-scan.md` 的双表布局和 VCT 中断重派已替代；其余有效场景归入四页回归。 | [现行回归](../regression/spp-network-operations.md) |
| [SPP 原 T01–T09 方案](plans/2026-12-09-spp-network-operations-original.md) | 原用户附件，保留验收矩阵和需求出处。 | [交付与验证](../changes/2026-12-09-spp-network-operations.md) |

原路径和内容可从 Git 基线恢复。迁入的 Markdown 相对链接按目标目录重定位。早期功能表 `smart-patch-panel功能描述表-all.xlsx`、`smart-patch-panel功能描述表-v1.xlsx` 仍留原位供需求溯源。对尚未确认的差异从 REQ-01 恢复。 [任务条目](../TASK_BOARD.md#platform)
