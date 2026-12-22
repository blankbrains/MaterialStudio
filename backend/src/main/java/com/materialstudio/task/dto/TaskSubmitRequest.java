package com.materialstudio.task.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record TaskSubmitRequest(
        @NotBlank(message = "缺少 templateId") String templateId,
        @NotEmpty(message = "请至少上传一张图片") @Valid List<AssetRef> assets,
        Options options) {

    public record AssetRef(@NotNull(message = "缺少 slotIndex") Integer slotIndex,
                           @NotNull(message = "缺少 assetId") Long assetId) {}

    public record Options(String promptText) {}
}
