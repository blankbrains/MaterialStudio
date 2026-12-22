package com.materialstudio.task.dto;

import java.time.OffsetDateTime;

public record TaskSubmitResponse(long taskId, String status, String currentStage, OffsetDateTime createdAt, String statusUrl) {}
