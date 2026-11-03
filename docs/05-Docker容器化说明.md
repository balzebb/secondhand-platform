# Docker 前端容器化说明

## 范围

本项目**只容器化两个前端**（`web-app`、`admin-web`）。Spring Boot 后端与 MySQL 仍按原方式在宿主机运行，未改动任何后端代码、数据库守卫或 `pom.xml`。

原因是后端启动守卫会校验数据库实例身份：`DatabaseInstanceScope` 要求 JDBC 地址为 `127.0.0.1:3307`，且 MySQL 的 `@@datadir` 必须等于原 Windows 数据目录；`SchemaStartupGuard` 还会在启动前复验。公开版也没有实现空环境安装。相关限制见 [公开源码说明](公开源码说明.md)。因此把后端/数据库放进容器会直接触发 `Refuse unrelated MySQL instance identity`。

## 涉及文件

| 文件 | 作用 |
| --- | --- |
| `docker-compose.yml` | 定义两个前端服务 |
| `web-app/Dockerfile` | 用户端多阶段构建（Node 构建 → nginx 运行） |
| `web-app/nginx.conf` | 静态托管、SPA 回退、gzip、资源缓存 |
| `web-app/.dockerignore` | 排除 `node_modules`、`dist` 等 |
| `admin-web/Dockerfile` | 管理端，结构同上 |
| `admin-web/nginx.conf` | 同上 |
| `admin-web/.dockerignore` | 同上 |

## 前置条件

- Docker Desktop（本机验证版本：Engine 29.9.2、Compose v5.6.1）。
- 宿主机后端运行在 `127.0.0.1:48080`。
- 先停掉本机原有的 `pnpm dev`，否则 5173 / 5174 端口冲突。

## 构建与启动

```powershell
# 构建镜像
docker compose build

# 启动（后台）
docker compose up -d

# 查看状态 / 日志
docker compose ps
docker compose logs -f

# 停止并移除
docker compose down
```

访问：

- 用户端：<http://127.0.0.1:5173>
- 管理端：<http://127.0.0.1:5174>

## 端口与 CORS

容器沿用原开发端口 **5173 / 5174**，这是有意为之：

1. 后端 CORS 白名单默认是 `http://127.0.0.1:5173` ～ `5176`（见 `SecurityConfiguration`），换端口会被浏览器拦截；
2. 页面里有硬编码互链（用户端页脚 → 5174，管理端登录页 → 5173）。

前端默认 API 地址是 `http://127.0.0.1:48080/api`（`VITE_API_BASE_URL` 未设置时的回退值），请求由浏览器直接发往宿主机后端，不经过容器网络。

> 如需改后端地址，可在构建时注入：`docker compose build --build-arg VITE_API_BASE_URL=http://host:port/api`。留空时沿用源码默认值。

## 依赖说明（严格按原有依赖）

- **Node.js 24**：`node:24-alpine`，与 README 参考环境一致。
- **pnpm 11.12.0**：与本机开发环境一致（README 要求 pnpm 11）。
- **依赖安装**：`pnpm install --frozen-lockfile`，逐版本严格取自各自 `pnpm-lock.yaml`，不会升级或改写锁文件。
- **已验证版本**：`vue 3.5.43`、`vite 8.3.0`、`vue-tsc 3.3.11`、`typescript 6.0.3`、`@vitejs/plugin-vue 6.0.9`。
- **新增的运行时组件**：`nginx:1.27-alpine`。原项目没有生产静态服务器依赖，容器需要一个静态文件服务器；这是唯一新增项，不影响任何 JS/构建依赖。
- 构建命令等同于原 `pnpm build`（`vue-tsc -b && vite build`）。

## 本机 Docker 配置（镜像加速）

本机直连 Docker Hub 被阻断（`auth.docker.io` / `registry-1.docker.io` DNS 解析异常并超时），已在 `%USERPROFILE%\.docker\daemon.json` 配置镜像加速：

```json
"registry-mirrors": [
  "https://docker.m.daocloud.io",
  "https://docker.1ms.run",
  "https://docker.xuanyuan.me"
]
```

原配置已备份为 `%USERPROFILE%\.docker\daemon.json.bak`。修改后需重启 Docker Desktop（`docker desktop restart`）。

## 验证结果

- 两端镜像构建成功，各约 74 MB。
- `GET /`、`GET /assets/*.js`、`GET /favicon.svg` 均返回 200。
- SPA 深层路径（如 `/foo/bar`）回退到 `index.html`，返回 200。
- 容器日志无报错。

## 构建产物说明

本地执行 `pnpm install` / `pnpm build` 会在 `web-app`、`admin-web` 下生成 `node_modules` 与 `dist`，均已被 `.gitignore` 忽略，且被 `.dockerignore` 排除，不会进入镜像。
