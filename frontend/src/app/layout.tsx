import type { Metadata } from "next";
import "./globals.css";
import { Providers } from "@/components/Providers";
import { TopNav } from "@/components/TopNav";

export const metadata: Metadata = {
  title: "素材工坊 · Material Studio",
  description: "浏览模板、上传图片素材、提交模拟制作任务，并查看历史记录与制作结果。",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="zh-CN">
      <body className="min-h-screen bg-bg text-ink antialiased">
        <Providers>
          <TopNav />
          <main className="mx-auto w-full max-w-[1200px] px-4 pb-24 pt-6 sm:px-6">{children}</main>
          <footer className="border-t border-line py-6 text-center text-xs text-dim">
            素材工坊 Material Studio · 演示环境：素材制作不调用真实 AI 服务，由可控模拟生成器完成
          </footer>
        </Providers>
      </body>
    </html>
  );
}
