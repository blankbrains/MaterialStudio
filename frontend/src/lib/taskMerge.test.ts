import { describe, expect, it } from "vitest";
import { isTerminal, mergeSnapshot, mergeTask, pendingTaskIds, type ClientTask, type TaskMap } from "./taskMerge";
import type { TaskView } from "@/types/api";

function view(over: Partial<TaskView> = {}): TaskView {
  return {
    id: 1,
    templateId: "demo-postcard",
    templateTitle: "旅行明信片",
    templateCoverUrl: "/demo/covers/demo-postcard.png",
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

describe("mergeTask", () => {
  it("FE-U-01 首次插入直接返回服务端快照", () => {
    const incoming = view({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 });
    expect(mergeTask(undefined, incoming)).toMatchObject({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 });
  });

  it("FE-U-02 非终态到非终态以服务端为准", () => {
    const existing: ClientTask = view({ currentStage: "ASSET_CHECK", progress: 10 });
    const merged = mergeTask(existing, view({ currentStage: "GENERATE", progress: 35 }));
    expect(merged.currentStage).toBe("GENERATE");
    expect(merged.progress).toBe(35);
  });

  it("FE-U-03 非终态乱序旧响应：阶段以服务端为准但进度不回退", () => {
    const existing: ClientTask = view({ currentStage: "GENERATE", progress: 35 });
    const merged = mergeTask(existing, view({ currentStage: "ASSET_CHECK", progress: 10 }));
    expect(merged.progress).toBe(35);
  });

  it("FE-U-04 本地已是 SUCCEEDED 时拒绝迟到的 PROCESSING 快照", () => {
    const existing: ClientTask = view({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/1" });
    const merged = mergeTask(existing, view({ status: "PROCESSING", currentStage: "FINALIZE", progress: 80 }));
    expect(merged.status).toBe("SUCCEEDED");
    expect(merged.resultUrl).toBe("/api/files/results/1");
  });

  it("FE-U-05 终态不可逆：SUCCEEDED 不被后到的 FAILED 覆盖", () => {
    const existing: ClientTask = view({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/r" });
    const merged = mergeTask(existing, view({ status: "FAILED", failure: { stage: "FINALIZE", code: "X", message: "x" } }));
    expect(merged.status).toBe("SUCCEEDED");
    expect(merged.failure).toBeNull();
  });

  it("FE-U-06 失败终态拒绝处理中快照，保留 failure", () => {
    const existing: ClientTask = view({ status: "FAILED", currentStage: "GENERATE", failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" } });
    const merged = mergeTask(existing, view({ status: "PROCESSING", currentStage: "GENERATE" }));
    expect(merged.status).toBe("FAILED");
    expect(merged.failure?.message).toBe("模拟生成失败（mock）");
  });

  it("FE-U-07 终态后再次同终态：保留已到达终态并清除查询异常", () => {
    const existing = { ...view({ status: "SUCCEEDED", resultUrl: "/first" }), queryError: { message: "x", since: 1 } } as ClientTask;
    const merged = mergeTask(existing, view({ status: "SUCCEEDED", resultUrl: "/second" }));
    expect(merged.resultUrl).toBe("/first");
    expect(merged.queryError).toBeNull();
  });

  it("FE-U-08 正常快照到达后清除 queryError（查询恢复）", () => {
    const existing: ClientTask = { ...view({ status: "PROCESSING", currentStage: "ASSET_CHECK" }), queryError: { message: "服务暂时不可用", since: 1 } };
    const merged = mergeTask(existing, view({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 }));
    expect(merged.queryError).toBeNull();
    expect(merged.currentStage).toBe("GENERATE");
  });

  it("FE-U-09 查询异常不应改变任务状态与 failure（由 store 层保证）", () => {
    // 纯函数侧：incoming 不带 queryError 时不会凭空产生；store 层的 setQueryError 不改 status
    const merged = mergeTask(view({ status: "PROCESSING" }), view({ status: "PROCESSING", currentStage: "ASSET_CHECK" }));
    expect(merged.status).toBe("PROCESSING");
    expect(merged.failure).toBeNull();
    expect(merged.queryError).toBeNull();
  });

  it("FE-U-10 正常快照到达后清除既有 queryError（查询恢复），且不清空 failure", () => {
    const withErr = { ...view({ status: "PROCESSING", currentStage: "ASSET_CHECK" }), queryError: { message: "服务暂时不可用", since: 1 } } as ClientTask;
    const recovered = mergeTask(withErr, view({ status: "PROCESSING", currentStage: "GENERATE", progress: 35 }));
    expect(recovered.queryError).toBeNull();
    expect(recovered.currentStage).toBe("GENERATE");
    expect(recovered.failure).toBeNull();

    // 失败任务 + 查询异常：恢复快照后 failure 保留、queryError 清除
    const failedWithErr = {
      ...view({ status: "FAILED", currentStage: "GENERATE", failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" } }),
      queryError: { message: "网络异常", since: 2 },
    } as ClientTask;
    const after = mergeTask(failedWithErr, view({
      status: "FAILED", currentStage: "GENERATE",
      failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" },
    }));
    expect(after.queryError).toBeNull();
    expect(after.failure?.message).toBe("模拟生成失败（mock）");
  });
});

describe("mergeSnapshot", () => {
  it("FE-U-11 历史快照合并：本地终态优先，其余以服务端为准并按时间倒序", () => {
    const existing: TaskMap = {
      1: view({ id: 1, status: "SUCCEEDED", currentStage: "DONE", resultUrl: "/r1", createdAt: "2026-12-22T09:00:00+08:00" }),
      2: view({ id: 2, status: "PENDING", currentStage: "QUEUED", createdAt: "2026-12-22T08:00:00+08:00" }),
    };
    const items = [
      view({ id: 1, status: "PROCESSING", currentStage: "GENERATE", createdAt: "2026-12-22T09:00:00+08:00" }),
      view({ id: 2, status: "PROCESSING", currentStage: "ASSET_CHECK", createdAt: "2026-12-22T08:00:00+08:00" }),
      view({ id: 3, status: "SUCCEEDED", currentStage: "DONE", createdAt: "2026-12-22T10:00:00+08:00" }),
    ];
    const { byId, order } = mergeSnapshot(existing, items);
    expect(byId[1].status).toBe("SUCCEEDED");
    expect(byId[2].status).toBe("PROCESSING");
    expect(order).toEqual([3, 1, 2]);
  });

  it("FE-U-12 本地存在但快照未包含的任务保留", () => {
    const existing: TaskMap = { 9: view({ id: 9, status: "PENDING", createdAt: "2026-12-22T11:00:00+08:00" }) };
    const { byId, order } = mergeSnapshot(existing, [view({ id: 3, createdAt: "2026-12-22T10:00:00+08:00" })]);
    expect(Object.keys(byId)).toEqual(["3", "9"]);
    expect(order[0]).toBe(9);
  });
});

describe("pendingTaskIds / isTerminal", () => {
  it("FE-U-12 pendingTaskIds 只返回未完成且可用的任务", () => {
    const byId: TaskMap = {
      1: view({ id: 1, status: "PENDING" }),
      2: view({ id: 2, status: "PROCESSING" }),
      3: view({ id: 3, status: "SUCCEEDED" }),
      4: { ...view({ id: 4, status: "PROCESSING" }), unavailable: true },
    };
    expect(pendingTaskIds(byId, [1, 2, 3, 4])).toEqual([1, 2]);
  });

  it("isTerminal 判定", () => {
    expect(isTerminal("SUCCEEDED")).toBe(true);
    expect(isTerminal("FAILED")).toBe(true);
    expect(isTerminal("CANCELLED")).toBe(true);
    expect(isTerminal("EXPIRED")).toBe(true);
    expect(isTerminal("PENDING")).toBe(false);
    expect(isTerminal("PROCESSING")).toBe(false);
  });
});
