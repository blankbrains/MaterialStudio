package com.materialstudio.web;

import com.materialstudio.auth.JwtAuthFilter;
import com.materialstudio.auth.JwtTokenProvider;
import com.materialstudio.common.GlobalExceptionHandler;
import com.materialstudio.common.TraceIdFilter;
import com.materialstudio.config.AppProperties;
import com.materialstudio.config.SecurityConfig;
import com.materialstudio.simulation.MockScenarioController;
import com.materialstudio.simulation.MockScenarioRegistry;
import com.materialstudio.simulation.SimulationDefaults;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = MockScenarioController.class)
@ActiveProfiles("test")
@EnableConfigurationProperties(AppProperties.class)
@Import({SecurityConfig.class, TraceIdFilter.class, GlobalExceptionHandler.class, JwtAuthFilter.class, JwtTokenProvider.class, MockScenarioControllerTest.Config.class})
class MockScenarioControllerTest {

    @TestConfiguration
    static class Config {
        @Bean SimulationDefaults simulationDefaults(AppProperties props) { return new SimulationDefaults(props); }
        @Bean MockScenarioRegistry mockScenarioRegistry(SimulationDefaults d, AppProperties p) { return new MockScenarioRegistry(d, p); }
    }

    @Autowired MockMvc mvc;

    private static final String TOKEN = "test-mock-token"; // application-test.yml 中的 app.mock.token

    @Test
    @DisplayName("GET 场景：需要正确 token；返回生效耗时与 null 注入")
    void getScenario() throws Exception {
        mvc.perform(get("/api/_mock/scenario").header("X-Mock-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durations.ASSET_CHECK").value(20))
                .andExpect(jsonPath("$.durations.GENERATE").value(40))
                .andExpect(jsonPath("$.durations.FINALIZE").value(20))
                .andExpect(jsonPath("$.failStage").isEmpty())
                .andExpect(jsonPath("$.pauseAt").isEmpty());
    }

    @Test
    @DisplayName("token 错误：403 FORBIDDEN")
    void wrongToken() throws Exception {
        mvc.perform(get("/api/_mock/scenario").header("X-Mock-Token", "nope"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("PUT 设置 failStage=GENERATE：之后 DEFAULT 场景保持，可重复触发")
    void putFailStage() throws Exception {
        mvc.perform(put("/api/_mock/scenario").header("X-Mock-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"failStage\":\"GENERATE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failStage").value("GENERATE"));
        mvc.perform(get("/api/_mock/scenario").header("X-Mock-Token", TOKEN))
                .andExpect(jsonPath("$.failStage").value("GENERATE"));
        // 清理，避免影响其它用例
        mvc.perform(delete("/api/_mock/scenario").header("X-Mock-Token", TOKEN)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("PUT 耗时局部合并 + 自定义失败消息")
    void putDurationsAndMessage() throws Exception {
        mvc.perform(put("/api/_mock/scenario").header("X-Mock-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"durations\":{\"GENERATE\":5000},\"failStage\":\"GENERATE\",\"failMessage\":\"显卡驱动异常（模拟）\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durations.GENERATE").value(5000))
                .andExpect(jsonPath("$.durations.ASSET_CHECK").value(20))
                .andExpect(jsonPath("$.failMessage").value("显卡驱动异常（模拟）"));
        mvc.perform(delete("/api/_mock/scenario").header("X-Mock-Token", TOKEN)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("PUT 非法 failStage：400 VALIDATION_FAILED")
    void putInvalidStage() throws Exception {
        mvc.perform(put("/api/_mock/scenario").header("X-Mock-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"failStage\":\"NOPE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("PUT 负耗时：400")
    void putNegativeDuration() throws Exception {
        mvc.perform(put("/api/_mock/scenario").header("X-Mock-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"durations\":{\"GENERATE\":-1}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DELETE 重置场景：耗时回到默认、注入清空")
    void resetScenario() throws Exception {
        mvc.perform(put("/api/_mock/scenario").header("X-Mock-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"failStage\":\"GENERATE\",\"durations\":{\"GENERATE\":1000}}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/_mock/scenario").header("X-Mock-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failStage").isEmpty())
                .andExpect(jsonPath("$.durations.GENERATE").value(40));
    }
}
