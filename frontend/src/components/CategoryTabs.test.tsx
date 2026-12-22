import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { CategoryTabs } from "./CategoryTabs";

describe("CategoryTabs", () => {
  it("渲染全部分类且选中的 tab aria-selected", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<CategoryTabs categories={["创意图片", "节日贺卡"]} active="创意图片" onChange={onChange} />);
    expect(screen.getByRole("tab", { name: "全部" })).toHaveAttribute("aria-selected", "false");
    expect(screen.getByRole("tab", { name: "创意图片" })).toHaveAttribute("aria-selected", "true");
    await user.click(screen.getByRole("tab", { name: "节日贺卡" }));
    expect(onChange).toHaveBeenCalledWith("节日贺卡");
    await user.click(screen.getByRole("tab", { name: "全部" }));
    expect(onChange).toHaveBeenCalledWith(null);
  });
});
