import type { TaskStage, TaskStatus } from "@/types/api";

export const STAGE_LABEL: Record<string, string> = {
  QUEUED: "等待处理",
  ASSET_CHECK: "素材检查",
  GENERATE: "模拟生成",
  FINALIZE: "结果整理",
  DONE: "已完成",
};

export const STATUS_LABEL: Record<TaskStatus, string> = {
  PENDING: "等待处理",
  PROCESSING: "处理中",
  SUCCEEDED: "已完成",
  FAILED: "制作失败",
  CANCELLED: "已取消",
  EXPIRED: "已过期",
};

export const STAGE_ORDER: TaskStage[] = ["ASSET_CHECK", "GENERATE", "FINALIZE"];

export function stageLabel(stage: string | null | undefined): string {
  if (!stage) return "未知阶段";
  return STAGE_LABEL[stage] ?? stage;
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
