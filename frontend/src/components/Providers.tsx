"use client";

import { useEffect, type ReactNode } from "react";
import { api } from "@/lib/api";
import { errorMessage } from "@/lib/errors";
import { useTaskTracker } from "@/hooks/useTaskTracker";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";

function TasksBootstrap({ children }: { children: ReactNode }) {
  const userId = useAuthStore((s) => (s.user ? s.user.id : null));
  const epoch = useAuthStore((s) => s.epoch);
  const applySnapshot = useTaskStore((s) => s.applySnapshot);
  const setLoading = useTaskStore((s) => s.setLoading);
  const setListError = useTaskStore((s) => s.setListError);
  const reset = useTaskStore((s) => s.reset);

  // 登录用户：拉取第一页历史并与本地合并（刷新恢复）；匿名：清空
  useEffect(() => {
    if (userId == null) {
      reset();
      return;
    }
    const ctrl = new AbortController();
    const currentEpoch = epoch;
    setLoading(true);
    api
      .listTasks({ page: 0, size: 20 }, ctrl.signal)
      .then((page) => {
        if (useAuthStore.getState().epoch !== currentEpoch) return;
        applySnapshot(page.items);
      })
      .catch((e) => {
        if (ctrl.signal.aborted) return;
        if (useAuthStore.getState().epoch !== currentEpoch) return;
        setListError(errorMessage(e));
      });
    return () => ctrl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [userId, epoch]);

  useTaskTracker();
  return <>{children}</>;
}

export function Providers({ children }: { children: ReactNode }) {
  const bootstrap = useAuthStore((s) => s.bootstrap);
  useEffect(() => {
    void bootstrap();
  }, [bootstrap]);

  return <TasksBootstrap>{children}</TasksBootstrap>;
}
