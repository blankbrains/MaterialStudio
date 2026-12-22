import { beforeEach, describe, expect, it } from "vitest";
import { useTaskStore } from "./taskStore";
import type { TaskView } from "@/types/api";

function view(over: Partial<TaskView> = {}): TaskView {
  return {
    id: 1,
    templateId: "demo-postcard",
    templateTitle: "旅行明信片",
    templateCoverUrl: null,
    status: "PROCESSING",
    currentStage: "ASSET_CHECK",
    progress: 10,
    promptText: null,
    resultUrl: null,
    failure: null,
    createdAt: "2026-12-22T10:00:00+08:00",
    startedAt: null,
    finishedAt: null,
    ...over,
  };
}

beforeEach(() => {
  useTaskStore.getState().reset();
});

describe("taskStore", () => {
  it("FE-U-19 addOptimistic 插入新任务并保持顺序", () => {
    const s = useTaskStore.getState();
    s.addOptimistic(10, { templateId: "demo-postcard", createdAt: "2026-12-22T10:00:00+08:00" });
    s.addOptimistic(11, { templateId: "demo-postcard", createdAt: "2026-12-22T10:01:00+08:00" });
    const st = useTaskStore.getState();
    expect(st.byId[10].status).toBe("PENDING");
    expect(st.byId[10].currentStage).toBe("QUEUED");
    expect(st.order).toEqual([11, 10]);
    expect(st.pendingIds()).toEqual([11, 10]);
  });

  it("FE-U-20 多任务独立更新，一个失败不影响另一个", () => {
    const s = useTaskStore.getState();
    s.addOptimistic(1, { templateId: "a", createdAt: "2026-12-22T10:00:00+08:00" });
    s.addOptimistic(2, { templateId: "b", createdAt: "2026-12-22T10:01:00+08:00" });
    s.upsertFromServer(1, view({ id: 1, status: "FAILED", currentStage: "GENERATE", failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" } }));
    s.upsertFromServer(2, view({ id: 2, status: "PROCESSING", currentStage: "GENERATE", progress: 35 }));
    const st = useTaskStore.getState();
    expect(st.byId[1].status).toBe("FAILED");
    expect(st.byId[2].status).toBe("PROCESSING");
    expect(st.byId[2].failure).toBeNull();
    expect(st.pendingIds()).toEqual([2]);
  });

  it("FE-U-21 一个任务的 queryError 不串扰其他任务", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, status: "PROCESSING" }));
    s.upsertFromServer(2, view({ id: 2, status: "PROCESSING" }));
    s.setQueryError(1, "服务暂时不可用");
    const st = useTaskStore.getState();
    expect(st.byId[1].queryError?.message).toBe("服务暂时不可用");
    expect(st.byId[1].status).toBe("PROCESSING"); // 不改任务状态
    expect(st.byId[1].failure).toBeNull();
    expect(st.byId[2].queryError ?? null).toBeNull();
  });

  it("FE-U-21b setQueryError 不清除已完成任务", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/r" }));
    s.setQueryError(1, "服务暂时不可用");
    const st = useTaskStore.getState();
    expect(st.byId[1].status).toBe("SUCCEEDED");
    expect(st.byId[1].resultUrl).toBe("/r");
  });

  it("FE-U-22 markNotFound 后移出 pendingIds 且不标 FAILED", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(5, view({ id: 5, status: "PROCESSING" }));
    s.markNotFound(5);
    const st = useTaskStore.getState();
    expect(st.byId[5].unavailable).toBe(true);
    expect(st.byId[5].status).toBe("PROCESSING");
    expect(st.pendingIds()).toEqual([]);
  });

  it("FE-U-23 多次 upsert 不改变 order 顺序", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, createdAt: "2026-12-22T10:00:00+08:00" }));
    s.upsertFromServer(2, view({ id: 2, createdAt: "2026-12-22T10:05:00+08:00" }));
    s.upsertFromServer(3, view({ id: 3, createdAt: "2026-12-22T10:02:00+08:00" }));
    s.upsertFromServer(2, view({ id: 2, status: "PROCESSING", currentStage: "GENERATE", createdAt: "2026-12-22T10:05:00+08:00" }));
    const st = useTaskStore.getState();
    expect(st.order).toEqual([2, 3, 1]);
  });

  it("clearQueryError 仅清除指定任务的异常", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1 }));
    s.upsertFromServer(2, view({ id: 2 }));
    s.setQueryError(1, "x");
    s.setQueryError(2, "y");
    s.clearQueryError(1);
    const st = useTaskStore.getState();
    expect(st.byId[1].queryError).toBeNull();
    expect(st.byId[2].queryError?.message).toBe("y");
  });

  it("FE-U-13 reset 清空全部状态", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1 }));
    s.setQueryError(1, "x");
    s.setListError("boom");
    s.reset();
    const st = useTaskStore.getState();
    expect(st.byId).toEqual({});
    expect(st.order).toEqual([]);
    expect(st.loaded).toBe(false);
    expect(st.listError).toBeNull();
  });

  it("FE-U-24 查询异常后服务端正常快照到达：清除 queryError 且状态推进", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, status: "PROCESSING", currentStage: "ASSET_CHECK", progress: 10 }));
    s.setQueryError(1, "状态暂时无法更新");
    s.upsertFromServer(1, view({ id: 1, status: "PROCESSING", currentStage: "GENERATE", progress: 35 }));
    const st = useTaskStore.getState();
    expect(st.byId[1].queryError).toBeNull();
    expect(st.byId[1].currentStage).toBe("GENERATE");
  });

  it("终态任务 reach SUCCEEDED 后 pendingIds 移除，run 后又被旧快照覆盖无效", () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, status: "PROCESSING", progress: 35 }));
    s.upsertFromServer(1, view({ id: 1, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/1" }));
    expect(s.pendingIds()).toEqual([]);
    s.upsertFromServer(1, view({ id: 1, status: "PROCESSING", currentStage: "FINALIZE", progress: 80 }));
    expect(useTaskStore.getState().byId[1].status).toBe("SUCCEEDED");
  });
});
