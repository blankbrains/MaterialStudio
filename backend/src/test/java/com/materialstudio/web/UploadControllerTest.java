package com.materialstudio.web;

import com.materialstudio.auth.JwtAuthFilter;
import com.materialstudio.auth.JwtTokenProvider;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.common.GlobalExceptionHandler;
import com.materialstudio.common.TraceIdFilter;
import com.materialstudio.config.AppProperties;
import com.materialstudio.config.SecurityConfig;
import com.materialstudio.upload.UploadController;
import com.materialstudio.upload.UploadService;
import com.materialstudio.upload.dto.UploadResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UploadController.class)
@ActiveProfiles("test")
@EnableConfigurationProperties(AppProperties.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, JwtTokenProvider.class, TraceIdFilter.class, GlobalExceptionHandler.class})
class UploadControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokenProvider;
    @MockBean UploadService uploadService;

    private String token() {
        return tokenProvider.createToken(1L, "demo");
    }

    @Test
    @DisplayName("未登录上传：401 UNAUTHENTICATED")
    void uploadUnauthenticated() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1, 2, 3});
        mvc.perform(multipart("/api/uploads").file(file).param("templateId", "demo-postcard").param("slotIndex", "0"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("上传成功：201 返回 assetId/url")
    void uploadOk() throws Exception {
        when(uploadService.upload(anyLong(), anyString(), anyInt(), any()))
                .thenReturn(new UploadResponse(501, "demo-postcard", 0, "a.png", "image/png", 3, "/api/uploads/501/content",
                        OffsetDateTime.parse("2026-12-22T10:00:00+08:00")));
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1, 2, 3});
        mvc.perform(multipart("/api/uploads").file(file).param("templateId", "demo-postcard").param("slotIndex", "0")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assetId").value(501))
                .andExpect(jsonPath("$.url").value("/api/uploads/501/content"));
    }

    @Test
    @DisplayName("类型不支持：415 UNSUPPORTED_MEDIA_TYPE")
    void uploadUnsupportedType() throws Exception {
        when(uploadService.upload(anyLong(), anyString(), anyInt(), any()))
                .thenThrow(new BizException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "仅支持 JPG / PNG 图片"));
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        mvc.perform(multipart("/api/uploads").file(file).param("templateId", "demo-postcard").param("slotIndex", "0")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    @DisplayName("文件超限：413 FILE_TOO_LARGE")
    void uploadTooLarge() throws Exception {
        when(uploadService.upload(anyLong(), anyString(), anyInt(), any()))
                .thenThrow(new BizException(ErrorCode.FILE_TOO_LARGE, "文件超过大小限制（最大 5MB）"));
        MockMultipartFile file = new MockMultipartFile("file", "big.png", "image/png", new byte[]{1});
        mvc.perform(multipart("/api/uploads").file(file).param("templateId", "demo-postcard").param("slotIndex", "0")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
    }

    @Test
    @DisplayName("缺少必填字段 templateId：400 VALIDATION_FAILED")
    void uploadMissingParam() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1});
        mvc.perform(multipart("/api/uploads").file(file).param("slotIndex", "0")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
