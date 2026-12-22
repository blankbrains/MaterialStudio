package com.materialstudio.simulation;

import com.materialstudio.config.AppProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 模拟场景注册表：全局生效（作用于之后进入各阶段的任务），可重复设置、重置。
 * 暂停屏障用 Object monitor 实现：pause 时 wait，reset/update 时 notifyAll。
 */
@Component
public class MockScenarioRegistry {
    public static final Set<String> STAGES = Set.of("ASSET_CHECK", "GENERATE", "FINALIZE");
    public static final Set<String> PAUSE_MODES = Set.of("BEFORE", "AFTER");
    private static final long MAX_DURATION_MS = 120_000L;
    private static final int MAX_MESSAGE_LEN = 200;

    private final SimulationDefaults defaults;
    private final AppProperties props;

    /** 可变状态统一受 monitor 保护 */
    private final Object monitor = new Object();
    private final Map<String, Long> durationOverrides = new LinkedHashMap<>();
    private String failStage;
    private String failMessage;
    private String pauseAt;
    private String pauseMode;
    private Instant updatedAt;
    private volatile MockScenario snapshot;

    public MockScenarioRegistry(SimulationDefaults defaults, AppProperties props) {
        this.defaults = defaults;
        this.props = props;
        synchronized (monitor) {
            rebuild();
        }
    }

    public MockScenario current() {
        return snapshot;
    }

    public MockScenario update(Patch patch) {
        synchronized (monitor) {
            if (patch.durations() != null) {
                patch.durations().forEach((k, v) -> {
                    if (!STAGES.contains(k)) throw new IllegalArgumentException("未知阶段: " + k);
                    if (v == null) {
                        durationOverrides.remove(k);   // null 表示清除该阶段覆盖
                    } else {
                        if (v < 0 || v > MAX_DURATION_MS) throw new IllegalArgumentException("耗时需在 0~120000ms 之间");
                        durationOverrides.put(k, v);
                    }
                });
            }
            if (patch.failStagePresent()) {
                if (patch.failStage() != null && !STAGES.contains(patch.failStage())) {
                    throw new IllegalArgumentException("failStage 非法: " + patch.failStage());
                }
                failStage = patch.failStage();
                if (patch.failMessage() != null && patch.failMessage().length() > MAX_MESSAGE_LEN) {
                    throw new IllegalArgumentException("failMessage 过长");
                }
                // failMessage 仅与 failStage 配对生效：显式给出则使用，否则(null)回落默认文案
                failMessage = failStage == null ? null : patch.failMessage();
            }
            if (patch.pauseAtPresent()) {
                if (patch.pauseAt() != null && !STAGES.contains(patch.pauseAt())) {
                    throw new IllegalArgumentException("pauseAt 非法: " + patch.pauseAt());
                }
                pauseAt = patch.pauseAt();
                if (pauseAt == null) pauseMode = null;
            }
            if (patch.pauseModePresent()) {
                if (patch.pauseMode() != null && !PAUSE_MODES.contains(patch.pauseMode())) {
                    throw new IllegalArgumentException("pauseMode 非法: " + patch.pauseMode());
                }
                pauseMode = patch.pauseMode();
            }
            rebuild();
            monitor.notifyAll();
            return snapshot;
        }
    }

    public MockScenario reset() {
        synchronized (monitor) {
            durationOverrides.clear();
            failStage = null;
            failMessage = null;
            pauseAt = null;
            pauseMode = null;
            rebuild();
            monitor.notifyAll();
            return snapshot;
        }
    }

    private void rebuild() {
        Map<String, Long> durations = new LinkedHashMap<>();
        for (String stage : new String[]{"ASSET_CHECK", "GENERATE", "FINALIZE"}) {
            durations.put(stage, durationOverrides.getOrDefault(stage, defaults.durationOf(stage)));
        }
        this.updatedAt = Instant.now();
        this.snapshot = new MockScenario(Map.copyOf(durations), failStage, failMessage, pauseAt, pauseMode);
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public boolean shouldFail(String stage) {
        return stage != null && stage.equals(snapshot.failStage());
    }

    public boolean shouldPauseBefore(String stage) {
        MockScenario s = snapshot;
        return stage.equals(s.pauseAt()) && "BEFORE".equals(s.pauseMode());
    }

    public boolean shouldPauseAfter(String stage) {
        MockScenario s = snapshot;
        return stage.equals(s.pauseAt()) && "AFTER".equals(s.pauseMode());
    }

    /** 在 pauseAt 阶段停住，直到场景被更新/重置或超时。 */
    public void awaitRelease(String stage) {
        long deadline = System.currentTimeMillis() + props.task().pauseMaxSeconds() * 1000L;
        synchronized (monitor) {
            while (stillPaused(stage)) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) return;
                try {
                    monitor.wait(Math.min(remaining, 250));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private boolean stillPaused(String stage) {
        return stage != null && stage.equals(pauseAt);
    }

    /** 局部更新补丁；*Present 标记字段是否出现在请求中（允许显式 null 清除）。 */
    public record Patch(Map<String, Long> durations, String failStage, boolean failStagePresent,
                        String failMessage, String pauseAt, boolean pauseAtPresent,
                        String pauseMode, boolean pauseModePresent) {}
}
