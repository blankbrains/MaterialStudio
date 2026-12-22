import { NextRequest } from "next/server";

/**
 * 同源 BFF（运行时读取 BACKEND_URL）：
 * 浏览器请求 /api/** → 本 Route Handler → 转发到 Java 后端 ${BACKEND_URL}/api/**。
 *
 * 为什么不用 next.config.ts 的 rewrites 做代理：rewrites 的目标在 `next build` 时固化，
 * Docker 构建阶段拿不到运行时的容器内主机名（backend），镜像内会错误地指向 localhost。
 * Route Handler 在 Node 运行时读取 BACKEND_URL，`docker compose` 改环境变量即可生效。
 * 本 Handler 只做透传（Cookie / multipart / Set-Cookie / 状态码），不包含任何业务逻辑与持久化。
 */
const BACKEND = process.env.BACKEND_URL ?? "http://localhost:8080";

const FORWARD_REQUEST_HEADERS = [
  "cookie",
  "content-type",
  "accept",
  "authorization",
  "x-mock-token",
  "x-request-id",
];
const FORWARD_RESPONSE_HEADERS = [
  "content-type",
  "set-cookie",
  "cache-control",
  "x-trace-id",
  "content-disposition",
];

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
