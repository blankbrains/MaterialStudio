import { NextRequest } from "next/server";

/**
 * 同源代理 /demo/**（模板封面、示例素材、种子结果图）到 Java 后端。
 * 与 /api/** 一样在运行时读取 BACKEND_URL，避免 next.config.ts rewrites 在构建期固化目标地址。
 */
const BACKEND = process.env.BACKEND_URL ?? "http://localhost:8080";

async function proxy(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  const target = `${BACKEND}/demo/${path.map(encodeURIComponent).join("/")}`;
  let upstream: Response;
  try {
    upstream = await fetch(target, { cache: "no-store", signal: req.signal });
  } catch {
    return Response.json({ code: "UPSTREAM_UNAVAILABLE", message: "服务暂时不可用，请稍后重试" }, { status: 503 });
  }
  const headers = new Headers();
  for (const h of ["content-type", "cache-control", "etag", "last-modified"]) {
    const v = upstream.headers.get(h);
    if (v) headers.set(h, v);
  }
  headers.set("X-Content-Type-Options", "nosniff");
  return new Response(await upstream.arrayBuffer(), { status: upstream.status, headers });
}

export { proxy as GET, proxy as HEAD };
