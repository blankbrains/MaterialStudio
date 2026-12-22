package com.materialstudio.task.stage;

import com.materialstudio.task.TaskContext;
import com.materialstudio.task.model.TaskStage;

public interface StageHandler {
    TaskStage stage();

    default String startMessage() {
        return "开始" + label();
    }

    default String successMessage(TaskContext ctx) {
        return label() + "完成";
    }

    String label();

    void execute(TaskContext ctx);
}
