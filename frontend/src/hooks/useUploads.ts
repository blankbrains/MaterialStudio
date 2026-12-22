import { useCallback, useEffect, useRef, useState } from "react";
import { api, type AuthUser } from "@/lib/api";
import { errorMessage, isAbortError } from "@/lib/errors";
import { validateFile } from "@/lib/uploadValidation";
import type { TemplateDetail } from "@/types/api";

export type SlotState =
  | { status: "idle" }
  | { status: "uploading"; previewUrl: string; file: File; controller: AbortController; name: string; replacing?: boolean }
  | { status: "uploaded"; assetId: number; previewUrl: string; file?: File; name: string }
  | { status: "error"; message: string; kind: "validation" | "upload"; file?: File; previewUrl?: string; name?: string };

export interface UseUploads {
  slots: SlotState[];
  submitting: boolean;
  submitError: string | null;
  submitNotice: string | null;
  canSubmit: boolean;
  disabledReason: string | null;
  selectFile: (slotIndex: number, file: File) => Promise<void>;
  removeSlot: (slotIndex: number) => Promise<void>;
  retrySlot: (slotIndex: number) => Promise<void>;
  submit: (promptText: string) => Promise<number | null>;
  clearAll: () => void;
  clearError: () => void;
}

/**
 * 模板详情页上传状态机：
 * idle -> uploading -> uploaded / error(上传) ；选择文件校验失败直接 error(校验)
 * 支撑：替换、移除、重试、提交中防重复、卸载时 abort 与 revoke。
 */
function idleSlots(count: number): SlotState[] {
  return Array.from({ length: count }, () => ({ status: "idle" }) as SlotState);
}

export function useUploads(template: TemplateDetail | null): UseUploads {
  const [slots, setSlots] = useState<SlotState[]>(() => idleSlots(template?.requiredImageCount ?? 0));
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [submitNotice, setSubmitNotice] = useState<string | null>(null);
  const slotsRef = useRef<SlotState[]>([]);

  useEffect(() => {
    slotsRef.current = slots;
  }, [slots]);

  // 模板 id/槽位数变化时在渲染期同步重建槽位（避免模板加载后出现一帧空槽位）
  const templateKey = template ? `${template.id}:${template.requiredImageCount}` : "";
  const prevKeyRef = useRef(templateKey);
  if (prevKeyRef.current !== templateKey) {
    prevKeyRef.current = templateKey;
    const next = idleSlots(template?.requiredImageCount ?? 0);
    slotsRef.current = next;
    setSlots(next);
  }

  // 卸载清理：中止所有上传中请求，释放 object URL
  useEffect(() => {
    const live = slotsRef;
    return () => {
      for (const s of live.current) {
        if (s.status === "uploading") s.controller.abort();
        if (s.status === "uploaded" || s.status === "uploading") {
          try { URL.revokeObjectURL(s.previewUrl); } catch { /* noop */ }
        }
      }
    };
  }, []);

  const updateSlot = useCallback((index: number, next: SlotState) => {
    setSlots((prev) => prev.map((s, i) => (i === index ? next : s)));
  }, []);

  const performUpload = useCallback(
    async (index: number, file: File, previous?: SlotState) => {
      if (!template) return;
      const controller = new AbortController();
      const previewUrl = URL.createObjectURL(file);
      const replacing = previous?.status === "uploaded";
      updateSlot(index, { status: "uploading", previewUrl, file, controller, name: file.name, replacing });
      try {
        const res = await api.upload({ templateId: template.id, slotIndex: index, file, signal: controller.signal });
        const oldAssetId = previous?.status === "uploaded" ? previous.assetId : undefined;
        updateSlot(index, { status: "uploaded", assetId: res.assetId, previewUrl, file, name: file.name });
        if (oldAssetId !== undefined && oldAssetId !== res.assetId) {
          // 替换成功后再删除旧素材；删除失败不影响新素材可用
          api.deleteUpload(oldAssetId).catch(() => undefined);
        }
      } catch (e) {
        if (isAbortError(e)) return;
        if (previous?.status === "uploaded") {
          // 替换失败：回滚到旧的已上传素材，保留提示
          try { URL.revokeObjectURL(previewUrl); } catch { /* noop */ }
          updateSlot(index, { ...previous, name: previous.name });
          setSubmitError(`替换失败：${errorMessage(e)}`);
        } else {
          updateSlot(index, { status: "error", kind: "upload", message: errorMessage(e), file, previewUrl, name: file.name });
        }
      }
    },
    [template, updateSlot],
  );

  const selectFile = useCallback(
    async (index: number, file: File) => {
      if (!template || submitting) return;
      const previous = slotsRef.current[index];
      const result = validateFile(file, template);
      if (!result.ok) {
        updateSlot(index, { status: "error", kind: "validation", message: result.message ?? "文件不符合要求", file, name: file.name });
        return;
      }
      await performUpload(index, file, previous);
    },
    [template, submitting, performUpload, updateSlot],
  );

  const removeSlot = useCallback(
    async (index: number) => {
      const current = slotsRef.current[index];
      if (!current) return;
      if (current.status === "uploading") {
        current.controller.abort();
        if (current.previewUrl) { try { URL.revokeObjectURL(current.previewUrl); } catch { /* noop */ } }
        updateSlot(index, { status: "idle" });
        return;
      }
      if (current.status === "uploaded") {
        try {
          await api.deleteUpload(current.assetId);
        } catch (e) {
          setSubmitError(errorMessage(e));
          return; // 409 已用于任务时保持 uploaded
        }
        try { URL.revokeObjectURL(current.previewUrl); } catch { /* noop */ }
        updateSlot(index, { status: "idle" });
        return;
      }
      if (current.status === "error" && current.previewUrl) {
        try { URL.revokeObjectURL(current.previewUrl); } catch { /* noop */ }
      }
      updateSlot(index, { status: "idle" });
    },
    [updateSlot],
  );

  const retrySlot = useCallback(
    async (index: number) => {
      const current = slotsRef.current[index];
      if (!current || current.status !== "error" || !current.file || !template) return;
      const result = validateFile(current.file, template);
      if (!result.ok) {
        updateSlot(index, { ...current, kind: "validation", message: result.message ?? "文件不符合要求" });
        return;
      }
      if (current.previewUrl) { try { URL.revokeObjectURL(current.previewUrl); } catch { /* noop */ } }
      await performUpload(index, current.file);
    },
    [template, performUpload, updateSlot],
  );

  const counts = slots.reduce(
    (acc, s) => {
      if (s.status === "uploaded") acc.uploaded += 1;
      else if (s.status === "uploading") acc.uploading += 1;
      else if (s.status === "error") acc.error += 1;
      return acc;
    },
    { uploaded: 0, uploading: 0, error: 0 },
  );
  const total = template?.requiredImageCount ?? 0;
  const canSubmit = total > 0 && counts.uploaded === total && counts.uploading === 0 && !submitting;
  let disabledReason: string | null = null;
  if (submitting) disabledReason = "提交中…";
  else if (counts.uploading > 0) disabledReason = "图片上传中…";
  else if (counts.error > 0 && counts.uploaded < total) disabledReason = "有图片上传失败，请重试或移除";
  else if (counts.uploaded < total) disabledReason = `还需上传 ${total - counts.uploaded} 张图片`;
  if (canSubmit) disabledReason = null;

  const clearAll = useCallback(() => {
    setSlots((prev) => {
      for (const s of prev) {
        if (s.status === "uploading") s.controller.abort();
        if (s.status === "uploaded" || s.status === "uploading") {
          try { URL.revokeObjectURL(s.previewUrl); } catch { /* noop */ }
        }
      }
      return prev.map(() => ({ status: "idle" }) as SlotState);
    });
  }, []);

  const submit = useCallback(
    async (promptText: string): Promise<number | null> => {
      if (!template || submitting) return null;
      const snapshot = slotsRef.current;
      if (!snapshot.every((s) => s.status === "uploaded")) {
        setSubmitError("请先完成所有图片上传");
        return null;
      }
      setSubmitting(true);
      setSubmitError(null);
      setSubmitNotice(null);
      try {
        const assets = snapshot.map((s, i) => ({ slotIndex: i, assetId: s.status === "uploaded" ? s.assetId : 0 }));
        const res = await api.createTask({
          templateId: template.id,
          assets,
          options: promptText.trim() ? { promptText: promptText.trim() } : undefined,
        });
        clearAll();
        setSubmitNotice(`任务 #${res.taskId} 已受理，正在后台制作`);
        return res.taskId;
      } catch (e) {
        setSubmitError(errorMessage(e));
        return null;
      } finally {
        setSubmitting(false);
      }
    },
    [template, submitting, clearAll],
  );

  return {
    slots,
    submitting,
    submitError,
    submitNotice,
    canSubmit,
    disabledReason,
    selectFile,
    removeSlot,
    retrySlot,
    submit,
    clearAll,
    clearError: () => setSubmitError(null),
  };
}

export type { AuthUser };
