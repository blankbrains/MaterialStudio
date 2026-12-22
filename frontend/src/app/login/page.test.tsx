import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ApiError } from "@/lib/errors";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";
import LoginPage from "./page";

const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams("redirect=/tasks"),
}));

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return {
    ...actual,
    api: {
      ...actual.api,
      login: vi.fn(),
      register: vi.fn(),
      me: vi.fn(),
      logout: vi.fn(),
    },
  };
});

const login = vi.mocked(api.login);
const register = vi.mocked(api.register);

const DEMO = { id: 1, username: "demo", displayName: "演示用户", createdAt: null };

beforeEach(() => {
  login.mockReset();
  register.mockReset();
  push.mockReset();
  useTaskStore.getState().reset();
  useAuthStore.setState({ user: null, status: "anonymous", epoch: 0 });
});

describe("登录页 /login", () => {
  it("FE-C-32 使用演示账号一键登录：以 demo/demo123456 调用 login 并跳转 redirect", async () => {
    login.mockResolvedValue({ user: DEMO, token: "jwt-demo" });
    const user = userEvent.setup();
    render(<LoginPage />);

    await user.click(screen.getByRole("button", { name: "使用演示账号一键登录" }));

    await waitFor(() => expect(login).toHaveBeenCalledWith("demo", "demo123456"));
    expect(push).toHaveBeenCalledWith("/tasks");
    expect(useAuthStore.getState().user?.username).toBe("demo");
    expect(useAuthStore.getState().status).toBe("authenticated");
  });

  it("账号密码登录：成功后写入 authStore 并跳转", async () => {
    login.mockResolvedValue({ user: { ...DEMO, username: "alice", displayName: "Alice" }, token: "t" });
    const user = userEvent.setup();
    render(<LoginPage />);
    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.type(screen.getByLabelText("密码"), "alice123456");
    await user.click(screen.getByRole("button", { name: "登录" }));

    await waitFor(() => expect(login).toHaveBeenCalledWith("alice", "alice123456"));
    expect(push).toHaveBeenCalledWith("/tasks");
  });

  it("登录失败：展示服务端错误消息，不跳转", async () => {
    login.mockRejectedValueOnce(new ApiError(401, "INVALID_CREDENTIALS", "用户名或密码错误"));
    const user = userEvent.setup();
    render(<LoginPage />);
    await user.type(screen.getByLabelText("用户名"), "demo");
    await user.type(screen.getByLabelText("密码"), "wrong-password");
    await user.click(screen.getByRole("button", { name: "登录" }));

    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("用户名或密码错误"));
    expect(push).not.toHaveBeenCalled();
    expect(useAuthStore.getState().user).toBeNull();
  });

  it("注册流程：注册成功后自动登录并跳转", async () => {
    register.mockResolvedValueOnce({ ...DEMO, username: "tom_01", displayName: "Tom" });
    login.mockResolvedValueOnce({ user: { ...DEMO, username: "tom_01", displayName: "Tom" }, token: "t" });
    const user = userEvent.setup();
    render(<LoginPage />);

    await user.click(screen.getByRole("tab", { name: "注册" }));
    await user.type(screen.getByLabelText("用户名"), "tom_01");
    await user.type(screen.getByLabelText("昵称（可选）"), "Tom");
    await user.type(screen.getByLabelText("密码"), "secret123");
    await user.click(screen.getByRole("button", { name: "注册并登录" }));

    await waitFor(() => expect(register).toHaveBeenCalledWith("tom_01", "secret123", "Tom"));
    await waitFor(() => expect(login).toHaveBeenCalledWith("tom_01", "secret123"));
    expect(push).toHaveBeenCalledWith("/tasks");
  });

  it("登录后重置旧用户的任务容器（切换账号不串数据）", async () => {
    useTaskStore.getState().upsertFromServer(99, {
      id: 99, templateId: "demo-postcard", templateTitle: "旧任务", templateCoverUrl: null,
      status: "PROCESSING", currentStage: "GENERATE", progress: 35, promptText: null, resultUrl: null,
      failure: null, createdAt: "2026-12-22T10:00:00+08:00", startedAt: null, finishedAt: null,
    });
    login.mockResolvedValueOnce({ user: DEMO, token: "jwt-demo" });
    const user = userEvent.setup();
    render(<LoginPage />);
    await user.click(screen.getByRole("button", { name: "使用演示账号一键登录" }));
    await waitFor(() => expect(useAuthStore.getState().status).toBe("authenticated"));
    expect(useTaskStore.getState().byId).toEqual({});
  });
});
