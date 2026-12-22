package com.materialstudio.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.materialstudio.auth.AuthController;
import com.materialstudio.auth.AuthService;
import com.materialstudio.auth.JwtAuthFilter;
import com.materialstudio.auth.JwtTokenProvider;
import com.materialstudio.auth.dto.LoginResponse;
import com.materialstudio.auth.dto.UserView;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.common.GlobalExceptionHandler;
import com.materialstudio.common.TraceIdFilter;
import com.materialstudio.config.AppProperties;
import com.materialstudio.config.SecurityConfig;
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
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@ActiveProfiles("test")
@EnableConfigurationProperties(AppProperties.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, JwtTokenProvider.class, TraceIdFilter.class, GlobalExceptionHandler.class})
class AuthControllerTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired JwtTokenProvider tokenProvider;

    @MockBean AuthService authService;

    private static final UserView DEMO = new UserView(1, "demo", "演示用户", OffsetDateTime.parse("2026-12-01T10:00:00+08:00"));

    @Test
    @DisplayName("登录成功：返回 user+token 并设置 HttpOnly Cookie ms_token")
    void loginSetsCookie() throws Exception {
        when(authService.login(any())).thenReturn(new LoginResponse(DEMO, "jwt-token-value"));

        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"demo\",\"password\":\"demo123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("demo"))
                .andExpect(jsonPath("$.token").value("jwt-token-value"))
                .andReturn();

        String setCookie = result.getResponse().getHeader("Set-Cookie");
        org.junit.jupiter.api.Assertions.assertNotNull(setCookie);
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("ms_token=jwt-token-value"));
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("HttpOnly"));
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("SameSite=Lax"));
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("Path=/"));
    }

    @Test
    @DisplayName("登录失败：401 INVALID_CREDENTIALS 且统一错误体含 traceId")
    void loginInvalidCredentials() throws Exception {
        when(authService.login(any())).thenThrow(new BizException(ErrorCode.INVALID_CREDENTIALS));

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"demo\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"))
                .andExpect(jsonPath("$.traceId").exists())
                .andExpect(header().exists("X-Trace-Id"));
    }

    @Test
    @DisplayName("注册：非法用户名返回 400 VALIDATION_FAILED 与字段错误")
    void registerValidation() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors[*].field", org.hamcrest.Matchers.hasItems("username", "password")));
    }

    @Test
    @DisplayName("注册：用户名已存在返回 409 USERNAME_TAKEN")
    void registerTaken() throws Exception {
        when(authService.register(any())).thenThrow(new BizException(ErrorCode.USERNAME_TAKEN));
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"demo\",\"password\":\"demo123456\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
    }

    @Test
    @DisplayName("注册成功：201 返回用户信息")
    void registerOk() throws Exception {
        when(authService.register(any())).thenReturn(DEMO);
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"demo\",\"password\":\"demo123456\",\"displayName\":\"演示用户\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("demo"))
                .andExpect(jsonPath("$.displayName").value("演示用户"));
    }

    @Test
    @DisplayName("me 匿名访问返回 200 {authenticated:false}")
    void meAnonymous() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
    }

    @Test
    @DisplayName("me 带有效 Bearer token 返回当前用户")
    void meAuthenticated() throws Exception {
        String token = tokenProvider.createToken(1L, "demo");
        when(authService.findView(anyLong())).thenReturn(DEMO);
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.username").value("demo"));
    }

    @Test
    @DisplayName("me 带伪造 token 视为未登录")
    void meInvalidToken() throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer not-a-valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
    }

    @Test
    @DisplayName("logout 返回 204 并清除 Cookie")
    void logoutClearsCookie() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent())
                .andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        org.junit.jupiter.api.Assertions.assertNotNull(setCookie);
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("Max-Age=0"));
        org.junit.jupiter.api.Assertions.assertTrue(setCookie.contains("ms_token="));
    }
}
