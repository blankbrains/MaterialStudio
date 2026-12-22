import type { NextConfig } from "next";

/**
 * 同源代理由 route handler 实现（src/app/api/[...path]/route.ts 与 src/app/demo/[...path]/route.ts），
 * 因为它们的后端地址在运行时读取 BACKEND_URL；next.config.ts 的 rewrites 会在 `next build` 时固化，
 * 容器镜像内无法切换到运行时的 `http://backend:8080`。
 */
const nextConfig: NextConfig = {
  output: "standalone",
  reactStrictMode: true,
};

export default nextConfig;
