import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import TemplateListPage from "./page";

vi.mock("@/lib/api", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api")>();
  return { ...actual, api: { ...actual.api, listTemplates: vi.fn() } };
});
const listTemplates = vi.mocked(api.listTemplates);

const card = (id: string, title: string, category: string) => ({
  id,
  title,
  category,
  coverUrl: `/demo/covers/${id}.png`,
  description: "desc",
  requiredImageCount: 2,
  acceptedMimeTypes: ["image/jpeg", "image/png"],
  maxFileSizeBytes: 5242880,
  resultRatio: "3:2",
  estimatedSeconds: 10,
});

const ALL = [card("demo-postcard", "旅行明信片", "创意图片"), card("demo-xmas-card", "圣诞贺卡", "节日贺卡"), card("demo-pet-avatar", "宠物头像贴纸", "宠物生活")];

beforeEach(() => {
  listTemplates.mockReset();
});

describe("模板列表页", () => {
  it("FE-C-14 加载中显示骨架屏", async () => {
    listTemplates.mockImplementation(() => new Promise(() => undefined));
    render(<TemplateListPage />);
    expect(screen.getByTestId("skeleton-grid")).toBeInTheDocument();
    expect(screen.getByLabelText("模板加载中")).toHaveAttribute("aria-busy", "true");
  });

  it("FE-C-15 渲染模板卡片（标题、分类、需 N 张图、链接）", async () => {
    listTemplates.mockResolvedValue({ categories: ["创意图片", "节日贺卡", "宠物生活"], activeCategory: null, items: ALL });
    render(<TemplateListPage />);
    await waitFor(() => expect(screen.getAllByTestId(/template-card-/)).toHaveLength(3));
    expect(screen.getByRole("link", { name: /旅行明信片/ })).toHaveAttribute("href", "/templates/demo-postcard");
    expect(screen.getAllByText("需 2 张图").length).toBe(3);
    expect(screen.getByRole("tab", { name: "全部" })).toHaveAttribute("aria-selected", "true");
  });

  it("FE-C-19 卡片链接指向对应模板详情页", async () => {
    listTemplates.mockResolvedValue({ categories: ["创意图片", "节日贺卡", "宠物生活"], activeCategory: null, items: ALL });
    render(<TemplateListPage />);
    await waitFor(() => expect(screen.getAllByTestId(/template-card-/)).toHaveLength(3));
    expect(screen.getByRole("link", { name: /旅行明信片/ })).toHaveAttribute("href", "/templates/demo-postcard");
    expect(screen.getByRole("link", { name: /圣诞贺卡/ })).toHaveAttribute("href", "/templates/demo-xmas-card");
    expect(screen.getByRole("link", { name: /宠物头像贴纸/ })).toHaveAttribute("href", "/templates/demo-pet-avatar");
  });

  it("FE-C-16 点击分类 Tab 以 category 参数重新请求并只渲染该分类", async () => {
    listTemplates.mockResolvedValueOnce({ categories: ["创意图片", "节日贺卡", "宠物生活"], activeCategory: null, items: ALL });
    listTemplates.mockResolvedValueOnce({ categories: ["创意图片", "节日贺卡", "宠物生活"], activeCategory: "节日贺卡", items: [ALL[1]] });
    const user = userEvent.setup();
    render(<TemplateListPage />);
    await waitFor(() => expect(screen.getAllByTestId(/template-card-/)).toHaveLength(3));

    await user.click(screen.getByRole("tab", { name: "节日贺卡" }));
    await waitFor(() => expect(screen.getAllByTestId(/template-card-/)).toHaveLength(1));
    expect(listTemplates).toHaveBeenLastCalledWith("节日贺卡", expect.anything());
    expect(screen.getByRole("tab", { name: "节日贺卡" })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByTestId("template-card-demo-xmas-card")).toBeInTheDocument();
  });

  it("FE-C-17 空数据展示空态", async () => {
    listTemplates.mockResolvedValue({ categories: ["创意图片"], activeCategory: "创意图片", items: [] });
    render(<TemplateListPage />);
    await waitFor(() => expect(screen.getByText("该分类暂无模板")).toBeInTheDocument());
  });

  it("FE-C-18 请求失败显示错误态，点击重试后恢复", async () => {
    listTemplates.mockRejectedValueOnce(new Error("服务暂时不可用"));
    listTemplates.mockResolvedValueOnce({ categories: ["创意图片"], activeCategory: null, items: ALL });
    const user = userEvent.setup();
    render(<TemplateListPage />);
    await waitFor(() => expect(screen.getByTestId("error-state")).toBeInTheDocument());
    expect(screen.getByRole("alert")).toHaveTextContent("模板加载失败");

    await user.click(screen.getByRole("button", { name: "重试" }));
    await waitFor(() => expect(screen.getAllByTestId(/template-card-/)).toHaveLength(3));
  });
});
