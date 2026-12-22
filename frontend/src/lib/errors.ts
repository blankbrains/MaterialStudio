export class ApiError extends Error {
  status: number;
  code: string;
  traceId?: string;
  constructor(status: number, code: string, message: string, traceId?: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.traceId = traceId;
  }
}

export function isAbortError(e: unknown): boolean {
  return e instanceof DOMException
    ? e.name === "AbortError"
    : typeof e === "object" && e !== null && (e as { name?: string }).name === "AbortError";
}

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) return e.message || "请求失败";
  if (e instanceof TypeError) return "网络异常，请检查网络连接";
  if (e instanceof Error) return e.message || "请求失败";
  return "请求失败";
}
