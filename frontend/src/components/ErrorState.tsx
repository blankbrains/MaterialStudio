"use client";

export function ErrorState({
  title = "加载失败",
  message,
  onRetry,
  retryLabel = "重试",
}: {
  title?: string;
  message?: string;
  onRetry?: () => void;
  retryLabel?: string;
}) {
  return (
    <div
      role="alert"
      className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-danger/30 bg-danger/5 px-6 py-12 text-center"
      data-testid="error-state"
    >
      <div className="flex h-11 w-11 items-center justify-center rounded-full bg-danger/15 text-danger" aria-hidden>
        !
      </div>
      <p className="text-base font-medium text-ink">{title}</p>
      {message && <p className="max-w-md text-sm text-muted">{message}</p>}
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-1 rounded-lg border border-line px-4 py-2 text-sm text-ink hover:border-white/25"
        >
          {retryLabel}
        </button>
      )}
    </div>
  );
}
