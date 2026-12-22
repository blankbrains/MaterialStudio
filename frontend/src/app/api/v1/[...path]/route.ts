// 保留此目录：BFF 可选实现
import { NextRequest } from "next/server";

/**
 * 可选 BFF：把 /api/v1/** 显式转发到 Java 后端 /api/**。
 * 默认链路：next.config.ts 的 rewrite 将 /api/** 直接代理到 BACKEND_URL/api/**（同源 Cookie 透传），
 * 该 Route Handler 保留为等价的手动代理实现，便于在不依赖 rewrite 的环境（如自建网关）中替换使用。
 */
const BACKEND = process.env.BACKEND_URL ?? "http://localhost:8080";

const FORWARD_REQUEST_HEADERS = ["cookie", "content-type", "accept", "authorization", "x-mock-token", "x-request-id"];
const FORWARD_RESPONSE_HEADERS = ["content-type", "set-cookie", "cache-control", "x-trace-id", "content-disposition"];

async function proxy(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  const url = new URL(req.url);
  const target = `${BACKEND}/api/${path.join("/")}${url.search}`;

  const headers = new Headers();
  for (const h of FORWARD_REQUEST_HEADERS) {
    const v = req.headers.get(h);
    if (v) headers.set(h, v);
  }

  let body: BodyInit | undefined;
  if (req.method !== "GET" && req.method !== "HEAD") {
    const contentType = req.headers.get("content-type") ?? "";
    body = contentType.includes("multipart/form-data") ? await req.arrayBuffer() : await req.text();
  }

  let upstream: Response;
  try {
    upstream = await fetch(target, {
      method: req.method,
      headers,
      body,
      redirect: "manual",
      cache: "no-store",
      signal: req.signal,
    });
  } catch {
    return Response.json(
      { code: "UPSTREAM_UNAVAILABLE", message: "服务暂时不可用，请稍后重试" },
      { status: 503 },
    );
  }

  const resHeaders = new Headers();
  for (const h of FORWARD_RESPONSE_HEADERS) {
    if (h === "set-cookie") {
      const cookies = upstream.headers.getSetCookie?.() ?? [];
      for (const c of cookies) resHeaders.append("set-cookie", c);
    } else {
      const v = upstream.headers.get(h);
      if (v) resHeaders.set(h, v);
    }
  }
  return new Response(await upstream.arrayBuffer(), { status: upstream.status, headers: resHeaders });
}

export { proxy as GET, proxy as POST, proxy as PUT, proxy as DELETE, proxy as PATCH };
