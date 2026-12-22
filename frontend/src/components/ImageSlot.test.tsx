import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { SlotState } from "@/hooks/useUploads";
import type { TemplateDetail } from "@/types/api";
import { ImageSlot } from "./ImageSlot";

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
    { slotIndex: 0, label: "主图（人物或地标）", hint: "建议竖构图" },
    { slotIndex: 1, label: "配图（风景）", hint: "建议横构图" },
  ],
};

const meta = template.slots[0];

describe("ImageSlot", () => {
  it("FE-C-09 idle：文件输入可按标签聚焦，并通过 Tab 到达", async () => {
    const user = userEvent.setup();
    render(<ImageSlot index={0} slot={{ status: "idle" }} template={template} meta={meta} onSelect={() => undefined} onRemove={() => undefined} onRetry={() => undefined} />);
    const input = screen.getByRole("group", { name: /第 1 张图片/ }).querySelector("input[type=file]") as HTMLInputElement;
    expect(input).toBeInTheDocument();
    await user.tab();
    expect(input).toHaveFocus();
    expect(screen.getByText(/最大 5MB/)).toBeInTheDocument();
  });

  it("FE-C-10 选择文件触发 onSelect(index, file)", async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    render(<ImageSlot index={0} slot={{ status: "idle" }} template={template} meta={meta} onSelect={onSelect} onRemove={() => undefined} onRetry={() => undefined} />);
    const file = new File(["x"], "beach.png", { type: "image/png" });
    await user.upload(screen.getByTestId("file-input-0"), file);
    expect(onSelect).toHaveBeenCalledWith(0, file);
  });

  it("FE-C-11 uploading 显示上传中与 aria-busy", () => {
    const controller = new AbortController();
    const state: SlotState = { status: "uploading", previewUrl: "blob:x", file: new File(["x"], "a.png"), controller, name: "a.png" };
    render(<ImageSlot index={0} slot={state} template={template} meta={meta} onSelect={() => undefined} onRemove={() => undefined} onRetry={() => undefined} />);
    expect(screen.getByText("上传中…")).toBeInTheDocument();
    expect(screen.getByText("上传中…").closest("[aria-busy]")).toHaveAttribute("aria-busy", "true");
  });

  it("FE-C-12 uploaded 显示预览、替换与移除按钮（aria-label）", async () => {
    const user = userEvent.setup();
    const onRemove = vi.fn();
    const state: SlotState = { status: "uploaded", assetId: 9, previewUrl: "blob:preview", name: "beach.png" };
    render(<ImageSlot index={0} slot={state} template={template} meta={meta} onSelect={() => undefined} onRemove={onRemove} onRetry={() => undefined} />);
    expect(screen.getByRole("img", { name: /已上传：beach.png/ })).toHaveAttribute("src", "blob:preview");
    expect(screen.getByRole("button", { name: "替换第 1 张图片" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "移除第 1 张图片" }));
    expect(onRemove).toHaveBeenCalledWith(0);
  });

  it("FE-C-13 error 显示 role=alert 与重试/重新选择/移除", async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    const state: SlotState = { status: "error", kind: "upload", message: "上传失败，请重试", file: new File(["x"], "a.png"), name: "a.png" };
    render(<ImageSlot index={0} slot={state} template={template} meta={meta} onSelect={() => undefined} onRemove={() => undefined} onRetry={onRetry} />);
    expect(screen.getByRole("alert")).toHaveTextContent("上传失败，请重试");
    await user.click(screen.getByRole("button", { name: "重试" }));
    expect(onRetry).toHaveBeenCalledWith(0);
    expect(screen.getByRole("button", { name: "重新选择" })).toBeInTheDocument();
  });
});
