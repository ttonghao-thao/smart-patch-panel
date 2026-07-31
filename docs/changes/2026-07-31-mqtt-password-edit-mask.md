# MQTT 配置编辑密码掩码

- 日期：2026-07-31
- Issue：无
- Pull Request：https://github.com/ttonghao-thao/thao/pull/6
- 状态：实施完成，待页面验收

## 背景与目标

【系统 > 系统配置】编辑 MQTT 配置时，后端出于安全原因只返回 `password_configured`，不返回密码明文；原页面因此把密码输入框显示为空。本次要求已有密码时显示固定掩码 `********`。

## 最终行为

- MQTT 记录的 `password_configured=true` 时，打开编辑弹窗后密码框显示固定掩码 `********`。
- 掩码只由前端根据配置状态生成，不代表真实密码，后端接口继续禁止返回密码明文。
- 用户未修改掩码直接保存时，前端把该字段转换为空字符串，后端继续执行“空密码保留原密码”。
- 用户聚焦密码框时清空掩码，可输入新密码完成替换。
- 该能力通过字段级 `editMaskFrom` 配置启用，不改变用户密码、SMTP 密码或 SNMP 团体字等其他通用密码字段行为。

## 影响范围

- `frontend/src/components/CrudPage.vue`
- `frontend/src/types/resource.ts`
- `frontend/src/pages/resourceConfigs/phase2.ts`
- `frontend/src/utils/deviceCatalog.test.ts`

## 验证

- Frontend `npm test`：11 个测试文件、68 项通过。
- `npx vue-tsc --noEmit` 与 `npm run build` 通过；保留现有 Rollup PURE 注释和大包体积警告。
- 待在浏览器编辑真实 MQTT 配置，验收掩码显示、不修改保存和输入新密码替换。
