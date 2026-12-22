package com.materialstudio.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {
    private final JdbcTemplate jdbc;
    private final AppProperties props;
    private final String profile;

    public HealthController(JdbcTemplate jdbc, AppProperties props,
                            @Value("${spring.profiles.active:default}") String profile) {
        this.jdbc = jdbc;
        this.props = props;
        this.profile = profile;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        boolean dbUp;
        try {
            Integer one = jdbc.queryForObject("SELECT 1", Integer.class);
            dbUp = one != null && one == 1;
        } catch (Exception e) {
            dbUp = false;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", dbUp ? "UP" : "DOWN");
        m.put("db", dbUp ? "UP" : "DOWN");
        m.put("mockEnabled", props.mock() != null && props.mock().enabled());
        m.put("profile", profile);
        m.put("serverTime", OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        return m;
    }
}
