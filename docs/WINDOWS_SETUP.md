# Windows 开发工作区

安装 Java 17、Maven 3 与 Node.js 24。新开 PowerShell 后用 `java -version`、`mvn -version`、`node --version` 确认工具可用。配置 `JAVA_HOME` 为已安装的 JDK 根目录，并将工具的 `bin` 目录加到用户 `PATH`。

```powershell
git clone https://github.com/ttonghao-thao/smart-patch-panel.git
Set-Location smart-patch-panel
```

在仓库根目录开始工作。若执行策略挡住 `npm.ps1`，可在 PowerShell 直接使用 `npm.cmd`。跨终端提交和同步步骤见 [CONTRIBUTING](../CONTRIBUTING.md)。

生产交付走[云端容器部署](DEPLOYMENT.md)，Windows 原生生产部署状态见[任务板](TASK_BOARD.md#blocked)。旧机器的安装和权限说明保存在[历史副本](archive/reference/WINDOWS_SETUP.previous.md)。
