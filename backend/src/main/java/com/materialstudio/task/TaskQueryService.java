package com.materialstudio.task;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.common.PageResult;
import com.materialstudio.task.dto.TaskDetailView;
import com.materialstudio.task.dto.TaskFailureView;
import com.materialstudio.task.dto.TaskStageView;
import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.task.mapper.TaskStageLogMapper;
import com.materialstudio.task.model.Task;
import com.materialstudio.task.model.TaskStageLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 任务查询：只读（@Transactional(readOnly = true)，无任何写操作，不驱动任务推进）。
 */
@Service
public class TaskQueryService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final TaskMapper taskMapper;
    private final TaskStageLogMapper logMapper;

    public TaskQueryService(TaskMapper taskMapper, TaskStageLogMapper logMapper) {
        this.taskMapper = taskMapper;
        this.logMapper = logMapper;
    }

    @Transactional(readOnly = true)
    public TaskDetailView getDetail(long userId, long taskId) {
        Task t = taskMapper.findByIdAndUser(taskId, userId);
        if (t == null) {
            throw new BizException(ErrorCode.TASK_NOT_FOUND);
        }
        List<TaskStageView> stages = logMapper.findByTaskId(taskId).stream().map(TaskQueryService::toStageView).toList();
        return toDetail(t, stages, true);
    }

    @Transactional(readOnly = true)
    public PageResult<TaskDetailView> page(long userId, int page, int size, List<String> statuses) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        long total = taskMapper.countByUser(userId, statuses);
        List<Task> rows = taskMapper.findPageByUser(userId, statuses, safePage * safeSize, safeSize);
        List<TaskDetailView> items = rows.stream().map(t -> toDetail(t, List.of(), false)).toList();
        return PageResult.of(items, safePage, safeSize, total);
    }

    public Task requireOwned(long userId, long taskId) {
        Task t = taskMapper.findByIdAndUser(taskId, userId);
        if (t == null) {
            throw new BizException(ErrorCode.TASK_NOT_FOUND);
        }
        return t;
    }

    private static TaskDetailView toDetail(Task t, List<TaskStageView> stages, boolean withStages) {
        TaskFailureView failure = null;
        if ("FAILED".equals(t.getStatus()) && t.getFailureCode() != null) {
            failure = new TaskFailureView(t.getFailedStage(), t.getFailureCode(), t.getFailureMessage());
        }
        return new TaskDetailView(
                t.getId(), t.getTemplateId(), t.getTemplateTitle(), t.getTemplateCoverUrl(),
                t.getStatus(), t.getCurrentStage(), t.getProgress(), t.getPromptText(),
                t.getResultUrl(), failure, withStages ? stages : null,
                toOffset(t.getCreatedAt()), toOffset(t.getStartedAt()), toOffset(t.getFinishedAt()));
    }

    private static TaskStageView toStageView(TaskStageLog l) {
        return new TaskStageView(l.getStage(), l.getEvent(), l.getMessage(), l.getDurationMs(), toOffset(l.getCreatedAt()));
    }

    private static OffsetDateTime toOffset(LocalDateTime t) {
        return t == null ? null : t.atZone(ZONE).toOffsetDateTime();
    }
}
