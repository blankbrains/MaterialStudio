package com.materialstudio.task;

import com.materialstudio.task.mapper.TaskMapper;
import org.springframework.stereotype.Component;

/**
 * 任务状态迁移：全部基于条件 UPDATE（WHERE status IN ...），终态不可逆；影响行数为 0 视为无效迁移（幂等保护）。
 */
@Component
public class TaskStateMachine {
    private final TaskMapper taskMapper;

    public TaskStateMachine(TaskMapper taskMapper) {
        this.taskMapper = taskMapper;
    }

    /** PENDING -> PROCESSING（current_stage=ASSET_CHECK）。返回是否迁移成功。 */
    public boolean markProcessing(long taskId) {
        return taskMapper.markProcessing(taskId) == 1;
    }

    /** 阶段推进（PROCESSING 且 current_stage=from 才生效）。 */
    public boolean advanceStage(long taskId, String from, String to, int progress) {
        return taskMapper.advanceStage(taskId, from, to, progress) == 1;
    }

    /** PROCESSING -> SUCCEEDED。 */
    public boolean markSucceeded(long taskId, String resultUrl) {
        return taskMapper.markSucceeded(taskId, resultUrl) == 1;
    }

    /** PENDING/PROCESSING -> FAILED。 */
    public boolean markFailed(long taskId, String stage, String code, String message) {
        return taskMapper.markFailed(taskId, stage, code, message) == 1;
    }

    /** 启动恢复：把遗留未完成任务标记为中断失败。 */
    public int markInterruptedOnStartup(String message) {
        var unfinished = taskMapper.findUnfinished();
        int n = 0;
        for (var t : unfinished) {
            n += taskMapper.markInterrupted(t.getId(), message);
        }
        return n;
    }
}
