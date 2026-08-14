# ADR-025：VCT 使用受控 CLI/SSH 厂商适配器执行

## 状态

已接受。

## 背景

原 `NmsVctService` 没有连接交换机。只要 MIB Profile 文本包含 VCT/cable，就会固定写入四线对 `OK` 和 `28.5m`，这类模拟记录既不能作为现场证据，也会把“配置声明支持”误报为“设备检测成功”。不同厂商的真实 VCT 命令、执行视图和回显格式不同，且检测可能让目标电口短暂掉线。

## 决定

- VCT 只通过 Backend 的 SSH CLI 边界执行，首批固定支持 `HUAWEI_VRP`、`H3C_COMWARE` 和 `CISCO_IOS` 三种适配器；不向页面开放任意命令模板。
- 端口接口名只能使用受限字符集进入固定命令，拒绝换行、空格、分号等命令注入输入。已知光口/SFP 端口在创建任务前拒绝。
- SSH 密码使用 `APP_NMS_VCT_CREDENTIAL_KEY` 提供的 32 字节 Base64 密钥进行 AES-256-GCM 加密后写入 `nms_switch_cli_configs`；API 永不返回密码或密文。密钥不写入数据库和 Git。
- SSH 主机密钥必须保存并固定校验标准 `SHA256:` 指纹。页面可以从管理 IP 探测指纹，但管理员必须通过交换机控制台或现场资料独立核对后确认，探测本身不是信任证明。
- VCT 使用持久化异步任务：`PENDING → RUNNING → COMPLETED/FAILED/UNSUPPORTED`。同一交换机同一时刻只允许一个活动任务；超时中断任务可在五分钟后由恢复调度重新派发。
- `COMPLETED` 只表示 SSH 命令执行并解析完成；检测结果仍区分 `NORMAL` 与 `FAULT`。未解析、命令失败、认证失败、指纹不匹配和不支持都不得生成正常结果。
- `SUPER_ADMIN/ADMIN` 维护和测试 CLI 配置；`SUPER_ADMIN/ADMIN/OPERATOR` 在明确确认业务中断风险后创建 VCT 任务；已登录用户可查看任务和原始回显。

## 影响

- 删除 VCT 固定模拟值和以 MIB 文本推断成功的路径。
- 新增最终 Schema V10、SSHJ 运行依赖、凭据配置、厂商命令适配、结果解析、异步恢复和页面任务轮询。
- VCT 是可能影响现场业务的真实操作。自动测试只能证明加密、命令构造、解析、权限和任务源码契约，不能代替真实交换机型号、固件、权限级别、SSH 算法及链路中断窗口验收。

## 相关实现

- 后端：`NmsVctService`、`service/vct/`、`NmsVctController`、`V10__vct_cli_ssh_execution.sql`
- 前端：`frontend/src/pages/NmsVctPage.vue`
- 回归：[SPP 运维与 SNMP MAC 扫描回归](../regression/spp-operations-snmp-scan.md)

## 厂商命令依据

- [Huawei：Configuring a Cable Length Test](https://support.huawei.com/enterprise/en/doc/EDOC1100278266/f15fcf7b/configuring-a-cable-length-test)
- [H3C：Ethernet interface commands / virtual-cable-test](https://www.h3c.com/en/d_202305/1857733_294551_0.htm)
- [Cisco：TDR for cable status](https://www.cisco.com/c/en/us/td/docs/switches/lan/c9000/infra/tdr/tdr-for-cable-status.html)
