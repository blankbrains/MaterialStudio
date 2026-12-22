package com.materialstudio.task;

import com.materialstudio.config.AppProperties;
import com.materialstudio.simulation.MockScenario;
import com.materialstudio.simulation.MockScenarioRegistry;
import com.materialstudio.simulation.SimulationDefaults;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockScenarioRegistryTest {

    private MockScenarioRegistry registry;

    private static AppProperties props(int pauseMaxSeconds) {
        return new AppProperties(
                new AppProperties.Jwt("test-secret-0123456789-0123456789-abcdef", 24, "ms_token", false),
                new AppProperties.Cors("http://localhost:3000"),
                new AppProperties.Storage("./target/test-storage"),
                new AppProperties.Mock(true, "t"),
                new AppProperties.Task(1, 50, "mark-failed", pauseMaxSeconds, 20),
                new AppProperties.Simulation(800, 2500, 700, 1200, 800));
    }

    @BeforeEach
    void setUp() {
        var p = props(5);
        registry = new MockScenarioRegistry(new SimulationDefaults(p), p);
    }

    private static Map<String, Long> map(Object... kv) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1] == null ? null : ((Number) kv[i + 1]).longValue());
        }
        return m;
    }

    private static MockScenarioRegistry.Patch patch(Map<String, Long> durations, String failStage, boolean failStagePresent,
                                                   String failMessage, String pauseAt, boolean pauseAtPresent,
                                                   String pauseMode, boolean pauseModePresent) {
        return new MockScenarioRegistry.Patch(durations, failStage, failStagePresent, failMessage,
                pauseAt, pauseAtPresent, pauseMode, pauseModePresent);
    }

    @Test
    @DisplayName("默认场景：耗时来自 app.simulation，无失败/暂停注入")
    void defaults() {
        MockScenario s = registry.current();
        assertEquals(800L, s.durations().get("ASSET_CHECK"));
        assertEquals(2500L, s.durations().get("GENERATE"));
        assertEquals(700L, s.durations().get("FINALIZE"));
        assertNull(s.failStage());
        assertNull(s.pauseAt());
        assertFalse(registry.shouldFail("GENERATE"));
    }

    @Test
    @DisplayName("局部合并：只改 GENERATE 时其它阶段保持之前值；再次设置 failStage 不丢 durations")
    void partialMerge() {
        registry.update(patch(map("GENERATE", 5000), null, false, null, null, false, null, false));
        assertEquals(5000L, registry.current().durations().get("GENERATE"));
        assertEquals(800L, registry.current().durations().get("ASSET_CHECK"));

        registry.update(patch(map("FINALIZE", 1000), "GENERATE", true, "自定义失败", null, false, null, false));
        assertEquals(5000L, registry.current().durations().get("GENERATE"));
        assertEquals(1000L, registry.current().durations().get("FINALIZE"));
        assertEquals("GENERATE", registry.current().failStage());
        assertEquals("自定义失败", registry.current().failMessage());
    }

    @Test
    @DisplayName("显式 null 清除 failStage 与 failMessage；再次设置 failStage 不带 message 时回落默认（null）")
    void explicitNullClearsFail() {
        registry.update(patch(null, "GENERATE", true, "x", null, false, null, false));
        assertTrue(registry.shouldFail("GENERATE"));
        assertEquals("x", registry.current().failMessage());

        // 再次设置 failStage 但不传 failMessage → 不应沿用旧的自定义消息
        registry.update(patch(null, "ASSET_CHECK", true, null, null, false, null, false));
        assertEquals("ASSET_CHECK", registry.current().failStage());
        assertNull(registry.current().failMessage());

        registry.update(patch(null, null, true, null, null, false, null, false));
        assertNull(registry.current().failStage());
        assertNull(registry.current().failMessage());
        assertFalse(registry.shouldFail("GENERATE"));
    }

    @Test
    @DisplayName("durations 中 null 清除该阶段覆盖，回落到默认值")
    void nullDurationClearsOverride() {
        registry.update(patch(map("GENERATE", 5000), null, false, null, null, false, null, false));
        assertEquals(5000L, registry.current().durations().get("GENERATE"));
        registry.update(patch(map("GENERATE", null), null, false, null, null, false, null, false));
        assertEquals(2500L, registry.current().durations().get("GENERATE"));
    }

    @Test
    @DisplayName("非法输入抛 IllegalArgumentException：未知阶段、负数耗时、超大耗时、非法 failStage/pauseMode")
    void validatesInput() {
        assertThrows(IllegalArgumentException.class,
                () -> registry.update(patch(map("UNKNOWN", 100), null, false, null, null, false, null, false)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.update(patch(map("GENERATE", -1), null, false, null, null, false, null, false)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.update(patch(map("GENERATE", 120_001), null, false, null, null, false, null, false)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.update(patch(null, "NOPE", true, null, null, false, null, false)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.update(patch(null, null, false, null, "GENERATE", true, "MIDDLE", true)));
    }

    @Test
    @DisplayName("reset 清空全部覆盖与注入，恢复默认")
    void resetRestoresDefaults() {
        registry.update(patch(map("GENERATE", 5000), "GENERATE", true, "x", "GENERATE", true, "BEFORE", true));
        registry.reset();
        assertEquals(2500L, registry.current().durations().get("GENERATE"));
        assertNull(registry.current().failStage());
        assertNull(registry.current().pauseAt());
        assertNull(registry.current().pauseMode());
    }

    @Test
    @DisplayName("暂停屏障：awaitRelease 阻塞直到 reset 释放")
    void pauseBlocksUntilReset() throws Exception {
        registry.update(patch(null, null, false, null, "GENERATE", true, "BEFORE", true));
        CountDownLatch released = new CountDownLatch(1);
        AtomicBoolean returned = new AtomicBoolean(false);
        Thread t = new Thread(() -> {
            registry.awaitRelease("GENERATE");
            returned.set(true);
            released.countDown();
        });
        t.start();
        Thread.sleep(200);
        assertFalse(returned.get(), "暂停期间线程应保持阻塞");

        registry.reset();
        assertTrue(released.await(3, TimeUnit.SECONDS), "reset 后应释放暂停");
        t.join(2000);
        assertTrue(returned.get());
    }

    @Test
    @DisplayName("暂停屏障：超时（pause-max-seconds）自动释放")
    void pauseTimesOut() {
        var p = props(1);
        var shortRegistry = new MockScenarioRegistry(new SimulationDefaults(p), p);
        shortRegistry.update(patch(null, null, false, null, "GENERATE", true, "AFTER", true));
        long start = System.currentTimeMillis();
        shortRegistry.awaitRelease("GENERATE");
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(elapsed >= 800 && elapsed < 4000, "应在约 1s 后超时释放，实际 " + elapsed + "ms");
    }
}
