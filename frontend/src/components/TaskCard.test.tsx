import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { ClientTask } from "@/lib/taskMerge";
import { TaskCard } from "./TaskCard";

function task(over: Partial<ClientTask> = {}): ClientTask {
  return {
    id: 42,
    templateId: "demo-postcard",
    templateTitle: "旅行明信片",
    templateCoverUrl: "/demo/covers/demo-postcard.png",
    status: "PROCESSING",
    currentStage: "GENERATE",
    progress: 35,
    promptText: null,
    resultUrl: null,
    failure: null,
    createdAt: "2026-12-22T10:00:00+08:00",
    startedAt: null,
    finishedAt: null,
    ...over,
  };
}

describe("TaskCard", () => {
  it("FE-C-01 PENDING 显示等待处理", () => {
    render(<TaskCard task={task({ status: "PENDING", currentStage: "QUEUED", progress: 0 })} />);
    expect(screen.getByText("等待处理…")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /旅行明信片/ })).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: /制作结果/ })).not.toBeInTheDocument();
  });

  it("FE-C-02 PROCESSING 显示当前阶段与进度步骤，当前步骤 aria-current=step", () => {
    const { container } = render(<TaskCard task={task()} />);
    expect(screen.getByTestId("processing-stage")).toHaveTextContent("处理中 · 模拟生成");
    const current = container.querySelector('[aria-current="step"]');
    expect(current).not.toBeNull();
    expect(current?.textContent).toContain("模拟生成");
  });

  it("FE-C-03 SUCCEEDED 显示结果图与查看大图", async () => {
    const user = userEvent.setup();
    render(<TaskCard task={task({ status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/42" })} />);
    const img = screen.getByRole("img", { name: /制作结果/ });
    expect(img).toHaveAttribute("src", "/api/files/results/42");
    expect(screen.queryByText(/制作失败/)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /查看.*结果大图/ }));
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "关闭预览" }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("FE-C-04 FAILED 显示失败阶段中文名与原因", () => {
    render(
      <TaskCard
        task={task({
          status: "FAILED",
          currentStage: "GENERATE",
          failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" },
        })}
      />,
    );
    expect(screen.getAllByText("制作失败").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByTestId("failure-stage")).toHaveTextContent("模拟生成");
    expect(screen.getByTestId("failure-message")).toHaveTextContent("模拟生成失败（mock）");
  });

  it("FE-C-05 查询异常时保留原有阶段信息与重试按钮，不显示制作失败", async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    render(<TaskCard task={task({ queryError: { message: "服务暂时不可用", since: 1 } })} onRetry={onRetry} />);
    expect(screen.getByTestId("query-error")).toHaveTextContent("状态暂时无法更新");
    expect(screen.getByTestId("processing-stage")).toHaveTextContent("模拟生成");
    expect(screen.queryByText("制作失败")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "重试" }));
    expect(onRetry).toHaveBeenCalledWith(42);
  });

  it("FE-C-06 失败终态 + 查询异常并存时两者均可见（失败为主）", () => {
    render(
      <TaskCard
        task={task({
          status: "FAILED",
          failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" },
          queryError: { message: "服务暂时不可用", since: 1 },
        })}
      />,
    );
    expect(screen.getAllByText("制作失败").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByTestId("failure-message")).toHaveTextContent("模拟生成失败（mock）");
    expect(screen.getByTestId("query-error")).toBeInTheDocument();
  });

  it("FE-C-07 点击重试按钮回调一次", async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    render(<TaskCard task={task({ status: "SUCCEEDED", currentStage: "DONE", resultUrl: "/r" })} onRetry={onRetry} />);
    await user.click(screen.getByRole("button", { name: "刷新任务 #42 状态" }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it("FE-C-08 可访问性：article 有可访问名称，图标按钮有 aria-label", () => {
    render(<TaskCard task={task()} onRetry={() => undefined} />);
    const article = screen.getByRole("article", { name: /旅行明信片/ });
    expect(article).toBeInTheDocument();
    // 处理中不显示刷新按钮（由阶段轮询负责）
    expect(screen.queryByRole("button", { name: /刷新任务 #42/ })).not.toBeInTheDocument();
  });
});
