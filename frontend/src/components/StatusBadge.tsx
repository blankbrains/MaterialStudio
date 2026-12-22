"use client";

import { STATUS_LABEL, stageLabel } from "@/lib/labels";
import type { TaskStatus } from "@/types/api";

const STYLES: Record<TaskStatus, string> = {
  PENDING: "bg-white/5 text-muted border-white/10",
  PROCESSING: "bg-info/10 text-info border-info/30",
  SUCCEEDED: "bg-success/10 text-success border-success/30",
  FAILED: "bg-danger/10 text-danger border-danger/30",
  CANCELLED: "bg-white/5 text-dim border-white/10",
  EXPIRED: "bg-white/5 text-dim border-white/10",
};

export function StatusBadge({ status, stage }: { status: TaskStatus; stage?: string }) {
  const text =
    status === "PROCESSING" || status === "PENDING"
      ? `${STATUS_LABEL[status]}${stage && stage !== "QUEUED" && status === "PROCESSING" ? " · " + stageLabel(stage) : ""}`
      : STATUS_LABEL[status];
  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium ${STYLES[status]}`}>
      {status === "PROCESSING" && <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-info" aria-hidden />}
      {text}
    </span>
  );
}
