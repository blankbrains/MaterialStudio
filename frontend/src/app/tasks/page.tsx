"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { EmptyState } from "@/components/EmptyState";
import { ErrorState } from "@/components/ErrorState";
import { SkeletonGrid } from "@/components/Skeleton";
import { TaskCard } from "@/components/TaskCard";
import { api } from "@/lib/api";
import { errorMessage } from "@/lib/errors";
import { isTerminal } from "@/lib/taskMerge";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";

type Filter = "ALL" | "ACTIVE" | "SUCCEEDED" | "FAILED";

const FILTER_LABEL: Record<Filter, string> = {
  ALL: "全部",
  ACTIVE: "处理中",
  SUCCEEDED: "成功",
  FAILED: "失败",
};

export default function TasksPage() {
  const authStatus = useAuthStore((s) => s.status);
  const byId = useTaskStore((s) => s.byId);
  const order = useTaskStore((s) => s.order);
  const loaded = useTaskStore((s) => s.loaded);
  const loading = useTaskStore((s) => s.loading);
  const listError = useTaskStore((s) => s.listError);
  const applySnapshot = useTaskStore((s) => s.applySnapshot);
  const setLoading = useTaskStore((s) => s.setLoading);
  const setListError = useTaskStore((s) => s.setListError);
  const requestRefresh = useTaskStore((s) => s.requestRefresh);

  const [filter, setFilter] = useState<Filter>("ALL");
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState(0);
  const [hasNext, setHasNext] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);

  const loadFirstPage = useCallback(
    (signal?: AbortSignal) => {
      setLoading(true);
      api
        .listTasks({ page: 0, size: 20 }, signal)
        .then((res) => {
          applySnapshot(res.items);
          setPage(0);
          setTotal(res.total);
          setHasNext(res.hasNext);
        })
        .catch((e) => {
          if (signal?.aborted) return;
          setListError(errorMessage(e));
        });
    },
    [applySnapshot, setLoading, setListError],
  );

  // 进入页面：仅当尚未加载或数据为空时拉取首屏；已加载则由 Provider 的首次拉取覆盖
  useEffect(() => {
    if (authStatus !== "authenticated") return;
    if (loaded) return;
    const ctrl = new AbortController();
    loadFirstPage(ctrl.signal);
    return () => ctrl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [authStatus, loaded]);

  const loadMore = async () => {
    setLoadingMore(true);
    try {
      const res = await api.listTasks({ page: page + 1, size: 20 });
      applySnapshot(res.items);
      setPage(page + 1);
      setTotal(res.total);
      setHasNext(res.hasNext);
    } catch (e) {
      setListError(errorMessage(e));
    } finally {
      setLoadingMore(false);
    }
  };

  const tasks = useMemo(() => order.map((id) => byId[id]).filter(Boolean), [order, byId]);
  const filtered = useMemo(() => {
    if (filter === "ALL") return tasks;
    if (filter === "ACTIVE") return tasks.filter((t) => !isTerminal(t.status) && !t.unavailable);
    return tasks.filter((t) => t.status === filter);
  }, [tasks, filter]);

  const counts = useMemo(
    () => ({
      ALL: tasks.length,
      ACTIVE: tasks.filter((t) => !isTerminal(t.status) && !t.unavailable).length,
      SUCCEEDED: tasks.filter((t) => t.status === "SUCCEEDED").length,
      FAILED: tasks.filter((t) => t.status === "FAILED").length,
    }),
    [tasks],
  );

  if (authStatus === "loading") {
    return (
      <div className="space-y-4" aria-busy="true">
        <div className="ms-skeleton h-7 w-32 rounded" />
        <SkeletonGrid count={6} />
      </div>
    );
  }

  if (authStatus === "anonymous") {
    return (
      <EmptyState
        title="登录后查看你的任务记录"
        description="任务中心展示你在每个模板下的制作进度、结果与失败原因。"
        actionHref="/login?redirect=/tasks"
        actionLabel="去登录"
      />
    );
  }

  return (
    <div className="space-y-5">
      <section className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">任务中心</h1>
          <p className="mt-1 text-sm text-muted">
            共 {total || tasks.length} 条记录 · 处理中的任务会自动更新，完成后停止轮询
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            requestRefresh();
            loadFirstPage();
          }}
          className="rounded-lg border border-line px-3 py-1.5 text-sm text-muted hover:border-white/20 hover:text-ink"
        >
          刷新列表
        </button>
      </section>

      <div className="flex flex-wrap items-center gap-2" role="tablist" aria-label="任务状态筛选">
        {(Object.keys(FILTER_LABEL) as Filter[]).map((f) => (
          <button
            key={f}
            type="button"
            role="tab"
            aria-selected={filter === f}
            onClick={() => setFilter(f)}
            className={`rounded-full px-3.5 py-1.5 text-sm transition-colors ${
              filter === f ? "bg-card font-medium text-ink ring-1 ring-white/15" : "text-muted hover:bg-card/70 hover:text-ink"
            }`}
          >
            {FILTER_LABEL[f]}
            <span className="ml-1.5 text-xs text-dim">{counts[f]}</span>
          </button>
        ))}
      </div>

      {loading && !loaded && <SkeletonGrid count={6} />}

      {!loading && listError && tasks.length === 0 && (
        <ErrorState title="任务列表加载失败" message={listError} onRetry={() => loadFirstPage()} />
      )}

      {loaded && filtered.length === 0 && (
        <EmptyState
          title={tasks.length === 0 ? "还没有制作任务" : "该筛选下暂无任务"}
          description={tasks.length === 0 ? "去模板广场挑一个模板，上传图片开始制作吧。" : "切换到其它状态查看。"}
          actionHref={tasks.length === 0 ? "/" : undefined}
          actionLabel={tasks.length === 0 ? "浏览模板" : undefined}
        />
      )}

      {filtered.length > 0 && (
        <>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3" data-testid="task-grid">
            {filtered.map((t) => (
              <TaskCard key={t.id} task={t} onRetry={(id) => requestRefresh(id)} />
            ))}
          </div>
          <div className="flex justify-center pt-2">
            {hasNext ? (
              <button
                type="button"
                onClick={loadMore}
                disabled={loadingMore}
                className="rounded-lg border border-line px-4 py-2 text-sm text-muted hover:border-white/20 hover:text-ink disabled:opacity-50"
              >
                {loadingMore ? "加载中…" : "加载更多"}
              </button>
            ) : (
              <Link href="/" className="rounded-lg border border-line px-4 py-2 text-sm text-muted hover:border-white/20 hover:text-ink">
                继续制作新任务
              </Link>
            )}
          </div>
        </>
      )}
    </div>
  );
}
