// 轮询参数（集中定义，便于测试与调整）
export const POLL_BASE_MS = 1500;
export const POLL_BACKOFF_MS = [3000, 5000] as const;

export function nextPollDelay(consecutiveFailures: number): number {
  if (consecutiveFailures <= 0) return POLL_BASE_MS;
  return POLL_BACKOFF_MS[Math.min(consecutiveFailures - 1, POLL_BACKOFF_MS.length - 1)];
}
