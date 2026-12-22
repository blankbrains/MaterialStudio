package com.materialstudio.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用配置（app.*），与 application.yml 对应。
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Jwt jwt,
        Cors cors,
        Storage storage,
        Mock mock,
        Task task,
        Simulation simulation) {

    public record Jwt(String secret, int ttlHours, String cookieName, boolean cookieSecure) {
        public Jwt {
            if (cookieName == null || cookieName.isBlank()) cookieName = "ms_token";
            if (ttlHours <= 0) ttlHours = 24;
        }
    }

    public record Cors(String allowedOrigins) {}

    public record Storage(String root) {
        public Storage {
            if (root == null || root.isBlank()) root = "./storage";
        }
    }

    public record Mock(boolean enabled, String token) {}

    public record Task(int poolSize, int queueCapacity, String recoveryOnStartup, int pauseMaxSeconds, int maxActivePerUser) {
        public Task {
            if (poolSize <= 0) poolSize = 1;
            if (queueCapacity <= 0) queueCapacity = 50;
            if (recoveryOnStartup == null || recoveryOnStartup.isBlank()) recoveryOnStartup = "mark-failed";
            if (pauseMaxSeconds <= 0) pauseMaxSeconds = 300;
            if (maxActivePerUser <= 0) maxActivePerUser = 20;
        }
    }

    public record Simulation(long assetCheckMs, long generateMs, long finalizeMs, int resultWidth, int resultHeight) {
        public Simulation {
            if (resultWidth <= 0) resultWidth = 1200;
            if (resultHeight <= 0) resultHeight = 800;
        }
    }
}
