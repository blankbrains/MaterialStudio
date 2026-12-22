package com.materialstudio.web;

import com.materialstudio.auth.JwtAuthFilter;
import com.materialstudio.auth.JwtTokenProvider;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.common.GlobalExceptionHandler;
import com.materialstudio.common.PageResult;
import com.materialstudio.common.TraceIdFilter;
import com.materialstudio.config.AppProperties;
import com.materialstudio.config.SecurityConfig;
import com.materialstudio.task.TaskController;
import com.materialstudio.task.TaskQueryService;
import com.materialstudio.task.TaskService;
import com.materialstudio.task.dto.TaskDetailView;
import com.materialstudio.task.dto.TaskFailureView;
import com.materialstudio.task.dto.TaskSubmitResponse;
import com.materialstudio.task.dto.TaskSubmitRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TaskController.class)
@ActiveProfiles("test")
@EnableConfigurationProperties(AppProperties.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, JwtTokenProvider.class, TraceIdFilter.class, GlobalExceptionHandler.class})
class TaskControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokenProvider;
    @MockBean TaskService taskService;
    @MockBean TaskQueryService queryService;

    private String token() {
        return tokenProvider.createToken(1L, "demo");
    }

    private static final String SUBMIT_BODY = "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":501},{\"slotIndex\":1,\"assetId\":502}],\"options\":{\"promptText\":\"海边的夏天\"}}";

    private static final TaskDetailView DETAIL = new TaskDetailView(42, "demo-postcard", "旅行明信片",
            "/demo/covers/demo-postcard.png", "PROCESSING", "GENERATE", 35, "海边的夏天", null, null,
            List.of(), OffsetDateTime.parse("2026-12-22T10:00:00+08:00"), null, null);

    @Test
    @DisplayName("未登录提交：401")
    void submitUnauthenticated() throws Exception {
        mvc.perform(post("/api/tasks").contentType(MediaType.APPLICATION_JSON).content(SUBMIT_BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(taskService);
    }

    @Test
    @DisplayName("提交成功：202 且返回 taskId/status/statusUrl")
    void submitAccepted() throws Exception {
        when(taskService.submit(eq(1L), any(TaskSubmitRequest.class))).thenReturn(new TaskSubmitResponse(
                42, "PENDING", "QUEUED", OffsetDateTime.parse("2026-12-22T10:00:00+08:00"), "/api/tasks/42"));

        mvc.perform(post("/api/tasks").header("Authorization", "Bearer " + token())
                        .contentType(MediaType.APPLICATION_JSON).content(SUBMIT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.taskId").value(42))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.currentStage").value("QUEUED"))
                .andExpect(jsonPath("$.statusUrl").value("/api/tasks/42"));
    }

    @Test
    @DisplayName("提交参数缺失：400 VALIDATION_FAILED（不进入 Service）")
    void submitValidation() throws Exception {
        mvc.perform(post("/api/tasks").header("Authorization", "Bearer " + token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"templateId\":\"demo-postcard\",\"assets\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(taskService);
    }

    @Test
    @DisplayName("提交业务校验失败（数量不符 400）：返回服务端消息")
    void submitBadRequest() throws Exception {
        when(taskService.submit(anyLong(), any())).thenThrow(new BizException(ErrorCode.VALIDATION_FAILED,
                "图片数量不满足模板要求（需要 2 张，收到 1 张）"));
        mvc.perform(post("/api/tasks").header("Authorization", "Bearer " + token())
                        .contentType(MediaType.APPLICATION_JSON).content(SUBMIT_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("图片数量不满足模板要求（需要 2 张，收到 1 张）"));
    }

    @Test
    @DisplayName("查询任务：返回状态、阶段、失败信息")
    void getTask() throws Exception {
        TaskDetailView failed = new TaskDetailView(43, "demo-postcard", "旅行明信片", null, "FAILED", "GENERATE", 35,
                null, null, new TaskFailureView("GENERATE", "MOCK_INJECTED", "模拟生成失败（mock）"), List.of(),
                OffsetDateTime.parse("2026-12-22T10:00:00+08:00"), null, OffsetDateTime.parse("2026-12-22T10:00:05+08:00"));
        when(queryService.getDetail(1L, 43L)).thenReturn(failed);

        mvc.perform(get("/api/tasks/43").header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failure.stage").value("GENERATE"))
                .andExpect(jsonPath("$.failure.code").value("MOCK_INJECTED"))
                .andExpect(jsonPath("$.failure.message").value("模拟生成失败（mock）"));
    }

    @Test
    @DisplayName("查询不存在的任务/非本人任务：404 TASK_NOT_FOUND")
    void getTaskNotFound() throws Exception {
        when(queryService.getDetail(1L, 999L)).thenThrow(new BizException(ErrorCode.TASK_NOT_FOUND));
        mvc.perform(get("/api/tasks/999").header("Authorization", "Bearer " + token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
    }

    @Test
    @DisplayName("历史列表：返回分页结构并透传 status 过滤（逗号分隔）")
    void listTasks() throws Exception {
        when(queryService.page(eq(1L), eq(0), eq(20), anyList()))
                .thenReturn(PageResult.of(List.of(DETAIL), 0, 20, 7));
        mvc.perform(get("/api/tasks").param("page", "0").param("size", "20").param("status", "PENDING,PROCESSING")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(42))
                .andExpect(jsonPath("$.total").value(7))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    @DisplayName("历史列表无 status 参数：statuses 为 null")
    @SuppressWarnings("null")
    void listTasksNoFilter() throws Exception {
        when(queryService.page(eq(1L), eq(0), eq(20), eq(null)))
                .thenReturn(PageResult.of(List.of(DETAIL), 0, 20, 1));
        mvc.perform(get("/api/tasks").header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }
}
