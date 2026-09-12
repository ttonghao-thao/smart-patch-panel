# 历史资料与归档建议

当前工作入口为根目录[AGENTS](../../AGENTS.md)。本目录不是默认阅读清单；只有当前核心文档不能解释某个决定时才查询历史。

## 已保留的重建前快照

2026-09-09第四阶段覆盖四份入口文档前，保留了以下历史依据。来源工作区HEAD为f8779a648d71729bcb0912f283b622b2bf5239f4；这里的内容不代表当前规则。

| 原路径 | 历史副本 |
|---|---|
| AGENTS.md | [AGENTS.previous.md](baseline-2026-09-09/AGENTS.previous.md) |
| docs/PROJECT_CORE.md | [PROJECT_CORE.md](baseline-2026-09-09/PROJECT_CORE.md) |
| docs/DECISIONS.md | [DECISIONS.md](baseline-2026-09-09/DECISIONS.md) |
| docs/TASK_BOARD.md | [TASK_BOARD.md](baseline-2026-09-09/TASK_BOARD.md) |

正文及行号保留，只有Markdown相对链接按归档位置重定位；旧AGENTS使用.previous名称，避免被解释为归档子目录的工作指令。[manifest.json](baseline-2026-09-09/manifest.json)记录原始与归档SHA-256及链接替换清单，逆向替换可恢复原始字节。第一、二阶段报告中引用这些旧文件的证据链接已指向副本，避免重写后行号指到新内容。

[SYSTEM_INVENTORY](../SYSTEM_INVENTORY.md)、[一致性报告](../CODE_DOCUMENTATION_CONSISTENCY.md)和[CURRENT_STATE](../CURRENT_STATE.md)保留阶段快照。其日期、阶段状态和测试记录描述形成时的事实；用户已经确认前三阶段，第四阶段交付见[变更记录](../changes/2026-09-09-project-baseline-rebuild.md)。[PLANNED](../PLANNED.md)从该快照派生，但随已确认的未来范围调整。后续维护当前核心文档，不把快照中的待确认措辞当作新的审批要求。

后续清理已确认未接入的MinIO占位时，删除的原Java类按原始字节保存在[sources/MinioStorageService.previous.java](baseline-2026-09-09/sources/MinioStorageService.previous.java)，供前三阶段证据引用；该文件不是可恢复启用的实现。

## 已完成收尾与后续归档建议

2026-09-12 已将根目录旧长版README原样保存到[baseline-2026-09-12/README.previous.md](baseline-2026-09-12/README.previous.md)，并以同目录manifest记录SHA-256；根README现只作为当前文档入口。旧API清单保留原位并加历史声明，二进制样例由[历史导入样例说明](../LEGACY_IMPORT_SAMPLES.md)标记，不改变原件。

| 材料 | 建议与迁移条件 |
|---|---|
| 已被实现替代的superpowers设计/实施计划 | 按一致性报告逐项确认后移入archive/designs；保留原路径跳转或更新所有引用，不按文件日期整批迁移 |
| 旧API清单、过期模型说明和测试工作簿 | 按C09～C24/C28判定后移入archive/reference；标明适用版本和替代入口，二进制附件保留原件 |
| 旧任务板和核心文档 | 本次只保留上述四份快照；不将旧任务历史再次复制进新TASK_BOARD |
| ADR、features、regression、changes | 继续保留原位供专题追溯/回归；失效决定在当前DECISIONS标记Superseded，保留原ADR证据 |
| MQTT源与前端帮助副本、运行手册 | 仍有运行或文档消费者，不能直接归档；先解决协议冲突，再同步发布入口 |
| 未完成且意图仍有效的设计（含Windows原生部署） | 保留设计原位，由PLANNED引用；未实现不等于失效 |

本次未删除旧资料，也未执行上述批量迁移。实际归档前应检查代码、脚本、帮助页面及审计报告的引用，完成重定位后再验证链接。
