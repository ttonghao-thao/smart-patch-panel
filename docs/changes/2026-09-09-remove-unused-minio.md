# 清理未使用的MinIO占位

- 日期：2026-09-09
- Issue / Pull Request：未创建
- 状态：已实施；`fcbc82d`已在main，2026-09-11复查确认源码与配置清理仍在；生产部署未验收。见[复查记录](2026-09-11-baseline-review-and-remediation.md)。

## 背景与问题

项目始终由带`@Service`的`LocalStorageService`保存上传文件。`MinioStorageService`没有注册为Bean、没有MinIO SDK依赖，唯一方法直接抛`UnsupportedOperationException`；但Compose仍启动MinIO，Backend仍声明其环境变量和启动依赖，部署说明也要求准备相应目录和凭据。

## 最终行为

删除未使用的`MinioStorageService`，从Compose、`application.yml`、`.env.example`和宿主目录准备脚本移除MinIO。部署只准备本地上传目录，Backend不再等待无业务用途的MinIO容器。

## 影响范围

Backend存储占位代码、Linux Compose配置、环境变量示例、宿主目录准备脚本、README以及当前核心/部署文档。按用户明确要求同时删除未跟踪的`.zcode`本地计划目录。

## 数据库与兼容性

没有Schema或Migration变化。当前上传URL、磁盘位置和`StorageService`接口均不变。本地`data/minio`经检查为0B空目录后删除；没有删除非空运行数据，其他`data/`内容不动。

## 权限和操作结果

没有API、权限或协议语义变化，没有调用外部服务。清理只移除无法被当前应用使用的部署占位。

## 自动测试与人工验收

- `mvn -q clean test`：99个报告、401项通过，0 failure、0 error、0 skipped；干净编译产物中不存在MinIO类。
- Ruby YAML解析Compose成功，服务只剩PostgreSQL、Redis、Mosquitto、Backend、cad-converter和Frontend；运行配置、环境示例、脚本、README及当前核心/功能文档中无MinIO引用。
- `bash -n scripts/prepare-host-volumes.sh scripts/package-deployment.sh scripts/build-and-redeploy.sh`通过；`.zcode`和空的`data/minio`路径均已不存在；`git diff --check`通过。
- 本机没有Docker命令，未执行`docker compose config`、镜像构建或整栈启动；部署机仍需验证Compose重建和本地上传目录读写。

## 风险、回滚和后续事项

如果未来决定接入对象存储，应重新做正式适配：引入SDK、实现读写和错误处理、配置条件Bean、迁移URL/对象生命周期，并增加部署及回归测试；不恢复当前抛异常的占位类。
