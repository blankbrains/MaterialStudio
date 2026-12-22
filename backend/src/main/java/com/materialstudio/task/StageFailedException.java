package com.materialstudio.task;

import com.materialstudio.task.model.TaskStage;

public class StageFailedException extends RuntimeException {
    private final String code;
    private final TaskStage stage;
    private final long durationMs;

    public StageFailedException(String code, String message) {
        this(code, message, null, 0);
    }

    public StageFailedException(String code, String message, TaskStage stage, long durationMs) {
        super(message);
        this.code = code;
        this.stage = stage;
        this.durationMs = durationMs;
    }

    public String code() {
        return code;
    }

    public TaskStage stage() {
        return stage;
    }

    public long durationMs() {
        return durationMs;
    }
}
