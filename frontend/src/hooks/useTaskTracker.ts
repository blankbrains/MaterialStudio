import { useEffect, useRef } from "react";
import { api } from "@/lib/api";
import { ApiError, errorMessage, isAbortError } from "@/lib/errors";
import { nextPollDelay } from "@/lib/polling";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";

/**
 * 自动跟踪未完成任务：
 * - 只为 pendingIds 中的任务轮询；全部到达终态后停止（不再创建 timer）
 * - 每个任务独立捕获异常：查询异常只写 queryError，不把任务标为失败
 * - 连续异常时退避 1.5s -> 3s -> 5s；任一成功清零
 * - 卸载/切换用户（epoch 变化）时 abort + 丢弃迟到响应
 */
export function useTaskTracker(): void {
  const pendingKey = useTaskStore((s) => s.pendingIds().join(","));
  const epoch = useAuthStore((s) => s.epoch);
  const refreshNonce = useTaskStore((s) => s.refreshNonce);
  const failuresRef = useRef(0);

  useEffect(() => {
    const ids = pendingKey ? pendingKey.split(",").map(Number) : [];
    if (ids.length === 0) return;

    let stopped = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let inFlight = false;
    const ctrl = new AbortController();

    const tick = async () => {
      if (stopped || inFlight) return;
      inFlight = true;
      const store = useTaskStore.getState();
      const currentIds = store.pendingIds();
      let anyFailed = false;

      await Promise.allSettled(
        currentIds.map(async (id) => {
          try {
            const view = await api.getTask(id, { signal: ctrl.signal });
            if (stopped || epoch !== useAuthStore.getState().epoch) return;
            useTaskStore.getState().upsertFromServer(id, view);
          } catch (e) {
            if (isAbortError(e)) return;
            if (stopped || epoch !== useAuthStore.getState().epoch) return;
            if (e instanceof ApiError && e.status === 404) {
              useTaskStore.getState().markNotFound(id);
              return;
            }
            anyFailed = true;
            useTaskStore.getState().setQueryError(id, errorMessage(e));
          }
        }),
      );

      inFlight = false;
      if (stopped) return;
      failuresRef.current = anyFailed ? failuresRef.current + 1 : 0;
      if (useTaskStore.getState().pendingIds().length === 0) return;
      timer = setTimeout(tick, nextPollDelay(failuresRef.current));
    };

    void tick();

    return () => {
      stopped = true;
      if (timer !== undefined) clearTimeout(timer);
      ctrl.abort();
    };
  }, [pendingKey, epoch, refreshNonce]);
}
