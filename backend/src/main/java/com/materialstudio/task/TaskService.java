package com.materialstudio.task;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.config.AppProperties;
import com.materialstudio.task.dto.TaskSubmitRequest;
import com.materialstudio.task.dto.TaskSubmitResponse;
import com.materialstudio.task.mapper.TaskAssetMapper;
import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.task.mapper.TaskStageLogMapper;
import com.materialstudio.task.model.Task;
import com.materialstudio.task.model.TaskAsset;
import com.materialstudio.task.model.TaskStage;
import com.materialstudio.task.model.TaskStageLog;
import com.materialstudio.task.model.TaskStatus;
import com.materialstudio.template.TemplateService;
import com.materialstudio.template.model.Template;
import com.materialstudio.upload.UploadValidator;
import com.materialstudio.upload.mapper.AssetMapper;
import com.materialstudio.upload.model.Asset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 任务受理：校验 -> 单事务写 task/task_asset/stage_log -> 事务提交后投递线程池 -> 立即返回 taskId。
 */
@Service
public class TaskService {
    private final TaskMapper taskMapper;
    private final TaskAssetMapper taskAssetMapper;
    private final TaskStageLogMapper logMapper;
    private final AssetMapper assetMapper;
    private final TemplateService templateService;
    private final TaskDispatchPort dispatcher;
    private final TransactionTemplate tx;
    private final AppProperties props;

    public TaskService(TaskMapper taskMapper, TaskAssetMapper taskAssetMapper, TaskStageLogMapper logMapper,
                       AssetMapper assetMapper, TemplateService templateService, TaskDispatchPort dispatcher,
                       TransactionTemplate tx, AppProperties props) {
        this.taskMapper = taskMapper;
        this.taskAssetMapper = taskAssetMapper;
        this.logMapper = logMapper;
        this.assetMapper = assetMapper;
        this.templateService = templateService;
        this.dispatcher = dispatcher;
        this.tx = tx;
        this.props = props;
    }

    public TaskSubmitResponse submit(long userId, TaskSubmitRequest req) {
        Template template = templateService.requireActive(req.templateId());
        String promptText = normalizePrompt(req.options() == null ? null : req.options().promptText());

        // ---- 校验 ----
        List<TaskSubmitRequest.AssetRef> refs = req.assets() == null ? List.of() : req.assets();
        if (refs.size() != template.getRequiredImageCount()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED,
                    "图片数量不满足模板要求（需要 " + template.getRequiredImageCount() + " 张，收到 " + refs.size() + " 张）");
        }
        Set<Integer> seenSlots = new HashSet<>();
        Set<Long> seenAssets = new HashSet<>();
        List<Asset> assets = new ArrayList<>();
        List<String> accepted = TemplateService.splitMimes(template);
        for (var ref : refs) {
            if (ref.slotIndex() == null || ref.assetId() == null) {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "素材参数不完整");
            }
            if (ref.slotIndex() < 0 || ref.slotIndex() >= template.getRequiredImageCount()) {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "slotIndex 超出范围");
            }
            if (!seenSlots.add(ref.slotIndex())) {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "slotIndex 不能重复: " + ref.slotIndex());
            }
            if (!seenAssets.add(ref.assetId())) {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "同一素材不能重复使用");
            }
            Asset asset = assetMapper.findByIdAndUser(ref.assetId(), userId);
            if (asset == null || !"ACTIVE".equals(asset.getStatus())) {
                throw new BizException(ErrorCode.ASSET_NOT_FOUND, "素材 #" + ref.assetId() + " 不存在或已移除");
            }
            if (!asset.getTemplateId().equals(template.getId())) {
                throw new BizException(ErrorCode.ASSET_TEMPLATE_MISMATCH);
            }
            if (taskAssetMapper.countAssetInActiveTasks(asset.getId()) > 0) {
                throw new BizException(ErrorCode.TASK_NOT_SUBMITTABLE, "素材 #" + asset.getId() + " 已用于未完成的任务");
            }
            if (!accepted.isEmpty() && !accepted.contains(asset.getMimeType())) {
                throw new BizException(ErrorCode.VALIDATION_FAILED, "素材类型不符合模板要求");
            }
            if (asset.getSizeBytes() > template.getMaxFileSizeBytes()) {
                throw new BizException(ErrorCode.FILE_TOO_LARGE, "素材超过大小限制");
            }
            assets.add(asset);
        }
        if (taskMapper.countActiveByUser(userId) >= props.task().maxActivePerUser()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "未完成任务过多，请等待部分任务完成后再提交");
        }

        // ---- 事务：建任务 + 绑定 + 日志，提交后投递 ----
        Long taskId = tx.execute(status -> {
            Task task = new Task();
            task.setUserId(userId);
            task.setTemplateId(template.getId());
            task.setStatus(TaskStatus.PENDING.name());
            task.setCurrentStage(TaskStage.QUEUED.name());
            task.setPromptText(promptText);
            taskMapper.insert(task);
            long id = task.getId();
            for (var ref : refs) {
                TaskAsset ta = new TaskAsset();
                ta.setTaskId(id);
                ta.setAssetId(ref.assetId());
                ta.setSlotIndex(ref.slotIndex());
                ta.setSortOrder(ref.slotIndex());
                taskAssetMapper.insert(ta);
            }
            TaskStageLog created = new TaskStageLog();
            created.setTaskId(id);
            created.setStage(TaskStage.QUEUED.name());
            created.setEvent("CREATED");
            created.setMessage("任务已受理，等待处理");
            created.setDurationMs(0);
            logMapper.insert(created);

            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        dispatcher.dispatch(id);
                    }
                });
            }
            return id;
        });
        if (taskId == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "创建任务失败");
        }
        Task saved = taskMapper.findById(taskId);
        var createdAt = saved == null || saved.getCreatedAt() == null ? null
                : saved.getCreatedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
        return new TaskSubmitResponse(taskId, TaskStatus.PENDING.name(), TaskStage.QUEUED.name(), createdAt,
                "/api/tasks/" + taskId);
    }

    private static String normalizePrompt(String prompt) {
        if (prompt == null) return null;
        String p = prompt.trim();
        if (p.length() > 200) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "文案最多 200 个字符");
        }
        return p.isEmpty() ? null : p;
    }
}
