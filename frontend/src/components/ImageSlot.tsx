"use client";

import { useId, useRef } from "react";
import type { SlotState } from "@/hooks/useUploads";
import { acceptAttr, formatBytes } from "@/lib/uploadValidation";
import type { TemplateDetail, TemplateSlot } from "@/types/api";

export interface ImageSlotProps {
  index: number;
  slot: SlotState;
  template: TemplateDetail;
  meta?: TemplateSlot;
  disabled?: boolean;
  onSelect: (index: number, file: File) => void;
  onRemove: (index: number) => void;
  onRetry: (index: number) => void;
}

export function ImageSlot({ index, slot, template, meta, disabled, onSelect, onRemove, onRetry }: ImageSlotProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const reactId = useId();
  const inputId = `slot-file-${index}-${reactId.replace(/:/g, "")}`;
  const hintId = `slot-hint-${index}-${reactId.replace(/:/g, "")}`;
  const label = meta?.label ?? `图片 ${index + 1}`;
  const ariaLabel = `第 ${index + 1} 张图片${meta?.label ? "：" + meta.label : ""}`;

  const openPicker = () => {
    if (disabled) return;
    inputRef.current?.click();
  };

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) onSelect(index, file);
    // 允许重复选择同一文件
    e.target.value = "";
  };

  const input = (
    <input
      ref={inputRef}
      id={inputId}
      type="file"
      accept={acceptAttr(template)}
      className="sr-only-input"
      aria-label={ariaLabel}
      aria-describedby={hintId}
      disabled={disabled}
      onChange={handleChange}
      data-testid={`file-input-${index}`}
    />
  );

  return (
    <div
      role="group"
      aria-label={ariaLabel}
      className="relative overflow-hidden rounded-xl border border-line bg-bg-elev"
      data-testid={`image-slot-${index}`}
    >
      {input}

      {slot.status === "idle" && (
        <label
          htmlFor={inputId}
          className="flex aspect-[4/3] w-full cursor-pointer flex-col items-center justify-center gap-2 p-4 text-center transition-colors hover:bg-card focus-within:outline focus-within:outline-2 focus-within:outline-accent"
          data-testid={`slot-pick-${index}`}
        >
          <span className="flex h-10 w-10 items-center justify-center rounded-full bg-card text-muted text-lg" aria-hidden>
            +
          </span>
          <span className="text-sm text-ink">点击上传图片</span>
          <span className="text-xs text-dim">{label}</span>
          <span id={hintId} className="text-[11px] text-dim">
            {template.acceptedMimeTypes.map((m) => (m === "image/jpeg" ? "JPG" : m === "image/png" ? "PNG" : m)).join(" / ")}
            ，最大 {formatBytes(template.maxFileSizeBytes)}
            {meta?.hint ? ` · ${meta.hint}` : ""}
          </span>
        </label>
      )}

      {slot.status === "uploading" && (
        <div className="relative aspect-[4/3] w-full" aria-busy="true">
          <img src={slot.previewUrl} alt={`正在上传：${slot.name}`} className="h-full w-full object-cover opacity-60" />
          <div className="absolute inset-0 flex flex-col items-center justify-center gap-2 bg-black/50">
            <span className="h-6 w-6 animate-spin rounded-full border-2 border-white/30 border-t-white" aria-hidden />
            <span className="text-sm text-white">上传中…</span>
          </div>
        </div>
      )}

      {slot.status === "uploaded" && (
        <div className="relative aspect-[4/3] w-full">
          <img src={slot.previewUrl} alt={`已上传：${slot.name}`} className="h-full w-full object-cover" />
          <div className="absolute inset-x-0 bottom-0 flex items-center justify-between gap-2 bg-gradient-to-t from-black/80 to-transparent px-2.5 py-2">
            <span className="truncate text-xs text-white/90">{slot.name}</span>
            <div className="flex shrink-0 items-center gap-1.5">
              <button
                type="button"
                onClick={openPicker}
                disabled={disabled}
                className="rounded-md bg-black/60 px-2 py-1 text-xs text-white hover:bg-black/80 disabled:opacity-50"
                aria-label={`替换第 ${index + 1} 张图片`}
              >
                替换
              </button>
              <button
                type="button"
                onClick={() => onRemove(index)}
                disabled={disabled}
                className="rounded-md bg-black/60 px-2 py-1 text-xs text-white hover:bg-danger/80 disabled:opacity-50"
                aria-label={`移除第 ${index + 1} 张图片`}
              >
                移除
              </button>
            </div>
          </div>
        </div>
      )}

      {slot.status === "error" && (
        <div className="flex aspect-[4/3] w-full flex-col items-center justify-center gap-2 p-4 text-center" role="alert">
          <span className="flex h-9 w-9 items-center justify-center rounded-full bg-danger/15 text-danger" aria-hidden>
            !
          </span>
          <p className="text-sm text-danger" data-testid={`slot-error-${index}`}>
            {slot.message}
          </p>
          <p className="text-xs text-dim">{label}</p>
          <div className="mt-1 flex items-center gap-2">
            {slot.kind === "upload" && slot.file && (
              <button
                type="button"
                onClick={() => onRetry(index)}
                disabled={disabled}
                className="rounded-lg border border-line px-2.5 py-1 text-xs text-ink hover:border-white/20 disabled:opacity-50"
              >
                重试
              </button>
            )}
            <button
              type="button"
              onClick={openPicker}
              disabled={disabled}
              className="rounded-lg border border-line px-2.5 py-1 text-xs text-ink hover:border-white/20 disabled:opacity-50"
            >
              重新选择
            </button>
            <button
              type="button"
              onClick={() => onRemove(index)}
              disabled={disabled}
              className="rounded-lg px-2.5 py-1 text-xs text-muted hover:text-ink disabled:opacity-50"
              aria-label={`移除第 ${index + 1} 张图片`}
            >
              移除
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
