package com.materialstudio.task;

import com.materialstudio.task.model.Task;
import com.materialstudio.task.model.TaskAsset;

import java.util.List;

public record TaskContext(Task task, List<TaskAsset> taskAssets) {}
