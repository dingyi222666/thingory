# syntax=docker/dockerfile:1
# Thingory 服务端镜像。构建（context 必须是仓库根目录）：
#   docker build -f docker/Dockerfile -t thingory-server .
#
# 说明：当前服务端以 tsx 直接运行 TS 源码（对齐 `yarn dev` 开发路径），
# 因此运行期仍需 devDependencies（tsx 等）。后续服务端加入 build/tsc 产物
# 或打包为单文件后，可在本文件中追加独立的 build 阶段，运行期只拷 dist +
# production 依赖，显著缩小镜像。

# ---------- 阶段 1：安装依赖 ----------
FROM node:24-slim AS deps
WORKDIR /app/server
# Yarn Berry via corepack；nodeLinker: node-modules（见 server/.yarnrc.yml）
RUN corepack enable
COPY server/package.json server/yarn.lock server/.yarnrc.yml ./
RUN yarn install --immutable

# ---------- 阶段 2：运行 ----------
FROM node:24-slim
WORKDIR /app/server
# curl 仅用于 HEALTHCHECK（node:24-slim 不自带 curl/wget）
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

ENV NODE_ENV=production \
    PORT=8787

# 仅拷贝服务端运行所需物（源码 + 依赖 + 静态资源 + cordis 部署配置）
COPY --from=deps /app/server/node_modules ./node_modules
COPY server/package.json server/yarn.lock server/.yarnrc.yml server/cordis.yml ./
COPY server/src ./src
COPY server/public ./public

# 数据目录（SQLite + blobs + backups）由卷挂载提供
RUN mkdir -p /app/server/data && chown -R node:node /app/server
VOLUME ["/app/server/data"]

USER node
EXPOSE 8787

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8787/healthz || exit 1

# 与 `yarn dev` 等价：tsx 直跑 TS 源码
CMD ["yarn", "tsx", "src/index.ts"]
