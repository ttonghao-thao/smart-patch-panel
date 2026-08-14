# VCT CLI/SSH 真实检测

## 变更

- 删除 `NmsVctService` 固定 `28.5m`、四线对 `OK` 和 `SNMP_OID` 模拟结果。
- 新增 Huawei VRP、H3C Comware、Cisco IOS 三个固定 CLI 适配器，通过 SSH 交互 Shell 执行厂商 VCT/TDR 命令并解析四线对状态、线缆长度和故障距离。
- 新增交换机 CLI 配置、AES-256-GCM 密码加密、SHA-256 主机指纹固定校验、连接测试和操作审计。
- VCT 改为持久化异步任务，同一交换机串行执行；页面轮询最终状态并展示四线对结果、错误和原始回显。
- 页面改为真实交换机和端口选择，不再要求输入数据库端口 ID；执行前必须明确确认端口可能短暂中断。

## 配置与部署

- 必须设置 `APP_NMS_VCT_CREDENTIAL_KEY`，值为 Base64 编码的 32 字节随机密钥；建议通过 `openssl rand -base64 32` 生成并放入部署环境的 `.env`。
- 该密钥用于解密全部已保存 SSH 密码，不能随意轮换或丢失；确需轮换时必须重新录入全部交换机 SSH 密码。
- 部署最终 Schema V10 后，现有 VCT 历史保留；旧模拟历史不会自动改写为真实现场证据。

## 权限与审计

- 登录用户可查看任务、结果和原始回显。
- `SUPER_ADMIN/ADMIN` 可探测/保存/测试 CLI 配置；`SUPER_ADMIN/ADMIN/OPERATOR` 可在确认影响后执行 VCT。
- 配置更新、连接测试、任务请求和最终执行分别写入 `nms_operation_logs`；审计负载不包含密码、密文或主机指纹。

## 验证边界

- 自动测试覆盖 AES-GCM、三厂商固定命令、接口名注入拒绝、Huawei/H3C/Cisco 回显解析、任务异步创建、影响确认、迁移字段、权限和页面 API 契约。
- 仍需在真实 PostgreSQL/Flyway、目标交换机型号/固件、SSH 算法与账号权限、浏览器页面和维护窗口中验收。VCT 结果本身仅供诊断参考，不能替代专业线缆认证仪。
