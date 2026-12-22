"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { EmptyState } from "@/components/EmptyState";
import { formatDateTime } from "@/lib/labels";
import { useAuthStore } from "@/stores/authStore";

/** 账号设置（参考 UI-04 的布局：账号信息卡 + 设置项列表 + 危险操作区） */
export default function AccountPage() {
  const router = useRouter();
  const user = useAuthStore((s) => s.user);
  const status = useAuthStore((s) => s.status);
  const logout = useAuthStore((s) => s.logout);

  if (status === "loading") {
    return <div className="py-16 text-center text-sm text-muted">加载中…</div>;
  }
  if (!user) {
    return (
      <EmptyState
        title="你还没有登录"
        description="登录后可查看账号信息与个人任务记录。"
        actionHref="/login?redirect=/account"
        actionLabel="去登录"
      />
    );
  }

  const initial = user.displayName.slice(0, 1).toUpperCase();

  return (
    <div className="mx-auto max-w-2xl space-y-4">
      <h1 className="text-2xl font-semibold tracking-tight">账号设置</h1>

      <section className="rounded-2xl border border-line bg-card p-5" aria-label="账号信息">
        <div className="flex items-center gap-4">
          <span className="flex h-16 w-16 shrink-0 items-center justify-center rounded-full bg-accent text-2xl font-bold text-accent-ink" aria-hidden>
            {initial}
          </span>
          <div className="min-w-0">
            <p className="truncate text-lg font-semibold">{user.displayName}</p>
            <p className="truncate text-sm text-muted">@{user.username}</p>
          </div>
        </div>
        <dl className="mt-5 space-y-3 border-t border-line pt-4 text-sm">
          <div className="flex items-center justify-between gap-4">
            <dt className="text-muted">邮箱</dt>
            <dd className="text-dim">未绑定（演示环境）</dd>
          </div>
          <div className="flex items-center justify-between gap-4">
            <dt className="text-muted">注册时间</dt>
            <dd className="text-ink/90">{formatDateTime(user.createdAt)}</dd>
          </div>
          <div className="flex items-center justify-between gap-4">
            <dt className="text-muted">登录方式</dt>
            <dd className="text-ink/90">用户名 + 密码（JWT HttpOnly Cookie）</dd>
          </div>
        </dl>
      </section>

      <section className="divide-y divide-line overflow-hidden rounded-2xl border border-line bg-card" aria-label="更多设置">
        <Link href="/tasks" className="flex items-center justify-between gap-4 px-5 py-4 text-sm transition-colors hover:bg-card-hover">
          <span className="flex items-center gap-3">
            <span aria-hidden className="text-muted">▤</span>
            我的任务记录
          </span>
          <span aria-hidden className="text-dim">›</span>
        </Link>
        {[
          { label: "服务条款", hint: "占位入口" },
          { label: "隐私政策", hint: "占位入口" },
          { label: "订阅说明", hint: "占位入口" },
        ].map((item) => (
          <div
            key={item.label}
            aria-disabled="true"
            title="演示环境暂不提供"
            className="flex cursor-not-allowed items-center justify-between gap-4 px-5 py-4 text-sm text-muted"
          >
            <span className="flex items-center gap-3">
              <span aria-hidden className="text-dim">▢</span>
              {item.label}
            </span>
            <span className="text-xs text-dim">{item.hint}</span>
          </div>
        ))}
      </section>

      <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-line bg-card p-5">
        <div>
          <p className="text-sm font-medium">退出登录</p>
          <p className="mt-0.5 text-xs text-muted">退出后当前账号的任务将不再可见，切换到新账号会清理本地任务状态。</p>
        </div>
        <button
          type="button"
          onClick={async () => {
            await logout();
            router.push("/login");
          }}
          className="rounded-lg border border-line px-4 py-2 text-sm text-ink hover:border-white/25"
        >
          退出登录
        </button>
      </section>

      <section className="rounded-2xl border border-danger/20 bg-card p-5" aria-label="危险操作">
        <div className="flex items-center justify-between gap-3">
          <p className="text-sm font-medium text-danger">删除账号</p>
          <span className="rounded-full border border-line px-2 py-0.5 text-[11px] text-dim">演示环境未开放</span>
        </div>
        <p className="mt-1.5 text-xs text-muted">
          删除账号属于题外功能，当前版本不提供；如需体验数据隔离，请注册一个新账号或使用另一个演示账号 alice / alice123456。
        </p>
      </section>
    </div>
  );
}
