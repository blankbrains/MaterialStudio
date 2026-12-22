package com.materialstudio.template.dto;

import java.util.List;

public record TemplateDetailView(
        String id, String title, String category, String coverUrl, String description,
        int requiredImageCount, List<String> acceptedMimeTypes, long maxFileSizeBytes,
        String resultRatio, int estimatedSeconds, String sampleImageUrl, List<TemplateSlotView> slots) {}
