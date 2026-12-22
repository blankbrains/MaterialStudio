import type { NextConfig } from "next";

const backend = process.env.BACKEND_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  output: "standalone",
  reactStrictMode: true,
  async rewrites() {
    return [
      // 同源 BFF：/api/** 与 /demo/** 均转发到 Java 后端（业务与持久化均由 Java 完成）
      { source: "/api/:path*", destination: `${backend}/api/:path*` },
      { source: "/demo/:path*", destination: `${backend}/demo/:path*` },
    ];
  },
};

export default nextConfig;
