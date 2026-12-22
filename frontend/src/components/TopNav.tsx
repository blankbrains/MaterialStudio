"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";

export function TopNav() {
  const pathname = usePathname() ?? "/";
  const router = useRouter();
  const user = useAuthStore((s) => s.user);
  const status = useAuthStore((s) => s.status);
  const logout = useAuthStore((s) => s.logout);
  const pendingCount = useTaskStore((s) => s.pendingIds().length);

  const navClass = (active: boolean) =>
    `px-3 py-1.5 rounded-lg text-sm transition-colors ${
      active ? "bg-card text-ink" : "text-muted hover:text-ink hover:bg-card"
    }`;

  async function handleLogout() {
    await logout();
    router.push("/login");
  }

  return (
    <header className="sticky top-0 z-40 border-b border-line bg-bg/90 backdrop-blur">
      <div className="mx-auto flex h-14 max-w-[1200px] items-center gap-4 px-4 sm:px-6">
        <Link href="/" className="flex items-center gap-2" aria-label="素材工坊 首页">
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-accent text-base font-bold text-accent-ink">
            素
          </span>
          <span className="text-base font-semibold tracking-tight">素材工坊</span>
          <span className="hidden text-xs text-dim sm:inline">Material Studio</span>
        </Link>

        <nav className="ml-2 flex items-center gap-1" aria-label="主导航">
          <Link href="/" className={navClass(pathname === "/" || pathname.startsWith("/templates"))}>
            模板
          </Link>
          <Link href="/tasks" className={navClass(pathname.startsWith("/tasks"))}>
            任务中心
            {pendingCount > 0 && (
              <span
                className="ml-1.5 inline-flex min-w-5 items-center justify-center rounded-full bg-accent px-1.5 text-xs font-semibold text-accent-ink"
                aria-label={`处理中 ${pendingCount} 个`}
              >
                {pendingCount}
              </span>
            )}
          </Link>
        </nav>

        <div className="ml-auto flex items-center gap-2 text-sm">
          {status === "loading" && <span className="text-dim">加载中…</span>}
          {status === "authenticated" && user && (
            <>
              <Link
                href="/account"
                className="flex items-center gap-2 rounded-lg px-2 py-1.5 text-muted transition-colors hover:bg-card hover:text-ink"
                aria-label="账号设置"
              >
                <span className="flex h-7 w-7 items-center justify-center rounded-full bg-accent text-xs font-bold text-accent-ink">
                  {user.displayName.slice(0, 1).toUpperCase()}
                </span>
                <span className="hidden sm:inline">{user.displayName}</span>
              </Link>
              <button
                type="button"
                onClick={handleLogout}
                className="rounded-lg px-3 py-1.5 text-muted transition-colors hover:bg-card hover:text-ink"
              >
                退出
              </button>
            </>
          )}
          {status === "anonymous" && (
            <Link href="/login" className="rounded-lg bg-accent px-3 py-1.5 font-medium text-accent-ink hover:bg-accent-hover">
              登录 / 注册
            </Link>
          )}
        </div>
      </div>
    </header>
  );
}
