"use client";

import { useState } from "react";
import { stageLabel, STAGE_ORDER, formatDateTime } from "@/lib/labels";
import type { ClientTask } from "@/lib/taskMerge";
import { StatusBadge } from "./StatusBadge";

export interface TaskCardProps {
  task: ClientTask;
  onRetry?: (taskId: number) => void;
  compact?: boolean;
}

/**
 * 任务卡片：展示等待/处理中（阶段）/成功（结果图）/失败（阶段+原因）/查询异常（保留原状态+重试）。
 * 查询异常与任务失败是两个正交维度：queryError 不改 status/failure。
 */
export function TaskCard({ task, onRetry, compact = false }: TaskCardProps) {
  const [previewOpen, setPreviewOpen] = useState(false);
  const isProcessing = task.status === "PROCESSING" || task.status === "PENDING";
  const title = `任务 #${task.id} ${task.templateTitle ?? task.templateId}`;

  return (
    <article
      className={`flex h-full flex-col overflow-hidden rounded-2xl border border-line bg-card ${compact ? "" : ""}`}
      aria-labelledby={`task-${task.id}-title`}
      data-testid={`task-card-${task.id}`}
    >
      {/* 封面区：成功显示结果图；处理中/等待/失败显示模板封面或占位 */}
      <div className="relative aspect-[4/3] w-full overflow-hidden bg-bg-elev">
        {task.status === "SUCCEEDED" && task.resultUrl ? (
          <button
            type="button"
            className="group relative block h-full w-full cursor-zoom-in"
            onClick={() => setPreviewOpen(true)}
            aria-label={`查看${title} 的结果大图`}
          >
            <img
              src={task.resultUrl}
              alt={`${title} 的制作结果`}
              className="h-full w-full object-cover"
            />
            <span className="absolute inset-0 flex items-end justify-end bg-gradient-to-t from-black/60 to-transparent p-3 opacity-0 transition-opacity group-hover:opacity-100">
              <span className="rounded-lg bg-black/60 px-2.5 py-1 text-xs">查看大图</span>
            </span>
          </button>
        ) : (
          <div className="relative flex h-full w-full flex-col items-center justify-center gap-2 p-4 text-center">
            {task.templateCoverUrl && (
              <img
                src={task.templateCoverUrl}
                alt=""
                aria-hidden
                className="absolute inset-0 h-full w-full object-cover opacity-25"
              />
            )}
            {task.status === "FAILED" ? (
              <div className="relative z-10 flex flex-col items-center gap-1.5">
                <span className="flex h-9 w-9 items-center justify-center rounded-full bg-danger/15 text-danger" aria-hidden>
                  !
                </span>
                <p className="text-sm font-medium text-danger">制作失败</p>
                <p className="text-xs text-muted" data-testid="failure-stage">
                  失败阶段：{stageLabel(task.failure?.stage)}
                </p>
                <p className="max-w-[90%] text-xs text-ink/90" data-testid="failure-message">
                  {task.failure?.message ?? "未知原因"}
                </p>
              </div>
            ) : task.status === "PENDING" ? (
              <div className="relative z-10 flex flex-col items-center gap-1.5">
                <span className="h-2 w-2 rounded-full bg-muted animate-pulse" aria-hidden />
                <p className="text-sm text-muted">等待处理…</p>
              </div>
            ) : task.status === "PROCESSING" ? (
              <div className="relative z-10 flex w-full max-w-[220px] flex-col items-center gap-2">
                <span
                  className="h-6 w-6 animate-spin rounded-full border-2 border-info/30 border-t-info"
                  aria-hidden
                />
                <p className="text-sm text-info" data-testid="processing-stage">
                  处理中 · {stageLabel(task.currentStage)}
                </p>
                <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/10" aria-hidden>
                  <div className="h-full rounded-full bg-info transition-all" style={{ width: `${Math.min(100, Math.max(4, task.progress))}%` }} />
                </div>
              </div>
            ) : (
              <p className="relative z-10 text-sm text-muted">任务不可用</p>
            )}
          </div>
        )}
      </div>

      {/* 信息区 */}
      <div className="flex flex-1 flex-col gap-2 p-3.5">
        <div className="flex items-start justify-between gap-2">
          <h3 id={`task-${task.id}-title`} className="line-clamp-1 text-sm font-medium">
            {task.templateTitle ?? task.templateId}
            <span className="ml-1.5 text-xs font-normal text-dim">#{task.id}</span>
          </h3>
          <StatusBadge status={task.unavailable ? "CANCELLED" : task.status} stage={task.currentStage} />
        </div>

        {/* 查询异常提示：不改变任务状态 */}
        {task.queryError && (
          <div
            role="alert"
            className="flex items-center justify-between gap-2 rounded-lg border border-warn/30 bg-warn/10 px-2.5 py-1.5 text-xs text-warn"
            data-testid="query-error"
          >
            <span>状态暂时无法更新</span>
            {onRetry && (
              <button
                type="button"
                onClick={() => onRetry(task.id)}
                className="rounded px-1.5 py-0.5 font-medium underline underline-offset-2 hover:text-ink"
              >
                重试
              </button>
            )}
          </div>
        )}

        {task.unavailable && (
          <p className="text-xs text-dim">该记录不可用（可能已被移除）</p>
        )}

        {/* 阶段时间线（处理中显示进度步骤；成功/失败可展开） */}
        {!compact && isProcessing && !task.unavailable && (
          <ol className="mt-1 flex items-center gap-1 text-[11px] text-dim" aria-label="处理阶段">
            {STAGE_ORDER.map((st, idx) => {
              const currentIdx = STAGE_ORDER.indexOf(task.currentStage as never);
              const state = idx < currentIdx ? "done" : idx === currentIdx ? "active" : "todo";
              return (
                <li key={st} className="flex flex-1 items-center gap-1" aria-current={state === "active" ? "step" : undefined}>
                  <span
                    className={`h-1.5 flex-1 rounded-full ${
                      state === "done" ? "bg-success/70" : state === "active" ? "bg-info" : "bg-white/10"
                    }`}
                  />
                  <span className={state === "active" ? "text-info" : state === "done" ? "text-success/80" : ""}>
                    {stageLabel(st)}
                  </span>
                </li>
              );
            })}
          </ol>
        )}

        <div className="mt-auto flex items-center justify-between gap-2 pt-1 text-xs text-dim">
          <time dateTime={task.createdAt ?? undefined}>{formatDateTime(task.createdAt)}</time>
          <div className="flex items-center gap-1">
            {onRetry && !isProcessing && !task.unavailable && (
              <button
                type="button"
                onClick={() => onRetry(task.id)}
                className="rounded-lg border border-line px-2 py-1 text-xs text-muted transition-colors hover:border-white/20 hover:text-ink"
                aria-label={`刷新任务 #${task.id} 状态`}
                title="刷新状态"
              >
                刷新
              </button>
            )}
          </div>
        </div>
      </div>

      {/* 结果大图 dialog */}
      {previewOpen && task.resultUrl && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`${title} 结果预览`}
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4"
          onClick={() => setPreviewOpen(false)}
        >
          <div className="relative max-h-full max-w-4xl" onClick={(e) => e.stopPropagation()}>
            <img src={task.resultUrl} alt={`${title} 的结果大图`} className="max-h-[80vh] w-auto rounded-xl" />
            <button
              type="button"
              onClick={() => setPreviewOpen(false)}
              className="absolute -right-3 -top-3 flex h-8 w-8 items-center justify-center rounded-full bg-card text-lg text-ink shadow-lg"
              aria-label="关闭预览"
            >
              ×
            </button>
          </div>
        </div>
      )}
    </article>
  );
}
