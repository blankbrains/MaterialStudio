import { create } from "zustand";
import {
  mergeSnapshot,
  mergeTask,
  pendingTaskIds,
  type ClientTask,
  type TaskMap,
} from "@/lib/taskMerge";
import type { TaskView } from "@/types/api";

export interface TaskState {
  byId: TaskMap;
  order: number[];
  loaded: boolean;
  loading: boolean;
  listError: string | null;
  /** 手动刷新信号：递增后 useTaskTracker 依赖变化会立即 tick */
  refreshNonce: number;

  addOptimistic: (taskId: number, base: Partial<TaskView> & { templateId: string }) => void;
  upsertFromServer: (taskId: number, incoming: TaskView) => void;
  applySnapshot: (items: TaskView[]) => void;
  setQueryError: (taskId: number, message: string) => void;
  clearQueryError: (taskId: number) => void;
  markNotFound: (taskId: number) => void;
  setLoaded: (loaded: boolean) => void;
  setLoading: (loading: boolean) => void;
  setListError: (message: string | null) => void;
  requestRefresh: (taskId?: number) => void;
  pendingIds: () => number[];
  reset: () => void;
}

const initial = {
  byId: {} as TaskMap,
  order: [] as number[],
  loaded: false,
  loading: false,
  listError: null as string | null,
  refreshNonce: 0,
};

function sortIds(byId: TaskMap): number[] {
  return Object.values(byId)
    .sort((a, b) => {
      const ta = a.createdAt ? Date.parse(a.createdAt) : 0;
      const tb = b.createdAt ? Date.parse(b.createdAt) : 0;
      if (ta !== tb) return tb - ta;
      return b.id - a.id;
    })
    .map((t) => t.id);
}

export const useTaskStore = create<TaskState>((set, get) => ({
  ...initial,

  addOptimistic(taskId, base) {
    const now = new Date().toISOString();
    const optimistic: ClientTask = {
      id: taskId,
      templateId: base.templateId,
      templateTitle: base.templateTitle ?? null,
      templateCoverUrl: base.templateCoverUrl ?? null,
      status: base.status ?? "PENDING",
      currentStage: base.currentStage ?? "QUEUED",
      progress: base.progress ?? 0,
      promptText: base.promptText ?? null,
      resultUrl: null,
      failure: null,
      createdAt: base.createdAt ?? now,
      startedAt: null,
      finishedAt: null,
      queryError: null,
    };
    set((s) => {
      if (s.byId[taskId]) return s;
      const byId = { ...s.byId, [taskId]: optimistic };
      return { byId, order: sortIds(byId) };
    });
  },

  upsertFromServer(taskId, incoming) {
    set((s) => {
      const prev = s.byId[taskId];
      const merged = mergeTask(prev, incoming);
      // 若本地因 404 已标记 unavailable，且服务端又返回了任务（例如恢复），以服务端为准
      delete merged.unavailable;
      const byId = { ...s.byId, [taskId]: merged };
      return {
        byId,
        order: s.order.includes(taskId) ? s.order : sortIds(byId),
        refreshNonce: s.refreshNonce,
      };
    });
  },

  applySnapshot(items) {
    set((s) => {
      const { byId, order } = mergeSnapshot(s.byId, items);
      return { byId, order, loaded: true, loading: false, listError: null };
    });
  },

  setQueryError(taskId, message) {
    set((s) => {
      const t = s.byId[taskId];
      if (!t || t.unavailable) return s;
      return {
        byId: {
          ...s.byId,
          [taskId]: { ...t, queryError: { message, since: Date.now() } },
        },
      };
    });
  },

  clearQueryError(taskId) {
    set((s) => {
      const t = s.byId[taskId];
      if (!t || !t.queryError) return s;
      return { byId: { ...s.byId, [taskId]: { ...t, queryError: null } } };
    });
  },

  markNotFound(taskId) {
    set((s) => {
      const t = s.byId[taskId];
      if (!t) return s;
      return {
        byId: { ...s.byId, [taskId]: { ...t, unavailable: true, queryError: null } },
      };
    });
  },

  setLoaded(loaded) {
    set({ loaded });
  },
  setLoading(loading) {
    set({ loading });
  },
  setListError(message) {
    set({ listError: message, loading: false });
  },

  requestRefresh() {
    set((s) => ({ refreshNonce: s.refreshNonce + 1 }));
  },

  pendingIds() {
    const { byId, order } = get();
    return pendingTaskIds(byId, order);
  },

  reset() {
    set({ ...initial, refreshNonce: get().refreshNonce + 1 });
  },
}));
