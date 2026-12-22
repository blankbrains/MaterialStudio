package com.materialstudio.upload;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UploadValidatorTest {
    private static final List<String> ACCEPTED = List.of("image/jpeg", "image/png");

    private static byte[] jpegHead() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0};
    }

    private static byte[] pngHead() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    }

    @Test
    @DisplayName("JPEG 魔数通过，识别为 image/jpeg")
    void jpegSniff() {
        var s = UploadValidator.validate(1024, jpegHead(), ACCEPTED, 5 * 1024 * 1024);
        assertEquals("image/jpeg", s.mimeType());
        assertEquals("jpg", s.ext());
    }

    @Test
    @DisplayName("PNG 魔数通过，识别为 image/png")
    void pngSniff() {
        var s = UploadValidator.validate(1024, pngHead(), ACCEPTED, 5 * 1024 * 1024);
        assertEquals("image/png", s.mimeType());
        assertEquals("png", s.ext());
    }

    @Test
    @DisplayName("文本伪装 .jpg（魔数不符）被拒：UNSUPPORTED_MEDIA_TYPE")
    void textDisguisedAsJpgRejected() {
        byte[] txt = "hello I am not an image".getBytes(StandardCharsets.UTF_8);
        var ex = assertThrows(BizException.class, () -> UploadValidator.validate(txt.length, txt, ACCEPTED, 5 * 1024 * 1024));
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, ex.errorCode());
    }

    @Test
    @DisplayName("大小边界：等于限制通过；限制 +1 抛 FILE_TOO_LARGE")
    void sizeBoundary() {
        long limit = 5 * 1024 * 1024;
        var ok = UploadValidator.validate(limit, jpegHead(), ACCEPTED, limit);
        assertEquals("image/jpeg", ok.mimeType());
        var ex = assertThrows(BizException.class, () -> UploadValidator.validate(limit + 1, jpegHead(), ACCEPTED, limit));
        assertEquals(ErrorCode.FILE_TOO_LARGE, ex.errorCode());
    }

    @Test
    @DisplayName("模板允许列表不含该类型时被拒")
    void templateMimeNotAccepted() {
        var ex = assertThrows(BizException.class,
                () -> UploadValidator.validate(1024, pngHead(), List.of("image/jpeg"), 5 * 1024 * 1024));
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, ex.errorCode());
    }

    @Test
    @DisplayName("空文件被拒：VALIDATION_FAILED")
    void emptyFileRejected() {
        var ex = assertThrows(BizException.class, () -> UploadValidator.validate(0, new byte[0], ACCEPTED, 1024));
        assertEquals(ErrorCode.VALIDATION_FAILED, ex.errorCode());
    }

    @Test
    @DisplayName("WebP 魔数识别，且是否接受取决于模板允许列表")
    void webpSniff() {
        byte[] webp = new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 0, 0, 0, 0};
        var ex = assertThrows(BizException.class, () -> UploadValidator.validate(1024, webp, ACCEPTED, 5 * 1024 * 1024));
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, ex.errorCode());
        var ok = UploadValidator.validate(1024, webp, List.of("image/webp"), 5 * 1024 * 1024);
        assertEquals("image/webp", ok.mimeType());
    }
}
