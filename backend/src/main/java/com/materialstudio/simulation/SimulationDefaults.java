package com.materialstudio.simulation;

import com.materialstudio.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * app.simulation.* 默认耗时（可被 MockScenario 覆盖）。
 */
@Component
public class SimulationDefaults {
    private final Map<String, Long> durations;

    public SimulationDefaults(AppProperties props) {
        var s = props.simulation();
        this.durations = Map.of(
                "ASSET_CHECK", Math.max(0, s.assetCheckMs()),
                "GENERATE", Math.max(0, s.generateMs()),
                "FINALIZE", Math.max(0, s.finalizeMs()));
    }

    public long durationOf(String stage) {
        return durations.getOrDefault(stage, 0L);
    }

    public Map<String, Long> all() {
        return durations;
    }
}
