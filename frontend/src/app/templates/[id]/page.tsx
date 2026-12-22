"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { ImageSlot } from "@/components/ImageSlot";
import { SkeletonLines } from "@/components/Skeleton";
import { TaskCard } from "@/components/TaskCard";
import { useUploads } from "@/hooks/useUploads";
import { api } from "@/lib/api";
import { ApiError, errorMessage } from "@/lib/errors";
import { formatBytes } from "@/lib/uploadValidation";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";
import type { TemplateDetail } from "@/types/api";

export default function TemplateDetailPage() {
  const params = useParams<{ id: string }>();
  const templateId = params?.id ?? "";
  const router = useRouter();
  const authStatus = useAuthStore((s) => s.status);

  const [template, setTemplate] = useState<TemplateDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const uploads = useUploads(template);
  const [promptText, setPromptText] = useState("");
  const submitLockRef = useRef(false);

  const byId = useTaskStore((s) => s.byId);
  const order = useTaskStore((s) => s.order);
  const addOptimistic = useTaskStore((s) => s.addOptimistic);
  const requestRefresh = useTaskStore((s) => s.requestRefresh);

  const myTasks = useMemo(
    () => order.map((id) => byId[id]).filter(Boolean).slice(0, 8),
    [order, byId],
  );

  useEffect(() => {
    if (!templateId) return;
    const ctrl = new AbortController();
    setLoading(true);
    setNotFound(false);
    setError(null);
    api
      .getTemplate(templateId, ctrl.signal)
      .then((t) => {
        setTemplate(t);
        setLoading(false);
      })
      .catch((e) => {
        if (ctrl.signal.aborted) return;
        if (e instanceof ApiError && e.status === 404) {
          setNotFound(true);
        } else {
          setError(errorMessage(e));
        }
        setLoading(false);
      });
    return () => ctrl.abort();
  }, [templateId, reloadNonce]);

  const handleSubmit = useCallback(
    async (e: React.FormEvent) => {
      e.preventDefault();
      if (submitLockRef.current || !uploads.canSubmit || !template) return;
      submitLockRef.current = true;
      try {
        const taskId = await uploads.submit(promptText);
        if (taskId != null) {
          addOptimistic(taskId, {
            templateId: template.id,
            templateTitle: template.title,
            templateCoverUrl: template.coverUrl,
            promptText: promptText.trim() || null,
            status: "PENDING",
            currentStage: "QUEUED",
          });
          requestRefresh(taskId);
          setPromptText("");
        }
      } finally {
        submitLockRef.current = false;
      }
    },
    [uploads, template, promptText, addOptimistic, requestRefresh],
  );

  // 首张已上传图片作为大图预览（参考 UI-02）
  const heroPreview = useMemo(() => {
    for (const s of uploads.slots) {
      if (s.status === "uploaded" || s.status === "uploading") return s.previewUrl;
    }
    return null;
  }, [uploads.slots]);

  if (loading) {
    return (
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_420px]" aria-busy="true" aria-label="模板加载中">
        <div className="space-y-4">
          <div className="ms-skeleton h-6 w-40 rounded" />
          <div className="ms-skeleton aspect-[3/2] w-full rounded-2xl" />
          <SkeletonLines lines={3} />
        </div>
        <div className="space-y-3">
          <div className="ms-skeleton h-5 w-24 rounded" />
          <div className="ms-skeleton h-48 w-full rounded-2xl" />
        </div>
      </div>
    );
  }

  if (notFound) {
    return (
      <div className="mx-auto max-w-lg py-16 text-center" data-testid="template-not-found">
        <p className="text-5xl font-bold text-dim">404</p>
        <h1 className="mt-3 text-xl font-semibold">模板不存在或已下架</h1>
        <p className="mt-2 text-sm text-muted">请返回模板广场选择其它模板。</p>
        <Link href="/" className="mt-5 inline-block rounded-lg bg-accent px-4 py-2 text-sm font-medium text-accent-ink hover:bg-accent-hover">
          返回模板列表
        </Link>
      </div>
    );
  }

  if (error || !template) {
    return (
      <ErrorState
        title="模板加载失败"
        message={error ?? "未知错误"}
        onRetry={() => setReloadNonce((n) => n + 1)}
      />
    );
  }

  const needLogin = authStatus === "anonymous";

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_420px]">
      {/* ===== 左：详情与制作（参考 UI-02） ===== */}
      <section aria-labelledby="template-title" className="min-w-0">
        <Link href="/" className="mb-3 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <span aria-hidden>‹</span> 返回模板列表
        </Link>

        <div className="overflow-hidden rounded-2xl border border-line bg-card">
          <div className="relative aspect-[3/2] w-full overflow-hidden bg-bg-elev">
            {heroPreview ? (
              <img src={heroPreview} alt="已上传素材预览" className="h-full w-full object-cover" />
            ) : (
              <img src={template.coverUrl} alt={`${template.title} 示例封面`} className="h-full w-full object-cover" />
            )}
            <span className="absolute left-3 top-3 rounded-full bg-black/60 px-2.5 py-0.5 text-xs text-white backdrop-blur">
              {template.category}
            </span>
          </div>

          <div className="space-y-4 p-4 sm:p-5">
            <div>
              <h1 id="template-title" className="text-xl font-semibold">
                {template.title}
              </h1>
              <p className="mt-1 text-sm text-muted">{template.description}</p>
            </div>

            {/* 素材要求 */}
            <ul className="grid grid-cols-2 gap-2 text-xs sm:grid-cols-4" aria-label="素材要求">
              <li className="rounded-lg bg-bg-elev px-3 py-2">
                <p className="text-dim">图片数量</p>
                <p className="mt-0.5 text-sm text-ink">需要 {template.requiredImageCount} 张</p>
              </li>
              <li className="rounded-lg bg-bg-elev px-3 py-2">
                <p className="text-dim">格式</p>
                <p className="mt-0.5 text-sm text-ink">
                  {template.acceptedMimeTypes.map((m) => (m === "image/jpeg" ? "JPG" : m === "image/png" ? "PNG" : m)).join(" / ")}
                </p>
              </li>
              <li className="rounded-lg bg-bg-elev px-3 py-2">
                <p className="text-dim">单张大小</p>
                <p className="mt-0.5 text-sm text-ink">≤ {formatBytes(template.maxFileSizeBytes)}</p>
              </li>
              <li className="rounded-lg bg-bg-elev px-3 py-2">
                <p className="text-dim">预计耗时</p>
                <p className="mt-0.5 text-sm text-ink">约 {template.estimatedSeconds} 秒</p>
              </li>
            </ul>

            {needLogin && (
              <div className="flex items-center justify-between gap-3 rounded-xl border border-accent/30 bg-accent/10 px-3.5 py-2.5 text-sm">
                <span className="text-ink/90">上传素材与提交任务需要先登录（可使用演示账号）</span>
                <Link
                  href={`/login?redirect=/templates/${template.id}`}
                  className="shrink-0 rounded-lg bg-accent px-3 py-1.5 text-xs font-medium text-accent-ink hover:bg-accent-hover"
                >
                  去登录
                </Link>
              </div>
            )}

            <form onSubmit={handleSubmit} className="space-y-4" noValidate>
              <div>
                <div className="mb-2 flex items-center justify-between">
                  <h2 className="text-sm font-medium">上传素材</h2>
                  <span className="text-xs text-dim">
                    已上传 {uploads.slots.filter((s) => s.status === "uploaded").length} / {template.requiredImageCount}
                  </span>
                </div>
                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  {uploads.slots.map((slot, i) => (
                    <ImageSlot
                      key={i}
                      index={i}
                      slot={slot}
                      template={template}
                      meta={template.slots?.find((s) => s.slotIndex === i)}
                      disabled={needLogin || uploads.submitting}
                      onSelect={(idx, file) => {
                        if (needLogin) {
                          router.push(`/login?redirect=/templates/${template.id}`);
                          return;
                        }
                        void uploads.selectFile(idx, file);
                      }}
                      onRemove={(idx) => void uploads.removeSlot(idx)}
                      onRetry={(idx) => void uploads.retrySlot(idx)}
                    />
                  ))}
                </div>
              </div>

              <div>
                <label htmlFor="prompt-text" className="mb-1.5 block text-sm font-medium">
                  文案（可选）
                </label>
                <input
                  id="prompt-text"
                  type="text"
                  value={promptText}
                  onChange={(e) => setPromptText(e.target.value.slice(0, 200))}
                  maxLength={200}
                  placeholder="例如：海边的夏天"
                  className="w-full rounded-xl border border-line bg-bg-elev px-3.5 py-2.5 text-sm text-ink placeholder:text-dim focus:border-accent focus:outline-none"
                  aria-describedby="prompt-count"
                />
                <p id="prompt-count" className="mt-1 text-right text-[11px] text-dim">
                  {promptText.length} / 200
                </p>
              </div>

              {uploads.submitError && (
                <p role="alert" className="rounded-lg border border-danger/30 bg-danger/10 px-3 py-2 text-sm text-danger">
                  {uploads.submitError}
                </p>
              )}
              {uploads.submitNotice && (
                <p role="status" aria-live="polite" className="rounded-lg border border-success/30 bg-success/10 px-3 py-2 text-sm text-success">
                  {uploads.submitNotice}
                </p>
              )}

              <div>
                <button
                  type="submit"
                  disabled={!uploads.canSubmit || needLogin}
                  aria-describedby="submit-reason"
                  className="flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-accent text-sm font-semibold text-accent-ink transition-colors hover:bg-accent-hover disabled:cursor-not-allowed disabled:opacity-45"
                >
                  {uploads.submitting ? "提交中…" : "开始制作"}
                </button>
                <p id="submit-reason" className="mt-1.5 text-center text-xs text-dim">
                  {needLogin
                    ? "登录后可提交任务"
                    : uploads.disabledReason ?? "素材已就绪，提交后可在后台制作，期间可继续浏览或创建新任务"}
                </p>
              </div>
            </form>
          </div>
        </div>
      </section>

      {/* ===== 右：我的制作记录（参考 UI-03） ===== */}
      <aside aria-label="我的制作记录" className="min-w-0">
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-base font-medium">制作记录</h2>
          <button
            type="button"
            onClick={() => requestRefresh()}
            className="rounded-lg border border-line px-2.5 py-1 text-xs text-muted hover:border-white/20 hover:text-ink"
            aria-label="立即刷新所有任务状态"
          >
            刷新
          </button>
        </div>
        {myTasks.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-line bg-card/40 px-5 py-10 text-center text-sm text-muted">
            {needLogin ? "登录后这里会显示你的制作任务。" : "还没有制作记录。上传素材并提交任务后，进度会显示在这里。"}
          </div>
        ) : (
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-1 xl:grid-cols-2">
            {myTasks.map((t) => (
              <TaskCard key={t.id} task={t} compact onRetry={() => requestRefresh(t.id)} />
            ))}
          </div>
        )}
      </aside>
    </div>
  );
}
