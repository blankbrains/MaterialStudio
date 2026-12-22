package com.materialstudio.support;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.Color;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BE-IT-23 队列满（稳健性）：线程池 1 线程 + 队列容量 1。
 * 提交 3 个慢任务：第 1 个执行中、第 2 个排队、第 3 个被拒绝后任务标记 FAILED(QUEUE_OVERFLOW)，
 * 线程池不抛未处理异常，后续任务仍可正常提交。
 *
 * 与 TaskFlowIT 共享同一个 MySQL 容器（AbstractIT），但 Spring 上下文属性不同（独立上下文），
 * 该上下文的 TaskRecoveryRunner 启动时会把 TaskFlowIT 运行期间遗留的未完成任务标记为中断 —— 不影响本类断言
 * （本类只操作自己新建的任务）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "app.task.pool-size=1",
        "app.task.queue-capacity=1",
        "app.task.pause-max-seconds=30"
})
class QueueOverflowIT extends AbstractIT {

    @Test
    @DisplayName("BE-IT-23 队列满：第 3 个任务标记 FAILED(QUEUE_OVERFLOW)，排队的第 2 个随后正常完成")
    void queueOverflowMarksFailed() throws Exception {
        // 让任务足够慢，保证提交时第 1 个在执行、第 2 个在队列、第 3 个被拒
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":600,\"FINALIZE\":0}}");

        long a1 = uploadStart(token, "demo-xmas-card", 0);
        long a2 = uploadStart(token, "demo-xmas-card", 0);
        long a3 = uploadStart(token, "demo-xmas-card", 0);

        long t1 = submitOne(a1);
        // 以状态而非固定 sleep 判断「第 1 个已真正进入执行」：线程池单线程，此后 600ms 内它占用 worker
        awaitTask(t1, n -> n.get("status").asText().equals("PROCESSING"), Duration.ofSeconds(5));
        long t2 = submitOne(a2); // 占满唯一队列位（容量 1）
        long t3 = submitOne(a3); // 应被拒绝

        // 第 3 个应被拒绝并落为 FAILED(QUEUE_OVERFLOW)
        JsonNode third = awaitTask(t3, n -> terminal(n), Duration.ofSeconds(5));
        assertEquals("FAILED", third.get("status").asText(), "第 3 个任务应被拒绝: " + third);
        assertEquals("QUEUE_OVERFLOW", third.get("failure").get("code").asText());
        assertEquals("QUEUED", third.get("failure").get("stage").asText());

        // 第 1、2 个正常完成
        JsonNode first = awaitTask(t1, n -> terminal(n), Duration.ofSeconds(15));
        assertEquals("SUCCEEDED", first.get("status").asText());
        JsonNode second = awaitTask(t2, n -> terminal(n), Duration.ofSeconds(15));
        assertEquals("SUCCEEDED", second.get("status").asText());

        // 队列恢复后仍可提交新任务
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":20,\"FINALIZE\":0}}");
        long a4 = uploadStart(token, "demo-xmas-card", 0);
        JsonNode fourth = awaitTask(submitOne(a4), n -> terminal(n), Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", fourth.get("status").asText());
    }

    private long submitOne(long asset) throws Exception {
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + asset + "}]}", token);
        assertEquals(202, res.statusCode(), "提交应被受理: " + res.body());
        return parse(res).get("taskId").asLong();
    }
}
