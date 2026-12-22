import { describe, expect, it } from "vitest";
import { acceptAttr, formatBytes, validateFile } from "./uploadValidation";

const TEMPLATE = { acceptedMimeTypes: ["image/jpeg", "image/png"], maxFileSizeBytes: 5 * 1024 * 1024 };

function f(name: string, type: string, size: number) {
  return { name, type, size };
}

describe("uploadValidation", () => {
  it("FE-U-14 允许的 PNG 通过", () => {
    expect(validateFile(f("a.png", "image/png", 1024), TEMPLATE)).toEqual({ ok: true });
  });

  it("FE-U-14 允许的 JPEG 通过", () => {
    expect(validateFile(f("a.jpg", "image/jpeg", 1024), TEMPLATE)).toEqual({ ok: true });
  });

  it("FE-U-15 不允许的类型被拒并给出可理解提示", () => {
    const res = validateFile(f("a.gif", "image/gif", 100), TEMPLATE);
    expect(res.ok).toBe(false);
    expect(res.message).toContain("仅支持 JPG / PNG 图片");
  });

  it("FE-U-15 PDF 被拒", () => {
    expect(validateFile(f("a.pdf", "application/pdf", 100), TEMPLATE).ok).toBe(false);
  });

  it("FE-U-16 file.type 为空时按扩展名回退", () => {
    expect(validateFile(f("photo.JPG", "", 1024), TEMPLATE).ok).toBe(true);
    expect(validateFile(f("photo.png", "", 1024), TEMPLATE).ok).toBe(true);
    expect(validateFile(f("photo.txt", "", 1024), TEMPLATE).ok).toBe(false);
  });

  it("FE-U-17 大小边界：等于限制通过；限制 +1 拒绝", () => {
    expect(validateFile(f("a.png", "image/png", 5 * 1024 * 1024), TEMPLATE)).toEqual({ ok: true });
    const res = validateFile(f("a.png", "image/png", 5 * 1024 * 1024 + 1), TEMPLATE);
    expect(res.ok).toBe(false);
    expect(res.message).toContain("5MB");
  });

  it("FE-U-18 同时类型错 + 超大：优先报类型错误", () => {
    const res = validateFile(f("a.gif", "image/gif", 99 * 1024 * 1024), TEMPLATE);
    expect(res.message).toContain("仅支持");
  });

  it("acceptAttr 映射 MIME 到扩展名", () => {
    expect(acceptAttr(TEMPLATE)).toBe(".jpg,.jpeg,.png");
  });

  it("formatBytes 格式化", () => {
    expect(formatBytes(5 * 1024 * 1024)).toBe("5MB");
    expect(formatBytes(2 * 1024 * 1024)).toBe("2MB");
    expect(formatBytes(1536)).toBe("2KB");
    expect(formatBytes(512)).toBe("512B");
  });
});
