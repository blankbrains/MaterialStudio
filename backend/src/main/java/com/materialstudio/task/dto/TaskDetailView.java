package com.materialstudio.task.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record TaskDetailView(
        long id, String templateId, String templateTitle, String templateCoverUrl,
        String status, String currentStage, int progress, String promptText,
        String resultUrl, TaskFailureView failure, List<TaskStageView> stages,
        OffsetDateTime createdAt, OffsetDateTime startedAt, OffsetDateTime finishedAt) {}
