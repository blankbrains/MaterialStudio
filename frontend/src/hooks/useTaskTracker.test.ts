import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ApiError } from "@/lib/errors";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";
import type { TaskView } from "@/types/api";

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return {
    ...actual,
    api: {
      ...actual.api,
      getTask: vi.fn(),
    },
  };
});

const getTask = vi.mocked(api.getTask);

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

async function flush(ms = 0) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

// 动态 import 以便 vi.mock 生效
let useTaskTracker: typeof import("./useTaskTracker").useTaskTracker;

beforeEach(async () => {
  vi.useFakeTimers();
  getTask.mockReset();
  useTaskStore.getState().reset();
  useAuthStore.setState({ user: { id: 1, username: "demo", displayName: "演示用户", createdAt: null }, status: "authenticated", epoch: 0 });
  ({ useTaskTracker } = await import("./useTaskTracker"));
});

afterEach(() => {
  vi.useRealTimers();
});

describe("useTaskTracker", () => {
  it("FE-H-01 没有未完成任务时不轮询", async () => {
    renderHook(() => useTaskTracker());
    await flush(10_000);
    expect(getTask).not.toHaveBeenCalled();
  });

  it("FE-H-02 未完成任务轮询直到终态，完成后停止", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PENDING", currentStage: "QUEUED", progress: 0 }));
    getTask
      .mockResolvedValueOnce(view({ status: "PROCESSING", currentStage: "ASSET_CHECK", progress: 10 }))
      .mockResolvedValueOnce(view({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 }))
      .mockResolvedValueOnce(view({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/1" }));

    renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask).toHaveBeenCalledTimes(1);
    expect(useTaskStore.getState().byId[1].currentStage).toBe("ASSET_CHECK");

    await flush(1500);
    expect(getTask).toHaveBeenCalledTimes(2);
    expect(useTaskStore.getState().byId[1].currentStage).toBe("GENERATE");

    await flush(1500);
    expect(getTask).toHaveBeenCalledTimes(3);
    expect(useTaskStore.getState().byId[1].status).toBe("SUCCEEDED");

    await flush(15_000);
    expect(getTask).toHaveBeenCalledTimes(3); // 终态后不再轮询
  });

  it("FE-H-03 全部任务完成后无残留 timer", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PENDING", currentStage: "QUEUED", progress: 0 }));
    getTask.mockResolvedValue(view({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/r" }));
    renderHook(() => useTaskTracker());
    await flush(0);
    await flush(15_000);
    expect(getTask).toHaveBeenCalledTimes(1);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("FE-H-04 多任务各自独立：一个异常不影响另一个，且完成的停止查询", async () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, view({ id: 1, createdAt: "2026-12-22T10:00:00+08:00" }));
    s.upsertFromServer(2, view({ id: 2, createdAt: "2026-12-22T10:01:00+08:00" }));

    let failTask2 = true;
    getTask.mockImplementation(async (id: number) => {
      if (id === 1) return view({ id: 1, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/1" });
      if (failTask2) throw new ApiError(503, "UPSTREAM_UNAVAILABLE", "服务暂时不可用");
      return view({ id: 2, status: "PROCESSING", currentStage: "GENERATE", progress: 35 });
    });

    renderHook(() => useTaskTracker());
    await flush(0);
    await flush(0); // 任务 1 到达终态后 pendingKey 变化触发立即重查（只查任务 2）
    expect(useTaskStore.getState().byId[1].status).toBe("SUCCEEDED");
    expect(useTaskStore.getState().byId[2].queryError?.message).toBe("服务暂时不可用");
    expect(useTaskStore.getState().byId[2].status).toBe("PROCESSING"); // 查询异常不标失败

    failTask2 = false;
    await flush(5000); // 连续异常已退避到 5s；下一次查询成功后清除 queryError
    expect(useTaskStore.getState().byId[2].queryError).toBeNull();
    expect(useTaskStore.getState().byId[2].currentStage).toBe("GENERATE");
    // 任务 1 到达终态后不再被查询
    expect(getTask.mock.calls.filter((c) => c[0] === 1)).toHaveLength(1);
  });

  it("FE-H-05 查询异常不把任务标记为 FAILED，保留已有阶段", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 }));
    getTask.mockRejectedValue(new ApiError(503, "UPSTREAM_UNAVAILABLE", "服务暂时不可用"));

    renderHook(() => useTaskTracker());
    await flush(0);

    const t = useTaskStore.getState().byId[1];
    expect(t.status).toBe("PROCESSING");
    expect(t.failure).toBeNull();
    expect(t.currentStage).toBe("GENERATE");
    expect(t.queryError?.message).toBe("服务暂时不可用");
  });

  it("FE-H-06 连续查询异常退避 1.5s -> 3s -> 5s，恢复后回到 1.5s", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    const callTimes: number[] = [];
    let now = 0;
    vi.spyOn(Date, "now").mockImplementation(() => now);
    let fail = true;
    getTask.mockImplementation(async () => {
      callTimes.push(now);
      if (fail) throw new ApiError(503, "X", "暂时不可用");
      return view({ status: "PROCESSING", currentStage: "GENERATE" });
    });

    renderHook(() => useTaskTracker());
    await flush(0); // t=0, 失败 #1 → 下一次 3s 后
    now += 3000;
    await flush(3000); // t=3000, 失败 #2 → 下一次 5s 后
    now += 5000;
    await flush(5000); // t=8000, 失败 #3 → 下一次 5s 后
    now += 5000;
    await flush(5000); // t=13000
    expect(callTimes).toEqual([0, 3000, 8000, 13000]);

    fail = false;
    now += 5000;
    await flush(5000); // t=18000 成功 → 下一次 1.5s 后
    now += 1500;
    await flush(1500); // t=19500
    expect(callTimes[callTimes.length - 1]).toBe(19500);
  });

  it("FE-H-07 404 视为记录不可用：移出轮询且不标 FAILED", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    getTask.mockRejectedValue(new ApiError(404, "TASK_NOT_FOUND", "任务不存在"));

    renderHook(() => useTaskTracker());
    await flush(0);

    const t = useTaskStore.getState().byId[1];
    expect(t.unavailable).toBe(true);
    expect(t.status).toBe("PROCESSING");
    expect(useTaskStore.getState().pendingIds()).toEqual([]);
    await flush(10_000);
    expect(getTask).toHaveBeenCalledTimes(1);
  });

  it("FE-H-08 轮询中新增任务：下一轮会被查询", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ id: 1, status: "PROCESSING", createdAt: "2026-12-22T10:00:00+08:00" }));
    getTask.mockImplementation(async (id: number) => view({ id, status: "PROCESSING", currentStage: "GENERATE" }));
    renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask.mock.calls.map((c) => c[0])).toEqual([1]);

    act(() => {
      useTaskStore.getState().addOptimistic(2, { templateId: "demo-xmas-card" });
    });
    await flush(0); // effect 重启，立即 tick
    const ids = new Set(getTask.mock.calls.map((c) => c[0]));
    expect(ids.has(1)).toBe(true);
    expect(ids.has(2)).toBe(true);
  });

  it("FE-H-09 卸载后停止轮询并 abort", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    let capturedSignal: AbortSignal | undefined;
    getTask.mockImplementation(async (_id, options) => {
      capturedSignal = options?.signal;
      return view({ status: "PROCESSING", currentStage: "GENERATE" });
    });
    const { unmount } = renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask).toHaveBeenCalledTimes(1);
    expect(capturedSignal?.aborted).toBe(false);

    unmount();
    expect(capturedSignal?.aborted).toBe(true);
    await flush(15_000);
    expect(getTask).toHaveBeenCalledTimes(1);
  });

  it("FE-H-10 切换用户（epoch 变化）：旧请求迟到响应被丢弃且停止旧任务轮询", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ id: 1, status: "PROCESSING" }));
    let resolveOld!: (v: TaskView) => void;
    const oldPromise = new Promise<TaskView>((res) => {
      resolveOld = res;
    });
    getTask.mockImplementationOnce(() => oldPromise);

    const { unmount } = renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask).toHaveBeenCalledTimes(1);

    // 模拟退出/切换用户：epoch 递增 + store 清空
    act(() => {
      useAuthStore.setState({ user: null, status: "anonymous", epoch: 1 });
      useTaskStore.getState().reset();
    });
    await flush(0);

    // 旧请求此时才返回
    await act(async () => {
      resolveOld(view({ id: 1, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/r" }));
      await Promise.resolve();
    });
    expect(useTaskStore.getState().byId[1]).toBeUndefined();
    await flush(10_000);
    expect(getTask).toHaveBeenCalledTimes(1);
    unmount();
  });

  it("FE-H-11 慢响应乱序：迟到的 PROCESSING 不覆盖已到达的 SUCCEEDED", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    getTask.mockResolvedValueOnce(view({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/1" }));
    renderHook(() => useTaskTracker());
    await flush(0);
    expect(useTaskStore.getState().byId[1].status).toBe("SUCCEEDED");

    // 模拟一个迟到的旧快照直接进入 store
    act(() => {
      useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING", currentStage: "FINALIZE", progress: 80 }));
    });
    expect(useTaskStore.getState().byId[1].status).toBe("SUCCEEDED");
    expect(useTaskStore.getState().byId[1].resultUrl).toBe("/api/files/results/1");
  });

  it("FE-H-12 手动重试：requestRefresh 立即触发一次查询", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    getTask.mockResolvedValue(view({ status: "PROCESSING", currentStage: "GENERATE" }));
    renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask).toHaveBeenCalledTimes(1);

    act(() => {
      useTaskStore.getState().requestRefresh(1);
    });
    await flush(0);
    expect(getTask.mock.calls.length).toBeGreaterThanOrEqual(2);
  });

  it("FE-H-13 同 tick 不重入：上一次请求未返回时不并发发起第二次查询", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    let resolve!: (v: TaskView) => void;
    getTask.mockImplementation(() => new Promise<TaskView>((res) => { resolve = res; }));
    renderHook(() => useTaskTracker());
    await flush(0);
    expect(getTask).toHaveBeenCalledTimes(1);

    await flush(1600); // 定时器到点但上次仍在途
    expect(getTask).toHaveBeenCalledTimes(1);

    await act(async () => {
      resolve(view({ status: "PROCESSING", currentStage: "GENERATE" }));
      await Promise.resolve();
    });
    await flush(1600);
    expect(getTask).toHaveBeenCalledTimes(2);
  });

  it("FE-H-14 非 ApiError（网络 TypeError）也写 queryError 而不标失败", async () => {
    useTaskStore.getState().upsertFromServer(1, view({ status: "PROCESSING" }));
    useTaskStore.getState().upsertFromServer(2, view({ id: 2, status: "PROCESSING", createdAt: "2026-12-22T10:01:00+08:00" }));
    getTask.mockImplementation(async (id: number) => {
      if (id === 1) throw new TypeError("Failed to fetch");
      return view({ id: 2, status: "PROCESSING", currentStage: "GENERATE" });
    });
    renderHook(() => useTaskTracker());
    await flush(0);
    const st = useTaskStore.getState();
    expect(st.byId[1].status).toBe("PROCESSING");
    expect(st.byId[1].queryError?.message).toContain("网络");
    expect(st.byId[2].queryError ?? null).toBeNull();
    expect(st.byId[2].currentStage).toBe("GENERATE");
  });
});
