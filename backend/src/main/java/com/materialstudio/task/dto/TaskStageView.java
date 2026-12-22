package com.materialstudio.task.dto;

import java.time.OffsetDateTime;

public record TaskStageView(String stage, String event, String message, long durationMs, OffsetDateTime at) {}
