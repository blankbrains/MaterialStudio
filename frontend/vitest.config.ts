import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";
import path from "path";

export default defineConfig({
  plugins: [react()],
  resolve: { alias: { "@": path.resolve(__dirname, "./src") } },
  test: {
    environment: "jsdom",
    globals: true,
    setupFiles: ["./src/test/setup.ts"],
    css: false,
    include: ["src/**/*.test.{ts,tsx}"],
    // 项目目录含中文路径：显式关闭文件并行，避免 worker 临时目录/路径编码问题
    pool: "threads",
    poolOptions: { threads: { singleThread: true, isolate: true } },
    fileParallelism: false,
  },
});
