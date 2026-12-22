package com.materialstudio.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.config.AppProperties;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模拟场景控制接口（/api/_mock/scenario）。
 * - app.mock.enabled=false 时整体返回 404（不暴露存在性）
 * - app.mock.token 非空时要求请求头 X-Mock-Token 匹配，否则 403
 */
@RestController
@RequestMapping("/api/_mock/scenario")
public class MockScenarioController {
    private final MockScenarioRegistry registry;
    private final AppProperties props;

    public MockScenarioController(MockScenarioRegistry registry, AppProperties props) {
        this.registry = registry;
        this.props = props;
    }

    @GetMapping
    public Map<String, Object> get(@RequestHeader(name = "X-Mock-Token", required = false) String token) {
        guard(token);
        return toView(registry.current());
    }

    @PutMapping
    public Map<String, Object> put(@RequestHeader(name = "X-Mock-Token", required = false) String token,
                                   @RequestBody(required = false) JsonNode body) {
        guard(token);
        if (body == null || body.isNull()) {
            registry.reset();
            return toView(registry.current());
        }
        if (!body.isObject()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "请求体需为 JSON 对象");
        }
        Map<String, Long> durations = null;
        if (body.has("durations")) {
            JsonNode d = body.get("durations");
            if (d.isNull()) {
                durations = new LinkedHashMap<>(); // 空 map 不改变任何覆盖；如需清除请用 DELETE
            } else if (d.isObject()) {
                durations = new LinkedHashMap<>();
                var it = d.fields();
                while (it.hasNext()) {
                    var e = it.next();
                    if (e.getValue().isNull()) {
                        durations.put(e.getKey(), null);
                    } else if (e.getValue().isNumber()) {
                        durations.put(e.getKey(), e.getValue().asLong());
                    } else {
                        throw new BizException(ErrorCode.VALIDATION_FAILED, "durations." + e.getKey() + " 需为数字");
                    }
                }
            } else {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "durations 需为对象");
            }
        }
        String failStage = textOrNull(body, "failStage");
        String failMessage = textOrNull(body, "failMessage");
        String pauseAt = textOrNull(body, "pauseAt");
        String pauseMode = textOrNull(body, "pauseMode");
        try {
            MockScenario updated = registry.update(new MockScenarioRegistry.Patch(
                    durations,
                    failStage, body.has("failStage"),
                    failMessage,
                    pauseAt, body.has("pauseAt"),
                    pauseMode, body.has("pauseMode")));
            return toView(updated);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, e.getMessage());
        }
    }

    @DeleteMapping
    public Map<String, Object> delete(@RequestHeader(name = "X-Mock-Token", required = false) String token) {
        guard(token);
        return toView(registry.reset());
    }

    private void guard(String token) {
        boolean enabled = props.mock() != null && props.mock().enabled();
        if (!enabled) {
            throw new BizException(ErrorCode.TASK_NOT_FOUND, "Not Found");
        }
        String expected = props.mock() == null ? null : props.mock().token();
        if (expected != null && !expected.isBlank() && !expected.equals(token)) {
            throw new BizException(ErrorCode.FORBIDDEN, "X-Mock-Token 不正确");
        }
    }

    private static String textOrNull(JsonNode body, String field) {
        if (!body.has(field)) return null;
        JsonNode n = body.get(field);
        if (n.isNull()) return null;
        if (!n.isTextual()) throw new BizException(ErrorCode.VALIDATION_FAILED, field + " 需为字符串");
        return n.asText();
    }

    private Map<String, Object> toView(MockScenario s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("durations", new LinkedHashMap<>(s.durations()));
        m.put("failStage", s.failStage());
        m.put("failMessage", s.failMessage());
        m.put("pauseAt", s.pauseAt());
        m.put("pauseMode", s.pauseMode());
        Instant at = registry.updatedAt();
        m.put("updatedAt", at == null ? null : at.atZone(java.time.ZoneId.of("Asia/Shanghai")).toOffsetDateTime().toString());
        return m;
    }
}
