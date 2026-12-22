import { act, renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ApiError } from "@/lib/errors";
import type { TemplateDetail } from "@/types/api";
import { useUploads } from "./useUploads";

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return {
    ...actual,
    api: {
      ...actual.api,
      upload: vi.fn(),
      deleteUpload: vi.fn(),
      createTask: vi.fn(),
    },
  };
});

const upload = vi.mocked(api.upload);
const deleteUpload = vi.mocked(api.deleteUpload);
const createTask = vi.mocked(api.createTask);

const template: TemplateDetail = {
  id: "demo-postcard",
  title: "旅行明信片",
  category: "创意图片",
  coverUrl: "/demo/covers/demo-postcard.png",
  description: "desc",
  requiredImageCount: 2,
  acceptedMimeTypes: ["image/jpeg", "image/png"],
  maxFileSizeBytes: 5 * 1024 * 1024,
  resultRatio: "3:2",
  estimatedSeconds: 10,
  sampleImageUrl: "/demo/samples/demo-postcard.png",
  slots: [
    { slotIndex: 0, label: "主图", hint: null },
    { slotIndex: 1, label: "配图", hint: null },
  ],
};

function png(name = "a.png", size = 1024) {
  const f = new File(["x"], name, { type: "image/png" });
  Object.defineProperty(f, "size", { value: size });
  return f;
}

function uploadOk(slotIndex: number, assetId: number) {
  return {
    assetId,
    templateId: "demo-postcard",
    slotIndex,
    originalName: "a.png",
    mimeType: "image/png",
    sizeBytes: 1024,
    url: `/api/uploads/${assetId}/content`,
    createdAt: null,
  };
}

beforeEach(() => {
  upload.mockReset();
  deleteUpload.mockReset();
  createTask.mockReset();
  deleteUpload.mockResolvedValue(undefined);
});

describe("useUploads", () => {
  it("FE-H-15 初始槽位数量等于模板要求，全部 idle", () => {
    const { result } = renderHook(() => useUploads(template));
    expect(result.current.slots).toHaveLength(2);
    expect(result.current.slots.every((s) => s.status === "idle")).toBe(true);
    expect(result.current.canSubmit).toBe(false);
    expect(result.current.disabledReason).toContain("还需上传 2 张图片");
  });

  it("FE-H-16 校验失败（类型）不发起上传请求，槽位进入 error(validation)", async () => {
    const { result } = renderHook(() => useUploads(template));
    const gif = new File(["g"], "a.gif", { type: "image/gif" });
    await act(async () => {
      await result.current.selectFile(0, gif);
    });
    expect(upload).not.toHaveBeenCalled();
    expect(result.current.slots[0]).toMatchObject({ status: "error", kind: "validation" });
    expect(result.current.slots[0].status === "error" && result.current.slots[0].message).toContain("仅支持");
  });

  it("FE-H-17 选择合法文件：uploading -> uploaded 并写入 assetId", async () => {
    let resolveUpload!: (v: ReturnType<typeof uploadOk>) => void;
    upload.mockImplementation(() => new Promise((res) => { resolveUpload = res; }));
    const { result } = renderHook(() => useUploads(template));
    const file = png();

    let pending: Promise<void>;
    act(() => {
      pending = result.current.selectFile(0, file);
    });
    await waitFor(() => expect(result.current.slots[0].status).toBe("uploading"));

    await act(async () => {
      resolveUpload(uploadOk(0, 501));
      await pending!;
    });
    expect(result.current.slots[0]).toMatchObject({ status: "uploaded", assetId: 501 });
    expect(result.current.canSubmit).toBe(false); // 还差 1 张
  });

  it("FE-H-18 上传失败显示服务端消息并可重试成功", async () => {
    upload.mockRejectedValueOnce(new ApiError(415, "UNSUPPORTED_MEDIA_TYPE", "仅支持 JPG / PNG 图片"));
    const { result } = renderHook(() => useUploads(template));
    const file = png();
    await act(async () => {
      await result.current.selectFile(0, file);
    });
    expect(result.current.slots[0]).toMatchObject({ status: "error", kind: "upload" });
    expect(result.current.slots[0].status === "error" && result.current.slots[0].message).toBe("仅支持 JPG / PNG 图片");

    upload.mockResolvedValueOnce(uploadOk(0, 502));
    await act(async () => {
      await result.current.retrySlot(0);
    });
    expect(result.current.slots[0]).toMatchObject({ status: "uploaded", assetId: 502 });
  });

  it("FE-H-19 替换：新上传成功后删除旧素材", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    deleteUpload.mockResolvedValue(undefined);
    const { result } = renderHook(() => useUploads(template));
    await act(async () => {
      await result.current.selectFile(0, png("old.png"));
    });
    expect(result.current.slots[0]).toMatchObject({ status: "uploaded", assetId: 501 });

    upload.mockResolvedValueOnce(uploadOk(0, 502));
    await act(async () => {
      await result.current.selectFile(0, png("new.png"));
    });
    expect(result.current.slots[0]).toMatchObject({ status: "uploaded", assetId: 502 });
    expect(deleteUpload).toHaveBeenCalledWith(501);
  });

  it("FE-H-20 替换失败：回滚到旧素材，不删除旧素材，给出提示", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => {
      await result.current.selectFile(0, png("old.png"));
    });
    upload.mockRejectedValueOnce(new ApiError(500, "INTERNAL_ERROR", "服务器内部错误"));
    await act(async () => {
      await result.current.selectFile(0, png("new.png"));
    });
    expect(result.current.slots[0]).toMatchObject({ status: "uploaded", assetId: 501 });
    expect(deleteUpload).not.toHaveBeenCalled();
    expect(result.current.submitError).toContain("替换失败");
  });

  it("FE-H-21 移除上传中的槽位：abort 请求并回到 idle", async () => {
    let capturedSignal: AbortSignal | undefined;
    upload.mockImplementation(({ signal }) => {
      capturedSignal = signal;
      return new Promise(() => undefined);
    });
    const { result } = renderHook(() => useUploads(template));
    act(() => {
      void result.current.selectFile(0, png());
    });
    await waitFor(() => expect(result.current.slots[0].status).toBe("uploading"));
    await act(async () => {
      await result.current.removeSlot(0);
    });
    expect(capturedSignal?.aborted).toBe(true);
    expect(result.current.slots[0].status).toBe("idle");
  });

  it("FE-H-22 移除已上传：调用 deleteUpload；409 时保持 uploaded 并提示", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => {
      await result.current.selectFile(0, png());
    });
    deleteUpload.mockRejectedValueOnce(new ApiError(409, "ASSET_IN_USE", "素材已用于任务，无法移除"));
    await act(async () => {
      await result.current.removeSlot(0);
    });
    expect(result.current.slots[0].status).toBe("uploaded");
    expect(result.current.submitError).toContain("无法移除");

    deleteUpload.mockResolvedValueOnce(undefined);
    await act(async () => {
      await result.current.removeSlot(0);
    });
    expect(result.current.slots[0].status).toBe("idle");
  });

  it("FE-H-23 canSubmit 仅在所有槽位 uploaded 且非 submitting 时为 true", async () => {
    upload.mockResolvedValue(uploadOk(0, 501));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => { await result.current.selectFile(0, png()); });
    expect(result.current.canSubmit).toBe(false);
    upload.mockResolvedValue(uploadOk(1, 502));
    await act(async () => { await result.current.selectFile(1, png()); });
    expect(result.current.canSubmit).toBe(true);
    expect(result.current.disabledReason).toBeNull();
  });

  it("FE-H-24 提交成功：202 返回 taskId，槽位清空，submitting 复位，不抛出", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => { await result.current.selectFile(0, png()); });
    upload.mockResolvedValueOnce(uploadOk(1, 502));
    await act(async () => { await result.current.selectFile(1, png("b.png")); });

    createTask.mockResolvedValueOnce({ taskId: 42, status: "PENDING", currentStage: "QUEUED", createdAt: null, statusUrl: "/api/tasks/42" });
    let taskId: number | null = null;
    await act(async () => {
      taskId = await result.current.submit("海边的夏天");
    });
    expect(taskId).toBe(42);
    expect(createTask).toHaveBeenCalledWith({
      templateId: "demo-postcard",
      assets: [{ slotIndex: 0, assetId: 501 }, { slotIndex: 1, assetId: 502 }],
      options: { promptText: "海边的夏天" },
    });
    expect(result.current.slots.every((s) => s.status === "idle")).toBe(true);
    expect(result.current.submitting).toBe(false);
    expect(result.current.submitNotice).toContain("42");
  });

  it("FE-H-25 提交失败（422）保留槽位与输入，显示服务端消息，可再次提交", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    upload.mockResolvedValueOnce(uploadOk(1, 502));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => { await result.current.selectFile(0, png()); });
    await act(async () => { await result.current.selectFile(1, png()); });
    createTask.mockRejectedValueOnce(new ApiError(422, "TASK_NOT_SUBMITTABLE", "素材 #501 已用于未完成的任务"));
    let taskId: number | null = 1;
    await act(async () => { taskId = await result.current.submit("x"); });
    expect(taskId).toBeNull();
    expect(result.current.submitting).toBe(false);
    expect(result.current.submitError).toBe("素材 #501 已用于未完成的任务");
    expect(result.current.slots.every((s) => s.status === "uploaded")).toBe(true);
  });

  it("FE-H-23b 提交中禁止重复提交（只调用一次 createTask）", async () => {
    upload.mockResolvedValueOnce(uploadOk(0, 501));
    upload.mockResolvedValueOnce(uploadOk(1, 502));
    const { result } = renderHook(() => useUploads(template));
    await act(async () => { await result.current.selectFile(0, png()); });
    await act(async () => { await result.current.selectFile(1, png()); });
    let resolveSubmit!: (v: { taskId: number; status: "PENDING"; currentStage: "QUEUED"; createdAt: null; statusUrl: string }) => void;
    createTask.mockImplementation(() => new Promise((res) => { resolveSubmit = res; }));

    let p1: Promise<number | null>;
    let p2: Promise<number | null>;
    act(() => {
      p1 = result.current.submit("x");
    });
    await waitFor(() => expect(result.current.submitting).toBe(true));
    expect(result.current.canSubmit).toBe(false);
    act(() => {
      p2 = result.current.submit("x");
    });
    expect(createTask).toHaveBeenCalledTimes(1);
    await act(async () => {
      resolveSubmit({ taskId: 7, status: "PENDING", currentStage: "QUEUED", createdAt: null, statusUrl: "/api/tasks/7" });
      await Promise.all([p1!, p2!]);
    });
    expect(await p2!).toBeNull();
    expect(result.current.submitting).toBe(false);
  });

  it("FE-H-26 卸载清理：上传中卸载 → abort 所有 controller 并 revoke object URL", async () => {
    const signals: AbortSignal[] = [];
    upload.mockImplementation(({ signal }) => {
      if (signal) signals.push(signal);
      return new Promise(() => undefined); // 永不 resolve，保持 uploading
    });
    const { result, unmount } = renderHook(() => useUploads(template));
    act(() => {
      void result.current.selectFile(0, png("a.png"));
    });
    await waitFor(() => expect(result.current.slots[0].status).toBe("uploading"));
    expect(signals.length).toBeGreaterThanOrEqual(1);
    expect(signals[0].aborted).toBe(false);

    unmount();
    expect(signals.every((s) => s.aborted)).toBe(true);
    expect(URL.revokeObjectURL).toHaveBeenCalled();
  });
});
