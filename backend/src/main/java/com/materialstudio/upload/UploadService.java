package com.materialstudio.upload;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.template.TemplateService;
import com.materialstudio.template.model.Template;
import com.materialstudio.upload.dto.UploadResponse;
import com.materialstudio.upload.mapper.AssetMapper;
import com.materialstudio.upload.model.Asset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.ZoneId;
import java.util.List;

@Service
public class UploadService {
    private final AssetMapper assetMapper;
    private final StoragePort storage;
    private final TemplateService templateService;

    public UploadService(AssetMapper assetMapper, StoragePort storage, TemplateService templateService) {
        this.assetMapper = assetMapper;
        this.storage = storage;
        this.templateService = templateService;
    }

    @Transactional
    public UploadResponse upload(long userId, String templateId, Integer slotIndex, MultipartFile file) {
        if (templateId == null || templateId.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "缺少 templateId");
        }
        if (slotIndex == null) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "缺少 slotIndex");
        }
        Template template = templateService.requireActive(templateId);
        if (slotIndex < 0 || slotIndex >= template.getRequiredImageCount()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "slotIndex 超出模板槽位范围");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "文件不能为空");
        }
        long size = file.getSize();
        byte[] head;
        byte[] whole;
        try {
            whole = file.getBytes();
            head = whole;
        } catch (IOException e) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "读取上传文件失败");
        }
        List<String> accepted = TemplateService.splitMimes(template);
        UploadValidator.Sniffed sniffed = UploadValidator.validate(size, head, accepted, template.getMaxFileSizeBytes());

        String storedPath = storage.storeUpload(userId, sniffed.ext(), whole);
        Asset asset = new Asset();
        asset.setUserId(userId);
        asset.setTemplateId(templateId);
        asset.setSlotIndex(slotIndex);
        asset.setOriginalName(sanitizeName(file.getOriginalFilename()));
        asset.setStoredPath(storedPath);
        asset.setMimeType(sniffed.mimeType());
        asset.setSizeBytes(size);
        asset.setStatus("ACTIVE");
        assetMapper.insert(asset);

        var created = asset.getCreatedAt() == null ? null : asset.getCreatedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
        return new UploadResponse(asset.getId(), templateId, slotIndex, asset.getOriginalName(), sniffed.mimeType(),
                size, "/api/uploads/" + asset.getId() + "/content", created);
    }

    public Asset requireOwnedActive(long userId, long assetId) {
        Asset asset = assetMapper.findByIdAndUser(assetId, userId);
        if (asset == null || !"ACTIVE".equals(asset.getStatus())) {
            throw new BizException(ErrorCode.ASSET_NOT_FOUND);
        }
        return asset;
    }

    public byte[] readContent(long userId, long assetId) {
        Asset asset = requireOwnedActive(userId, assetId);
        try {
            return java.nio.file.Files.readAllBytes(storage.resolve(asset.getStoredPath()));
        } catch (IOException e) {
            throw new BizException(ErrorCode.ASSET_NOT_FOUND, "素材文件不可读");
        }
    }

    @Transactional
    public void delete(long userId, long assetId) {
        Asset asset = assetMapper.findByIdAndUser(assetId, userId);
        if (asset == null) {
            throw new BizException(ErrorCode.ASSET_NOT_FOUND);
        }
        if (!"ACTIVE".equals(asset.getStatus())) {
            return; // 幂等
        }
        if (assetMapper.countInUse(assetId) > 0) {
            throw new BizException(ErrorCode.ASSET_IN_USE);
        }
        assetMapper.markRemoved(assetId, userId);
        storage.delete(asset.getStoredPath());
    }

    private static String sanitizeName(String name) {
        if (name == null || name.isBlank()) return "image";
        String base = name.replace('\\', '/');
        int idx = base.lastIndexOf('/');
        if (idx >= 0) base = base.substring(idx + 1);
        base = base.replaceAll("[\\p{Cntrl}]", "");
        return base.length() > 200 ? base.substring(0, 200) : base;
    }
}
