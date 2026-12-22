package com.materialstudio.simulation;

import java.util.Map;

/**
 * 生效场景快照（不可变）。failStage/pauseAt 为 null 表示不注入。
 *
 * @param durations 覆盖后的生效耗时（毫秒），键为 ASSET_CHECK/GENERATE/FINALIZE
 * @param failStage 指定失败阶段（TaskStage 名）
 * @param failMessage 失败原因
 * @param pauseAt 暂停阶段
 * @param pauseMode BEFORE / AFTER
 */
public record MockScenario(Map<String, Long> durations, String failStage, String failMessage,
                           String pauseAt, String pauseMode) {
}
