package com.materialstudio.task.mapper;

import com.materialstudio.task.model.TaskStageLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TaskStageLogMapper {
    int insert(TaskStageLog log);

    List<TaskStageLog> findByTaskId(@Param("taskId") long taskId);
}
