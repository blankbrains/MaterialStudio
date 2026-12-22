"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { errorMessage } from "@/lib/errors";
import { useAuthStore } from "@/stores/authStore";

function LoginForm() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const redirect = searchParams?.get("redirect") || "/";
  const login = useAuthStore((s) => s.login);

  const [mode, setMode] = useState<"login" | "register">("login");
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function doLogin(u: string, p: string) {
    setBusy(true);
    setError(null);
    try {
      await login(u, p);
      router.push(redirect);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (busy) return;
    if (mode === "register") {
      setBusy(true);
      setError(null);
      try {
        const { api } = await import("@/lib/api");
        await api.register(username.trim(), password, displayName.trim() || undefined);
        await login(username.trim(), password);
        router.push(redirect);
      } catch (err) {
        setError(errorMessage(err));
      } finally {
        setBusy(false);
      }
      return;
    }
    await doLogin(username.trim(), password);
  }

  return (
    <div className="mx-auto grid max-w-4xl gap-8 py-6 md:grid-cols-2 md:items-center">
      <div className="space-y-3">
        <p className="inline-flex rounded-full border border-accent/40 bg-accent/10 px-3 py-1 text-xs text-accent">
          全栈开发笔试演示 · 素材制作
        </p>
        <h1 className="text-3xl font-semibold tracking-tight">
          上传图片，<br />
          让灵感变成<br />
          <span className="text-accent">一张作品。</span>
        </h1>
        <p className="text-sm leading-relaxed text-muted">
          浏览模板、上传素材、提交制作任务；后台按「素材检查 → 模拟生成 → 结果整理」异步执行，期间可以继续使用网站，完成后在任务中心查看结果。
        </p>
        <ul className="space-y-1.5 pt-2 text-sm text-muted">
          <li>· 演示账号：<code className="rounded bg-card px-1.5 py-0.5 text-ink">demo</code> / <code className="rounded bg-card px-1.5 py-0.5 text-ink">demo123456</code></li>
          <li>· 已预置 4 条历史任务（3 成功 + 1 失败），可观察刷新恢复</li>
          <li>· 不调用真实 AI 服务，制作过程由可控模拟器完成</li>
        </ul>
      </div>

      <div className="rounded-2xl border border-line bg-card p-5 sm:p-6">
        <div className="mb-4 flex gap-1 rounded-xl bg-bg-elev p-1" role="tablist" aria-label="登录或注册">
          {(["login", "register"] as const).map((m) => (
            <button
              key={m}
              type="button"
              role="tab"
              aria-selected={mode === m}
              onClick={() => {
                setMode(m);
                setError(null);
              }}
              className={`flex-1 rounded-lg px-3 py-2 text-sm transition-colors ${
                mode === m ? "bg-card font-medium text-ink shadow" : "text-muted hover:text-ink"
              }`}
            >
              {m === "login" ? "登录" : "注册"}
            </button>
          ))}
        </div>

        <form onSubmit={handleSubmit} className="space-y-3.5" noValidate>
          <div>
            <label htmlFor="username" className="mb-1.5 block text-sm font-medium">
              用户名
            </label>
            <input
              id="username"
              name="username"
              autoComplete="username"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="3-32 位字母、数字或下划线"
              className="w-full rounded-xl border border-line bg-bg-elev px-3.5 py-2.5 text-sm placeholder:text-dim focus:border-accent focus:outline-none"
              required
            />
          </div>
          {mode === "register" && (
            <div>
              <label htmlFor="displayName" className="mb-1.5 block text-sm font-medium">
                昵称（可选）
              </label>
              <input
                id="displayName"
                name="displayName"
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value.slice(0, 32))}
                className="w-full rounded-xl border border-line bg-bg-elev px-3.5 py-2.5 text-sm placeholder:text-dim focus:border-accent focus:outline-none"
              />
            </div>
          )}
          <div>
            <label htmlFor="password" className="mb-1.5 block text-sm font-medium">
              密码
            </label>
            <input
              id="password"
              name="password"
              type="password"
              autoComplete={mode === "login" ? "current-password" : "new-password"}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={mode === "register" ? "至少 8 位" : "请输入密码"}
              className="w-full rounded-xl border border-line bg-bg-elev px-3.5 py-2.5 text-sm placeholder:text-dim focus:border-accent focus:outline-none"
              required
            />
          </div>

          {error && (
            <p role="alert" className="rounded-lg border border-danger/30 bg-danger/10 px-3 py-2 text-sm text-danger">
              {error}
            </p>
          )}

          <button
            type="submit"
            disabled={busy || !username.trim() || !password}
            className="h-11 w-full rounded-xl bg-accent text-sm font-semibold text-accent-ink hover:bg-accent-hover disabled:cursor-not-allowed disabled:opacity-45"
          >
            {busy ? "请稍候…" : mode === "login" ? "登录" : "注册并登录"}
          </button>
        </form>

        <div className="my-4 flex items-center gap-3 text-xs text-dim">
          <span className="h-px flex-1 bg-line" />
          或
          <span className="h-px flex-1 bg-line" />
        </div>

        <button
          type="button"
          disabled={busy}
          onClick={() => void doLogin("demo", "demo123456")}
          className="h-11 w-full rounded-xl border border-line text-sm font-medium text-ink hover:border-white/25 disabled:opacity-50"
        >
          使用演示账号一键登录
        </button>

        <p className="mt-4 text-center text-xs text-dim">
          <Link href="/" className="hover:text-muted">
            先随便看看模板 →
          </Link>
        </p>
      </div>
    </div>
  );
}

export default function LoginPage() {
  return (
    <Suspense fallback={<div className="py-16 text-center text-sm text-muted">加载中…</div>}>
      <LoginForm />
    </Suspense>
  );
}
