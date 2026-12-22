package com.materialstudio.upload;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;

import java.util.List;

/**
 * 上传文件校验：大小 + 魔数嗅探（不信任 Content-Type/扩展名）。
 */
public final class UploadValidator {
    private UploadValidator() {
    }

    public record Sniffed(String mimeType, String ext) {}

    /**
     * 依据文件头字节识别真实类型；无法识别返回 null。
     */
    public static Sniffed sniff(byte[] head, int len) {
        if (len >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return new Sniffed("image/jpeg", "jpg");
        }
        if (len >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G'
                && head[4] == 0x0D && head[5] == 0x0A && head[6] == 0x1A && head[7] == 0x0A) {
            return new Sniffed("image/png", "png");
        }
        if (len >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return new Sniffed("image/webp", "webp");
        }
        return null;
    }

    public static Sniffed sniff(byte[] bytes) {
        return sniff(bytes, bytes == null ? 0 : Math.min(bytes.length, 16));
    }

    /**
     * 校验大小与类型，返回嗅探结果。
     *
     * @throws BizException FILE_TOO_LARGE / UNSUPPORTED_MEDIA_TYPE / VALIDATION_FAILED
     */
    public static Sniffed validate(long sizeBytes, byte[] head, List<String> acceptedMimeTypes, long maxFileSizeBytes) {
        if (sizeBytes <= 0) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "文件不能为空");
        }
        if (sizeBytes > maxFileSizeBytes) {
            throw new BizException(ErrorCode.FILE_TOO_LARGE, "文件超过大小限制（最大 " + formatSize(maxFileSizeBytes) + "）");
        }
        Sniffed sniffed = sniff(head, head == null ? 0 : Math.min(head.length, 16));
        if (sniffed == null) {
            throw new BizException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "仅支持 JPG / PNG 图片");
        }
        if (acceptedMimeTypes != null && !acceptedMimeTypes.isEmpty() && !acceptedMimeTypes.contains(sniffed.mimeType())) {
            throw new BizException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "仅支持 " + String.join(" / ", acceptedMimeTypes));
        }
        return sniffed;
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024 * 1024) {
            double mb = bytes / (1024.0 * 1024.0);
            return (mb == Math.floor(mb) ? String.valueOf((long) mb) : String.format("%.1f", mb)) + "MB";
        }
        if (bytes >= 1024) return (bytes / 1024) + "KB";
        return bytes + "B";
    }
}
