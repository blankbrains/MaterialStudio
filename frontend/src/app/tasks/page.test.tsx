import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";
import type { PageResult, TaskView } from "@/types/api";
import TasksPage from "./page";

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return { ...actual, api: { ...actual.api, listTasks: vi.fn() } };
});
const listTasks = vi.mocked(api.listTasks);

function task(over: Partial<TaskView> & { id: number }): TaskView {
  return {
    templateId: "demo-postcard",
    templateTitle: "旅行明信片",
    templateCoverUrl: null,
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

function page(items: TaskView[], total = items.length): PageResult<TaskView> {
  return { items, page: 0, size: 20, total, hasNext: total > items.length };
}

beforeEach(() => {
  listTasks.mockReset();
  useTaskStore.getState().reset();
  useAuthStore.setState({
    user: { id: 1, username: "demo", displayName: "演示用户", createdAt: null },
    status: "authenticated",
    epoch: 0,
  });
});

describe("任务中心页 /tasks", () => {
  it("FE-C-28 初始化拉取并合并：store 为空时调用 listTasks，渲染任务卡且未完成任务进入 pendingIds", async () => {
    listTasks.mockResolvedValue(
      page([
        task({ id: 1, status: "PROCESSING", currentStage: "GENERATE" }),
        task({ id: 2, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/2" }),
      ]),
    );
    render(<TasksPage />);
    await waitFor(() => expect(listTasks).toHaveBeenCalledWith({ page: 0, size: 20 }, expect.anything()));
    await waitFor(() => expect(screen.getByTestId("task-card-1")).toBeInTheDocument());
    expect(screen.getByTestId("task-card-2")).toBeInTheDocument();
    expect(useTaskStore.getState().loaded).toBe(true);
    expect(useTaskStore.getState().pendingIds()).toEqual([1]);
    // 处理中 / 成功 计数
    expect(screen.getByRole("tab", { name: /全部/ })).toHaveTextContent("2");
    expect(screen.getByRole("tab", { name: /处理中/ })).toHaveTextContent("1");
    expect(screen.getByRole("tab", { name: /成功/ })).toHaveTextContent("1");
  });

  it("FE-C-29 刷新恢复：已有历史数据（store 重建后由 Provider 注入）→ 渲染处理中卡片；服务端更新到 SUCCEEDED 后展示结果", async () => {
    // 模拟刷新后：store 已被 Provider 的 listTasks 结果填充，loaded=true，页面不再重复拉取
    useTaskStore.getState().setLoaded(true);
    useTaskStore.getState().upsertFromServer(7, task({ id: 7, status: "PROCESSING", currentStage: "GENERATE" }));

    render(<TasksPage />);
    await waitFor(() => expect(screen.getByTestId("task-card-7")).toBeInTheDocument());
    expect(screen.getByTestId("processing-stage")).toHaveTextContent("处理中 · 模拟生成");
    expect(listTasks).not.toHaveBeenCalled(); // 已加载时不重复请求

    // 轮询 Hook 更新 store 到终态
    useTaskStore.getState().upsertFromServer(
      7,
      task({ id: 7, status: "SUCCEEDED", currentStage: "DONE", progress: 100, resultUrl: "/api/files/results/7" }),
    );
    await waitFor(() => expect(screen.getByRole("img", { name: /制作结果/ })).toHaveAttribute("src", "/api/files/results/7"));
    expect(screen.queryByTestId("processing-stage")).not.toBeInTheDocument();
  });

  it("FE-C-30 列表加载失败：显示错误态并可重试恢复", async () => {
    listTasks.mockRejectedValueOnce(new Error("服务暂时不可用"));
    const user = userEvent.setup();
    render(<TasksPage />);
    await waitFor(() => expect(screen.getByTestId("error-state")).toBeInTheDocument());
    expect(screen.getByRole("alert")).toHaveTextContent("任务列表加载失败");
    expect(screen.getByRole("alert")).toHaveTextContent("服务暂时不可用");

    listTasks.mockResolvedValueOnce(page([task({ id: 3, status: "PROCESSING" })]));
    await user.click(screen.getByRole("button", { name: "重试" }));
    await waitFor(() => expect(screen.getByTestId("task-card-3")).toBeInTheDocument());
  });

  it("FE-C-31 空历史：显示空态文案与前往模板的链接", async () => {
    listTasks.mockResolvedValue(page([]));
    render(<TasksPage />);
    await waitFor(() => expect(screen.getByTestId("empty-state")).toBeInTheDocument());
    expect(screen.getByText("还没有制作任务")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "浏览模板" })).toHaveAttribute("href", "/");
  });

  it("自定义筛选与空筛选结果：有任务时按 处理中/成功/失败 过滤，空筛选展示对应空态", async () => {
    listTasks.mockResolvedValue(
      page([
        task({ id: 1, status: "PROCESSING" }),
        task({ id: 2, status: "FAILED", currentStage: "GENERATE", failure: { stage: "GENERATE", code: "MOCK_INJECTED", message: "模拟生成失败（mock）" } }),
      ]),
    );
    const user = userEvent.setup();
    render(<TasksPage />);
    await waitFor(() => expect(screen.getByTestId("task-card-1")).toBeInTheDocument());

    await user.click(screen.getByRole("tab", { name: /失败/ }));
    expect(screen.getByTestId("task-card-2")).toBeInTheDocument();
    expect(screen.queryByTestId("task-card-1")).not.toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: /成功/ }));
    expect(screen.getByText("该筛选下暂无任务")).toBeInTheDocument();
    expect(screen.getByTestId("empty-state")).toBeInTheDocument();
  });

  it("历史分页：加载更多请求下一页并追加", async () => {
    listTasks.mockResolvedValueOnce(page([task({ id: 1, createdAt: "2026-12-22T10:00:00+08:00" })], 2));
    const user = userEvent.setup();
    render(<TasksPage />);
    await waitFor(() => expect(screen.getByTestId("task-card-1")).toBeInTheDocument());

    listTasks.mockResolvedValueOnce({ items: [task({ id: 2, createdAt: "2026-12-21T10:00:00+08:00" })], page: 1, size: 20, total: 2, hasNext: false });
    await user.click(screen.getByRole("button", { name: "加载更多" }));
    await waitFor(() => expect(screen.getByTestId("task-card-2")).toBeInTheDocument());
    expect(listTasks).toHaveBeenLastCalledWith({ page: 1, size: 20 });
    // 没有更多时显示「继续制作新任务」
    await waitFor(() => expect(screen.getByRole("link", { name: "继续制作新任务" })).toHaveAttribute("href", "/"));
  });

  it("未登录：展示登录引导而非任务列表", async () => {
    useAuthStore.setState({ user: null, status: "anonymous", epoch: 0 });
    render(<TasksPage />);
    expect(screen.getByText("登录后查看你的任务记录")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "去登录" })).toHaveAttribute("href", "/login?redirect=/tasks");
    expect(listTasks).not.toHaveBeenCalled();
  });
});
