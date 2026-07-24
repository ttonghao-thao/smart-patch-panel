# Windows 本地开发与权限说明

## 工具链基线

本项目在 Windows 上使用以下本地工具链：

- Microsoft Build of OpenJDK 17（当前已验证为 17.0.19）
- Apache Maven 3（当前已验证为 3.9.16）
- Node.js 与 npm（版本需兼容 `frontend/package-lock.json`）

本次环境初始化不安装 Docker。Docker Compose 文件仍保留用于部署或需要完整基础设施时使用，但它不是本机编译、单元测试的前置条件。

新开 PowerShell 后验证：

```powershell
java -version
javac -version
mvn -version
```

当前用户级环境变量应包含：

```text
JAVA_HOME=%LOCALAPPDATA%\Programs\Microsoft\jdk-17
MAVEN_HOME=%LOCALAPPDATA%\Programs\Apache\maven
PATH=...;%JAVA_HOME%\bin;%MAVEN_HOME%\bin
```

如果刚安装后旧终端仍提示找不到命令，关闭并重新打开 PowerShell 或 Codex，使用户级环境变量重新加载。

## 项目目录

Windows 本地仓库根目录为：

```text
C:\Users\jacky\Documents\smart-patch-panel
```

`backend`、`frontend`、`docs` 和 `.git` 必须直接位于该目录下，不再使用 `smart-patch-panel\thao` 的嵌套结构。重新克隆时显式指定目标目录：

```powershell
git clone git@github.com:ttonghao-thao/thao.git smart-patch-panel
Set-Location smart-patch-panel
```

## Codex 提示缺少权限时如何开启

### 1. Codex 出现命令授权提示

点击授权卡片中的“允许”。如果是可信且会重复执行的固定命令前缀，可以选择后续同类命令始终允许；不要对任意 PowerShell、任意脚本或整块磁盘授予长期完全权限。

### 2. Windows 要求管理员权限或出现 UAC

先保存当前工作，关闭 Codex，然后右键 Codex，选择“以管理员身份运行”，在 Windows 用户账户控制窗口中点击“是”，再重试原操作。仅系统级安装、服务管理或受保护目录变更通常需要此方式；日常项目开发不应长期使用管理员模式。

### 3. 项目文件出现 `Access denied` 或 `UnauthorizedAccessException`

在“以管理员身份运行”的 PowerShell 中，仅对项目目录授予 Codex 沙箱账户修改权限：

```powershell
icacls "C:\Users\jacky\Documents\smart-patch-panel" /grant "DESKTOP-1PMOSBA\CodexSandboxOffline:(OI)(CI)M" /T
```

其中 `(OI)(CI)M` 表示对子文件、子目录授予“修改”权限。电脑名或沙箱账户变化时，先运行 `whoami`、`Get-LocalGroupMember CodexSandboxUsers` 确认实际账户，不要照搬未知 SID，也不要把权限扩大到 `C:\`、用户主目录或所有用户。

如果目录上存在显式 `DENY` 规则，即使已有 `Allow` 也可能继续失败。此时先执行：

```powershell
icacls "C:\Users\jacky\Documents\smart-patch-panel\受阻目录"
```

确认拒绝规则只属于目标项目后，再针对该目录修复；不要直接重置系统目录 ACL。

### 4. 下载依赖时网络被拦截

允许 Codex 针对具体的 `mvn`、`npm` 或官方安装包下载命令提升网络权限。授权前核对域名与命令用途；JDK 使用 Microsoft 官方发行源，Maven 与依赖使用 Apache/Maven Central 官方源。

## 常用验证

```powershell
Set-Location C:\Users\jacky\Documents\smart-patch-panel\backend
mvn test

Set-Location C:\Users\jacky\Documents\smart-patch-panel\frontend
npm test
npm run build
```
