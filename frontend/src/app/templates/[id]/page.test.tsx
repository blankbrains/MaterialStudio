import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ApiError } from "@/lib/errors";
import { useTaskStore } from "@/stores/taskStore";
import TemplateDetailPage from "./page";

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return {
    ...actual,
    api: {
      ...actual.api,
      getTemplate: vi.fn(),
      upload: vi.fn(),
      deleteUpload: vi.fn(),
      createTask: vi.fn(),
    },
  };
});

vi.mock("next/navigation", () => ({
  useParams: () => ({ id: "demo-postcard" }),
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
}));

const getTemplate = vi.mocked(api.getTemplate);
const upload = vi.mocked(api.upload);
const deleteUpload = vi.mocked(api.deleteUpload);
const createTask = vi.mocked(api.createTask);

const TEMPLATE = {
  id: "demo-postcard",
  title: "旅行明信片",
  category: "创意图片",
  coverUrl: "/demo/covers/demo-postcard.png",
  description: "上传 2 张旅行照片，模拟生成明信片",
  requiredImageCount: 2,
  acceptedMimeTypes: ["image/jpeg", "image/png"],
  maxFileSizeBytes: 5 * 1024 * 1024,
  resultRatio: "3:2",
  estimatedSeconds: 10,
  sampleImageUrl: "/demo/samples/demo-postcard.png",
  slots: [
    { slotIndex: 0, label: "主图（人物或地标）", hint: "建议竖构图" },
    { slotIndex: 1, label: "配图（风景）", hint: "建议横构图" },
  ],
};

function png(name: string) {
  return new File(["x"], name, { type: "image/png" });
}

function uploadRes(slotIndex: number, assetId: number) {
  return {
    assetId,
    templateId: "demo-postcard",
    slotIndex,
    originalName: "a.png",
    mimeType: "image/png",
    sizeBytes: 1,
    url: `/api/uploads/${assetId}/content`,
    createdAt: null,
  };
}

beforeEach(() => {
  getTemplate.mockReset();
  upload.mockReset();
  deleteUpload.mockReset();
  createTask.mockReset();
  deleteUpload.mockResolvedValue(undefined);
  getTemplate.mockResolvedValue(TEMPLATE);
  useTaskStore.getState().reset();
});

describe("模板详情页", () => {
  it("FE-C-20 渲染标题、描述、素材要求与 2 个上传位", async () => {
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByRole("heading", { name: "旅行明信片" })).toBeInTheDocument());
    expect(screen.getByText(/需要 2 张/)).toBeInTheDocument();
    expect(screen.getByText("≤ 5MB")).toBeInTheDocument();
    expect(screen.getAllByText(/点击上传图片/)).toHaveLength(2);
    expect(screen.getByText(/已上传 0 \/ 2/)).toBeInTheDocument();
  });

  it("FE-C-21 未传齐时提交按钮禁用，并给出 aria-describedby 原因", async () => {
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByRole("heading", { name: "旅行明信片" })).toBeInTheDocument());
    const btn = screen.getByRole("button", { name: "开始制作" });
    expect(btn).toBeDisabled();
    const reason = document.getElementById(btn.getAttribute("aria-describedby")!);
    expect(reason).toHaveTextContent("还需上传 2 张图片");
  });

  it("FE-C-22/23/24 上传两张后提交：防重复点击，受理后右侧出现等待处理卡片，按钮恢复", async () => {
    upload.mockResolvedValueOnce(uploadRes(0, 501));
    upload.mockResolvedValueOnce(uploadRes(1, 502));
    let resolveCreate!: (v: { taskId: number; status: "PENDING"; currentStage: "QUEUED"; createdAt: null; statusUrl: string }) => void;
    createTask.mockImplementation(() => new Promise((res) => { resolveCreate = res; }));

    const user = userEvent.setup();
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByRole("heading", { name: "旅行明信片" })).toBeInTheDocument());

    await user.upload(screen.getByTestId("file-input-0"), png("a.png"));
    await waitFor(() => expect(screen.getByText("已上传 1 / 2")).toBeInTheDocument());
    await user.upload(screen.getByTestId("file-input-1"), png("b.png"));
    await waitFor(() => expect(screen.getByText("已上传 2 / 2")).toBeInTheDocument());

    const btn = screen.getByRole("button", { name: "开始制作" });
    expect(btn).toBeEnabled();
    await user.click(btn);

    // 提交中：按钮禁用、文案变化、再次点击不会重复请求
    await waitFor(() => expect(screen.getByRole("button", { name: "提交中…" })).toBeDisabled());
    await user.click(screen.getByRole("button", { name: "提交中…" }));
    expect(createTask).toHaveBeenCalledTimes(1);

    resolveCreate({ taskId: 42, status: "PENDING", currentStage: "QUEUED", createdAt: null, statusUrl: "/api/tasks/42" });
    await waitFor(() => expect(screen.getByTestId("task-card-42")).toBeInTheDocument());
    // 受理成功：按钮恢复可用（已清空上传位，等待下一轮上传）
    expect(screen.getByRole("button", { name: "开始制作" })).toBeDisabled();
    expect(screen.getByText("等待处理…")).toBeInTheDocument();
    expect(screen.getByText(/任务 #42 已受理/)).toBeInTheDocument();
    expect(useTaskStore.getState().pendingIds()).toEqual([42]);
  });

  it("FE-C-25 模板 404 显示「模板不存在或已下架」与返回列表", async () => {
    getTemplate.mockRejectedValueOnce(new ApiError(404, "TEMPLATE_NOT_FOUND", "模板不存在或已下架"));
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByTestId("template-not-found")).toBeInTheDocument());
    expect(screen.getByRole("heading", { name: "模板不存在或已下架" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "返回模板列表" })).toHaveAttribute("href", "/");
  });

  it("FE-C-26 模板加载失败显示错误态并可重试", async () => {
    getTemplate.mockRejectedValueOnce(new Error("服务暂时不可用"));
    const user = userEvent.setup();
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByTestId("error-state")).toBeInTheDocument());
    await user.click(screen.getByRole("button", { name: "重试" }));
    await waitFor(() => expect(screen.getByRole("heading", { name: "旅行明信片" })).toBeInTheDocument());
  });

  it("FE-C-33 提交 503（服务暂时不可用）：保留上传槽位并提示可读文案", async () => {
    upload.mockResolvedValueOnce(uploadRes(0, 501));
    upload.mockResolvedValueOnce(uploadRes(1, 502));
    createTask.mockRejectedValueOnce(new ApiError(503, "UPSTREAM_UNAVAILABLE", "服务暂时不可用，请稍后重试"));
    const user = userEvent.setup();
    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByRole("heading", { name: "旅行明信片" })).toBeInTheDocument());
    await user.upload(screen.getByTestId("file-input-0"), png("a.png"));
    await waitFor(() => expect(screen.getByText("已上传 1 / 2")).toBeInTheDocument());
    await user.upload(screen.getByTestId("file-input-1"), png("b.png"));
    await waitFor(() => expect(screen.getByText("已上传 2 / 2")).toBeInTheDocument());

    await user.click(screen.getByRole("button", { name: "开始制作" }));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("服务暂时不可用，请稍后重试"));
    expect(screen.getByText("已上传 2 / 2")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "开始制作" })).toBeEnabled();
  });

  it("FE-C-27 右侧记录：多个任务独立显示，各自状态互不串扰", async () => {
    const s = useTaskStore.getState();
    s.upsertFromServer(1, {
      id: 1, templateId: "demo-postcard", templateTitle: "旅行明信片", templateCoverUrl: null,
      status: "PROCESSING", currentStage: "GENERATE", progress: 35, promptText: null, resultUrl: null,
      failure: null, createdAt: "2026-12-22T10:00:00+08:00", startedAt: null, finishedAt: null,
    });
    s.upsertFromServer(2, {
      id: 2, templateId: "demo-xmas-card", templateTitle: "圣诞贺卡", templateCoverUrl: null,
      status: "FAILED", currentStage: "GENERATE", progress: 35, promptText: null, resultUrl: null,
      failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" },
      createdAt: "2026-12-22T09:00:00+08:00", startedAt: null, finishedAt: null,
    });

    render(<TemplateDetailPage />);
    await waitFor(() => expect(screen.getByTestId("task-card-1")).toBeInTheDocument());
    expect(screen.getByTestId("task-card-1")).toHaveTextContent("处理中 · 模拟生成");
    expect(screen.getByTestId("task-card-2")).toHaveTextContent("制作失败");
    expect(screen.getByTestId("task-card-2")).toHaveTextContent("模拟生成失败（mock）");
  });
});
