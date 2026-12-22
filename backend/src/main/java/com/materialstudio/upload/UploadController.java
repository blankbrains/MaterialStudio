package com.materialstudio.upload;

import com.materialstudio.common.AuthPrincipal;
import com.materialstudio.upload.dto.UploadResponse;
import com.materialstudio.upload.model.Asset;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/uploads")
public class UploadController {
    private final UploadService uploadService;

    public UploadController(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadResponse> upload(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @RequestPart("file") MultipartFile file,
                                                 @RequestParam("templateId") String templateId,
                                                 @RequestParam("slotIndex") Integer slotIndex) {
        return ResponseEntity.status(201).body(uploadService.upload(principal.userId(), templateId, slotIndex, file));
    }

    @GetMapping("/{assetId}/content")
    public ResponseEntity<byte[]> content(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable long assetId) {
        Asset asset = uploadService.requireOwnedActive(principal.userId(), assetId);
        byte[] bytes = uploadService.readContent(principal.userId(), assetId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(asset.getMimeType()))
                .cacheControl(CacheControl.noCache())
                .header("X-Content-Type-Options", "nosniff")
                .body(bytes);
    }

    @DeleteMapping("/{assetId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable long assetId) {
        uploadService.delete(principal.userId(), assetId);
        return ResponseEntity.noContent().build();
    }
}
