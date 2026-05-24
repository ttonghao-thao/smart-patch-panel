# smart-patch-panel

前后端分离的智能配线架管理系统一期工程。

## 技术栈

- 前端：Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router
- 后端：Spring Boot 3、Java 17、MyBatis-Plus、Spring Security、JWT
- 数据库：PostgreSQL
- 缓存：Redis
- 文件存储：本地上传实现，预留 MinIO 配置与接口
- 缓存：Spring Cache 使用 Redis，首页统计带缓存并在 CRUD 变更后清理
- 部署：Docker Compose、Nginx

## 功能范围

- 登录认证
- 用户、楼栋、楼层、房间、机柜、设备、端口、信息点、链路 CRUD
- 楼层底图上传和信息点坐标标注
- 42U 机柜 2D 可视化
- 从信息点或端口进行链路追踪
- 首页统计仪表盘

## 默认账号

- 用户名：`admin`
- 密码：`admin123`

后端首次启动时如果用户表为空，会自动创建默认管理员。

## Docker Compose 启动

在项目根目录执行：

```bash
docker compose up --build
```

访问：

- 管理后台：http://localhost
- 后端健康检查：http://localhost/api/health
- MinIO 控制台：http://localhost:9001

PostgreSQL、Redis、MinIO、后端、前端和 Nginx 都由 `docker-compose.yml` 启动。

## 本地开发启动

先启动 PostgreSQL 和 Redis，或直接使用 Compose 中的基础服务：

```bash
docker compose up postgres redis minio
```

后端：

```bash
cd backend
mvn spring-boot:run
```

前端：

```bash
cd frontend
npm install
npm run dev
```

前端开发服务默认地址为 http://localhost:5173，并通过 Vite proxy 转发 `/api` 和 `/uploads` 到后端 `8080` 端口。

## 数据库迁移

建表脚本位于：

```text
backend/src/main/resources/db/migration/V1__init_schema.sql
```

后端启动时 Flyway 会自动执行迁移并创建基础示例数据。

## 主要 API

- `POST /api/auth/login`
- `GET /api/auth/me`
- `GET/POST/PUT/DELETE /api/users`
- `GET/POST/PUT/DELETE /api/buildings`
- `GET/POST/PUT/DELETE /api/floors`
- `GET/POST/PUT/DELETE /api/rooms`
- `GET/POST/PUT/DELETE /api/racks`
- `GET /api/racks/{id}/visualization`
- `GET/POST/PUT/DELETE /api/devices`
- `GET/POST/PUT/DELETE /api/ports`
- `GET/POST/PUT/DELETE /api/info-points`
- `GET/POST/PUT/DELETE /api/links`
- `GET /api/links/trace?type=INFO_POINT&id=1`
- `GET /api/dashboard/summary`
- `POST /api/maps/upload`
- `GET /api/maps`

## 目录结构

```text
backend/          Spring Boot 后端
frontend/         Vue 3 前端
nginx/            网关 Nginx 配置
docker-compose.yml
README.md
```
