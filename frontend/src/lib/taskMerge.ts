import type { TaskStatus, TaskView } from "@/types/api";

export const TERMINAL_STATUSES: ReadonlySet<TaskStatus> = new Set<TaskStatus>([
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "EXPIRED",
]);

export function isTerminal(status: TaskStatus): boolean {
  return TERMINAL_STATUSES.has(status);
}

export interface TaskQueryError {
  message: string;
  since: number;
}

export type ClientTask = TaskView & {
  /** 查询异常：与任务本身的 failure 严格区分，不修改 status/failure */
  queryError?: TaskQueryError | null;
  /** 任务记录在服务端不可用（404） */
  unavailable?: boolean;
};

export type TaskMap = Record<number, ClientTask>;

/**
 * 合并服务端快照与本地任务（纯函数）。
 * 规则：
 * 1. 本地已是终态：拒绝任何非终态快照（乱序旧响应）；同终态也保留本地（终态不可逆）。
 * 2. 本地非终态、服务端非终态：以服务端为准，progress 不回退。
 * 3. 本地非终态、服务端终态：采用服务端终态。
 * 4. 成功合并后清除 queryError（查询恢复）；不改动 failure。
 */
export function mergeTask(existing: ClientTask | undefined, incoming: TaskView): ClientTask {
  const cleanIncoming: ClientTask = { ...incoming, queryError: null };
  if (!existing) return cleanIncoming;

  if (isTerminal(existing.status)) {
    if (isTerminal(incoming.status)) {
      // 终态不可逆：保留已到达的终态；但清掉可能残留的查询异常
      return { ...existing, queryError: null };
    }
    return { ...existing, queryError: null };
  }

  if (isTerminal(incoming.status)) return cleanIncoming;

  return {
    ...cleanIncoming,
    progress: Math.max(existing.progress ?? 0, incoming.progress ?? 0),
    queryError: null,
  };
}

/** 将服务端历史列表合并进现有 map：本地终态优先，其余以服务端为准。 */
export function mergeSnapshot(existing: TaskMap, items: TaskView[]): { byId: TaskMap; order: number[] } {
  const byId: TaskMap = {};
  for (const item of items) {
    const prev = existing[item.id];
    const merged = prev && isTerminal(prev.status) && !isTerminal(item.status)
      ? { ...prev, queryError: null }
      : mergeTask(prev, item);
    byId[item.id] = merged;
  }
  // 保留本地已有、但不在本次快照里的任务（例如刚提交尚未进入第一页/分页未覆盖）
  for (const key of Object.keys(existing)) {
    const id = Number(key);
    if (byId[id] === undefined) byId[id] = existing[id];
  }
  const order = Object.values(byId)
    .sort((a, b) => compareDesc(a, b))
    .map((t) => t.id);
  return { byId, order };
}

function compareDesc(a: ClientTask, b: ClientTask): number {
  const ta = a.createdAt ? Date.parse(a.createdAt) : 0;
  const tb = b.createdAt ? Date.parse(b.createdAt) : 0;
  if (ta !== tb) return tb - ta;
  return b.id - a.id;
}

export function pendingTaskIds(byId: TaskMap, order: number[]): number[] {
  return order.filter((id) => {
    const t = byId[id];
    return t != null && !isTerminal(t.status) && !t.unavailable;
  });
}
