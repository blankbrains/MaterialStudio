package com.materialstudio.task.mapper;

import com.materialstudio.task.model.TaskAsset;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TaskAssetMapper {
    int insert(TaskAsset taskAsset);

    List<TaskAsset> findByTaskId(@Param("taskId") long taskId);

    int countAssetInActiveTasks(@Param("assetId") long assetId);
}
