package com.materialstudio.task.stage;

import com.materialstudio.task.StageFailedException;
import com.materialstudio.task.TaskContext;
import com.materialstudio.task.model.TaskStage;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 阶段三：结果整理。确认结果文件已落盘且非空，清理临时文件；result_url 由 TaskProcessor 在成功终态时统一写入。
 */
@Component
public class FinalizeStage implements StageHandler {
    private final TaskContextSupport support;

    public FinalizeStage(TaskContextSupport support) {
        this.support = support;
    }

    @Override
    public TaskStage stage() {
        return TaskStage.FINALIZE;
    }

    @Override
    public String label() {
        return "结果整理";
    }

    @Override
    public void execute(TaskContext ctx) {
        long taskId = ctx.task().getId();
        Path result = support.storage.resolve("results/" + taskId + ".png");
        if (!Files.exists(result)) {
            throw new StageFailedException("RESULT_MISSING", "结果文件不存在");
        }
        try {
            if (Files.size(result) <= 0) {
                throw new StageFailedException("RESULT_MISSING", "结果文件为空");
            }
        } catch (java.io.IOException e) {
            throw new StageFailedException("RESULT_MISSING", "结果文件不可读");
        }
        try {
            Files.deleteIfExists(support.storage.resolve("results/.tmp-" + taskId + ".png"));
        } catch (java.io.IOException ignored) {
        }
    }

    @Override
    public String successMessage(TaskContext ctx) {
        return "结果已就绪";
    }
}
