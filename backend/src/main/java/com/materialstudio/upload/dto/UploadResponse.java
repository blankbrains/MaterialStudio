package com.materialstudio.upload.dto;

import java.time.OffsetDateTime;

public record UploadResponse(long assetId, String templateId, int slotIndex, String originalName,
                             String mimeType, long sizeBytes, String url, OffsetDateTime createdAt) {}
