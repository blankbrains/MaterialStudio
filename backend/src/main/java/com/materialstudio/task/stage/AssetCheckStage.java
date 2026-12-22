package com.materialstudio.task.stage;

import com.materialstudio.common.BizException;
import com.materialstudio.task.StageFailedException;
import com.materialstudio.task.TaskContext;
import com.materialstudio.task.model.TaskAsset;
import com.materialstudio.task.model.TaskStage;
import com.materialstudio.template.TemplateService;
import com.materialstudio.template.model.Template;
import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.upload.StoragePort;
import com.materialstudio.upload.UploadValidator;
import com.materialstudio.upload.mapper.AssetMapper;
import com.materialstudio.upload.model.Asset;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 阶段一：素材检查。确认任务绑定的每个素材仍然 ACTIVE、物理文件存在可读、魔数与 MIME 一致且符合模板要求。
 */
@Component
public class AssetCheckStage implements StageHandler {
    private final TaskContextSupport support;

    public AssetCheckStage(TaskContextSupport support) {
        this.support = support;
    }

    @Override
    public TaskStage stage() {
        return TaskStage.ASSET_CHECK;
    }

    @Override
    public String label() {
        return "素材检查";
    }

    @Override
    public void execute(TaskContext ctx) {
        List<TaskAsset> taskAssets = ctx.taskAssets();
        if (taskAssets == null || taskAssets.isEmpty()) {
            throw new StageFailedException("NO_ASSETS", "任务未绑定任何素材");
        }
        Template template = support.templateService.requireActive(ctx.task().getTemplateId());
        if (taskAssets.size() != template.getRequiredImageCount()) {
            throw new StageFailedException("ASSET_COUNT_MISMATCH",
                    "素材数量不满足模板要求（需要 " + template.getRequiredImageCount() + " 张，实际 " + taskAssets.size() + " 张）");
        }
        var accepted = TemplateService.splitMimes(template);
        for (TaskAsset ta : taskAssets) {
            Asset asset = support.assetMapper.findById(ta.getAssetId());
            if (asset == null || !"ACTIVE".equals(asset.getStatus())) {
                throw new StageFailedException("ASSET_MISSING", "素材 #" + ta.getAssetId() + " 不存在或已移除");
            }
            Path path = support.storage.resolve(asset.getStoredPath());
            if (!Files.isReadable(path)) {
                throw new StageFailedException("ASSET_UNREADABLE", "素材 #" + asset.getId() + " 文件不可读");
            }
            try {
                byte[] bytes = Files.readAllBytes(path);
                if (bytes.length != asset.getSizeBytes() || bytes.length == 0) {
                    throw new StageFailedException("ASSET_UNREADABLE", "素材 #" + asset.getId() + " 文件大小异常");
                }
                UploadValidator.Sniffed sniffed = UploadValidator.sniff(bytes);
                if (sniffed == null || !sniffed.mimeType().equals(asset.getMimeType()) || !accepted.contains(asset.getMimeType())) {
                    throw new StageFailedException("ASSET_INVALID_TYPE", "素材 #" + asset.getId() + " 类型不符合模板要求");
                }
                if (bytes.length > template.getMaxFileSizeBytes()) {
                    throw new StageFailedException("ASSET_TOO_LARGE", "素材 #" + asset.getId() + " 超过大小限制");
                }
            } catch (java.io.IOException e) {
                throw new StageFailedException("ASSET_UNREADABLE", "素材 #" + asset.getId() + " 读取失败");
            } catch (BizException e) {
                throw new StageFailedException("ASSET_INVALID_TYPE", e.getMessage());
            }
        }
    }

    @Override
    public String successMessage(TaskContext ctx) {
        return ctx.taskAssets().size() + " 个素材均可用";
    }
}
