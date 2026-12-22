package com.materialstudio.web;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.common.GlobalExceptionHandler;
import com.materialstudio.common.TraceIdFilter;
import com.materialstudio.config.AppProperties;
import com.materialstudio.config.SecurityConfig;
import com.materialstudio.auth.JwtAuthFilter;
import com.materialstudio.auth.JwtTokenProvider;
import com.materialstudio.template.TemplateController;
import com.materialstudio.template.TemplateService;
import com.materialstudio.template.dto.TemplateCardView;
import com.materialstudio.template.dto.TemplateDetailView;
import com.materialstudio.template.dto.TemplateListView;
import com.materialstudio.template.dto.TemplateSlotView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TemplateController.class)
@ActiveProfiles("test")
@EnableConfigurationProperties(AppProperties.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, JwtTokenProvider.class, TraceIdFilter.class, GlobalExceptionHandler.class})
class TemplateControllerTest {

    @Autowired MockMvc mvc;
    @MockBean TemplateService templateService;

    private static final TemplateCardView CARD = new TemplateCardView("demo-postcard", "旅行明信片", "创意图片",
            "/demo/covers/demo-postcard.png", "desc", 2, List.of("image/jpeg", "image/png"), 5242880L, "3:2", 10);

    @Test
    @DisplayName("模板列表（公开）：返回 categories/activeCategory/items 结构")
    void list() throws Exception {
        when(templateService.list(eq(null))).thenReturn(new TemplateListView(
                List.of("创意图片", "节日贺卡", "宠物生活", "旅行风景"), null, List.of(CARD)));

        mvc.perform(get("/api/templates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(4))
                .andExpect(jsonPath("$.activeCategory").doesNotExist())
                .andExpect(jsonPath("$.items[0].id").value("demo-postcard"))
                .andExpect(jsonPath("$.items[0].requiredImageCount").value(2))
                .andExpect(jsonPath("$.items[0].acceptedMimeTypes[0]").value("image/jpeg"));
    }

    @Test
    @DisplayName("模板列表（按分类）：传递 category 并回显 activeCategory")
    void listByCategory() throws Exception {
        when(templateService.list(eq("节日贺卡"))).thenReturn(new TemplateListView(
                List.of("创意图片", "节日贺卡"), "节日贺卡", List.of(CARD)));
        mvc.perform(get("/api/templates").param("category", "节日贺卡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeCategory").value("节日贺卡"))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("模板详情：返回 slots 与示例图")
    void detail() throws Exception {
        TemplateDetailView detail = new TemplateDetailView("demo-postcard", "旅行明信片", "创意图片",
                "/demo/covers/demo-postcard.png", "desc", 2, List.of("image/jpeg", "image/png"), 5242880L,
                "3:2", 10, "/demo/samples/demo-postcard.png",
                List.of(new TemplateSlotView(0, "主图", "hint0"), new TemplateSlotView(1, "配图", "hint1")));
        when(templateService.detail("demo-postcard")).thenReturn(detail);

        mvc.perform(get("/api/templates/demo-postcard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("旅行明信片"))
                .andExpect(jsonPath("$.slots.length()").value(2))
                .andExpect(jsonPath("$.slots[0].label").value("主图"))
                .andExpect(jsonPath("$.sampleImageUrl").value("/demo/samples/demo-postcard.png"));
    }

    @Test
    @DisplayName("模板不存在：404 TEMPLATE_NOT_FOUND")
    void detailNotFound() throws Exception {
        when(templateService.detail(anyString())).thenThrow(new BizException(ErrorCode.TEMPLATE_NOT_FOUND));
        mvc.perform(get("/api/templates/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("模板不存在或已下架"));
    }
}
