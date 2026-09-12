# smart-patch-panel

`smart-patch-panel` 是面向楼栋弱电资源和智能电子配线架现场运维的平台。系统管理楼栋、楼层、房间、机柜、设备、端口、信息点和规划链路，通过 MQTT 接入 DTU/配线架，通过 SNMP/SSH 接入交换机，并提供 CAD 定位、导入导出、告警、工单、报表和 VCT。

本文件只提供仓库入口，不重复维护完整架构和接口。

## 开发入口

1. 先读 [AGENTS.md](AGENTS.md)。
2. 首次进入读 [PROJECT_CORE](docs/PROJECT_CORE.md)，当前任务读精简的 [TASK_BOARD](docs/TASK_BOARD.md)；未变化的已读内容不重复加载。
3. 按任务选1～2份相关章节，不递归展开链接：
   - 架构、页面、部署：[ARCHITECTURE](docs/ARCHITECTURE.md)
   - 资产、Schema、端口和链路：[DOMAIN_MODEL](docs/DOMAIN_MODEL.md)
   - REST、MQTT、RS485、SNMP/SSH、VCT和导入：[INTERFACES](docs/INTERFACES.md)
   - 设计边界：[DECISIONS](docs/DECISIONS.md)

MQTT 协议源为 [线架系统功能需求与 MQTT 协议设计](docs/线架系统功能需求与MQTT协议设计.md)，浏览器发布副本必须与其逐字一致。

## 技术与目录

- `frontend/`：Vue 3、TypeScript、Vite、Element Plus。
- `backend/`：Spring Boot 3、Java 17、PostgreSQL、Flyway、MQTT、SNMP、SSH。
- `cad-converter/`：Python 3.12 DXF 解析和 SVG 输出。
- `backend/src/main/resources/db/final-schema/V1__final_schema.sql`：当前唯一运行Schema基线。
- `docker-compose.yml`：Linux Compose 部署；浏览器访问 Frontend/Nginx。

历史 `backend/src/main/resources/db/migration/` 只用于追溯，不能用于当前建库。新环境只在空 PostgreSQL 上执行单一V1基线；当前交付不支持旧库升级。

## 本地验证

```bash
cd backend
mvn -q test

cd ../frontend
npm test -- --run
npm run build

cd ..
python3 -m unittest discover -s cad-converter -p 'test_*.py'
```

自动化通过不等于 PostgreSQL、Docker、Broker、DTU、配线架、交换机、浏览器或现场部署验收。发布前执行 [回归清单](docs/regression/README.md) 中与改动相关的真实环境步骤。

## 历史资料

历史设计、旧 API 清单和旧导入样例保留用于取证，不作为当前契约。当前文档无法解释某项决定时再查看 [archive 说明](docs/archive/README.md)。重建前的长版 README 保存于 [README.previous.md](docs/archive/baseline-2026-09-12/README.previous.md)。
