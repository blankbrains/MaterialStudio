import type { TemplateCard } from "@/types/api";

export interface ValidationResult {
  ok: boolean;
  message?: string;
}

const MIME_EXT: Record<string, string> = {
  "image/jpeg": ".jpg,.jpeg",
  "image/png": ".png",
  "image/webp": ".webp",
};

export function acceptAttr(template: Pick<TemplateCard, "acceptedMimeTypes">): string {
  return template.acceptedMimeTypes.map((m) => MIME_EXT[m] ?? m).join(",");
}

export function formatBytes(bytes: number): string {
  if (bytes >= 1024 * 1024) {
    const mb = bytes / (1024 * 1024);
    return (Number.isInteger(mb) ? mb : mb.toFixed(1)) + "MB";
  }
  if (bytes >= 1024) return Math.round(bytes / 1024) + "KB";
  return bytes + "B";
}

function mimeLabel(mimes: string[]): string {
  return mimes.map((m) => (m === "image/jpeg" ? "JPG" : m === "image/png" ? "PNG" : m.replace("image/", "").toUpperCase())).join(" / ");
}

function extToMime(name: string): string | null {
  const lower = name.toLowerCase();
  if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
  if (lower.endsWith(".png")) return "image/png";
  if (lower.endsWith(".webp")) return "image/webp";
  return null;
}

export function validateFile(
  file: Pick<File, "name" | "type" | "size">,
  template: Pick<TemplateCard, "acceptedMimeTypes" | "maxFileSizeBytes">,
): ValidationResult {
  const type = file.type || extToMime(file.name) || "";
  const accepted = template.acceptedMimeTypes;
  if (!type || !accepted.includes(type)) {
    return { ok: false, message: `仅支持 ${mimeLabel(accepted)} 图片` };
  }
  if (file.size > template.maxFileSizeBytes) {
    return { ok: false, message: `文件超过 ${formatBytes(template.maxFileSizeBytes)} 限制` };
  }
  return { ok: true };
}
