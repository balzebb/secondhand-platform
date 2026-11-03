# ---------- 构建阶段 ----------
# 严格对齐 README 参考环境：Node.js 24 + pnpm 11
FROM node:24-alpine AS build
WORKDIR /app

# pnpm 11.12.0（与本机开发环境一致；README 要求 pnpm 11）
RUN npm install -g pnpm@11.12.0

# 先装依赖以复用镜像层缓存；--frozen-lockfile 保证与 pnpm-lock.yaml 逐版本一致
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile

# 再拷源码构建（等价于 pnpm build = vue-tsc -b && vite build）
COPY . .

# 可选：构建时注入后端 API 地址；留空则沿用源码默认值 http://127.0.0.1:48080/api
ARG VITE_API_BASE_URL=
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

RUN pnpm build

# ---------- 运行阶段 ----------
# 原项目没有生产静态服务器依赖，此处仅新增一个 nginx 静态文件服务器；
# 所有 JS/构建依赖仍完全来自原始 package.json + pnpm-lock.yaml。
FROM nginx:1.27-alpine AS runtime
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
