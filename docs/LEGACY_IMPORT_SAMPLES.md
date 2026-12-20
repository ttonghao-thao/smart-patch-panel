# 历史导入样例说明

下列二进制文件只保留历史取证，不是当前可导入模板，也不作为兼容要求：

| 文件 | 历史格式 | 当前替代入口 |
|---|---|---|
| `静态链路信息.xlsx` | 4列英文表头，Sheet名称也不符合当前校验 | `GET /api/rack/static-links/import/template` 下载 20 列模板，同柜和直连兼容旧 18 列 |
| `IODemo.xls`、`demo.xls` | 旧英文或混合信息点结构 | `GET /api/information-points/import/template` 下载15列中文模板 |
| `管理单元信息.xls`、`链路信息查询.xls` | 历史交付/查询样例 | 按 [INTERFACES](INTERFACES.md#import) 的当前导入和报表接口操作 |
| `smart-patch-panel功能描述表-*.xlsx` | 历史需求工作簿 | 不是实现清单或任务排期；逐项审计见 [一致性报告](archive/baseline-2026-09-12/reports/CODE_DOCUMENTATION_CONSISTENCY.md) |

不要删除或静默改写这些原件。新模板字段变化必须修改生成接口、Backend校验、Frontend调用、INTERFACES和对应回归，不通过兼容旧附件来掩盖契约变化。
