import { ApiError } from "./errors";
import type {
  PageResult,
  TaskStatus,
  TaskSubmitResponse,
  TaskView,
  TemplateDetail,
  TemplateListResponse,
  UploadResponse,
} from "@/types/api";

const BASE = process.env.NEXT_PUBLIC_API_BASE ?? "";

export function apiUrl(path: string): string {
  return `${BASE}${path}`;
}

interface RequestOptions extends Omit<RequestInit, "body"> {
  json?: unknown;
  body?: BodyInit;
}

async function request<T>(path: string, init?: RequestOptions): Promise<T> {
  const headers = new Headers(init?.headers);
  if (init?.json !== undefined) headers.set("Content-Type", "application/json");
  const res = await fetch(apiUrl(path), {
    ...init,
    headers,
    credentials: "include",
    cache: "no-store",
    body: init?.json !== undefined ? JSON.stringify(init.json) : init?.body,
  });
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }
  if (!res.ok) {
    const err = data as { code?: string; message?: string; traceId?: string } | null;
    throw new ApiError(
      res.status,
      err?.code ?? `HTTP_${res.status}`,
      err?.message ?? `请求失败（${res.status}）`,
      err?.traceId,
    );
  }
  return data as T;
}

export interface UploadParams {
  templateId: string;
  slotIndex: number;
  file: File;
  signal?: AbortSignal;
}

export const api = {
  // ---- auth ----
  async me(): Promise<{ authenticated: boolean; user: AuthUser | null }> {
    return request("/api/auth/me");
  },
  async login(username: string, password: string): Promise<{ user: AuthUser; token: string }> {
    return request("/api/auth/login", { method: "POST", json: { username, password } });
  },
  async register(username: string, password: string, displayName?: string): Promise<AuthUser> {
    return request("/api/auth/register", { method: "POST", json: { username, password, displayName } });
  },
  async logout(): Promise<void> {
    await request<void>("/api/auth/logout", { method: "POST" });
  },

  // ---- templates ----
  async listTemplates(category?: string | null, signal?: AbortSignal): Promise<TemplateListResponse> {
    const q = category ? `?category=${encodeURIComponent(category)}` : "";
    return request(`/api/templates${q}`, { signal });
  },
  async getTemplate(id: string, signal?: AbortSignal): Promise<TemplateDetail> {
    return request(`/api/templates/${encodeURIComponent(id)}`, { signal });
  },

  // ---- uploads ----
  async upload(params: UploadParams): Promise<UploadResponse> {
    const form = new FormData();
    form.set("file", params.file);
    form.set("templateId", params.templateId);
    form.set("slotIndex", String(params.slotIndex));
    return request("/api/uploads", { method: "POST", body: form, signal: params.signal });
  },
  async deleteUpload(assetId: number): Promise<void> {
    await request<void>(`/api/uploads/${assetId}`, { method: "DELETE" });
  },

  // ---- tasks ----
  async createTask(
    payload: { templateId: string; assets: { slotIndex: number; assetId: number }[]; options?: { promptText?: string } },
    signal?: AbortSignal,
  ): Promise<TaskSubmitResponse> {
    return request("/api/tasks", { method: "POST", json: payload, signal });
  },
  async getTask(id: number, options?: { signal?: AbortSignal }): Promise<TaskView> {
    return request(`/api/tasks/${id}`, { signal: options?.signal });
  },
  async listTasks(params: { page?: number; size?: number; status?: TaskStatus[] }, signal?: AbortSignal): Promise<PageResult<TaskView>> {
    const sp = new URLSearchParams();
    sp.set("page", String(params.page ?? 0));
    sp.set("size", String(params.size ?? 20));
    if (params.status && params.status.length > 0) sp.set("status", params.status.join(","));
    return request(`/api/tasks?${sp.toString()}`, { signal });
  },
};

export interface AuthUser {
  id: number;
  username: string;
  displayName: string;
  createdAt: string | null;
}
