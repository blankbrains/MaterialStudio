package com.materialstudio.task.stage;

import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.template.TemplateService;
import com.materialstudio.upload.StoragePort;
import com.materialstudio.upload.mapper.AssetMapper;
import org.springframework.stereotype.Component;

/** 阶段处理器共享依赖。 */
@Component
public class TaskContextSupport {
    final TaskMapper taskMapper;
    final AssetMapper assetMapper;
    final TemplateService templateService;
    final StoragePort storage;
    final com.materialstudio.config.AppProperties props;

    public TaskContextSupport(TaskMapper taskMapper, AssetMapper assetMapper, TemplateService templateService,
                              StoragePort storage, com.materialstudio.config.AppProperties props) {
        this.taskMapper = taskMapper;
        this.assetMapper = assetMapper;
        this.templateService = templateService;
        this.storage = storage;
        this.props = props;
    }
}
