package com.materialstudio.file;

import com.materialstudio.common.AuthPrincipal;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.task.TaskQueryService;
import com.materialstudio.task.model.Task;
import com.materialstudio.upload.StoragePort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 结果图下载/预览：归属校验后输出。
 * 种子任务的 result_url 形如 /demo/results/seed-*.png，直接从 classpath 静态资源读取；其余读 storage/results/{taskId}.png。
 */
@RestController
@RequestMapping("/api/files")
public class FileController {
    private final TaskQueryService queryService;
    private final StoragePort storage;

    public FileController(TaskQueryService queryService, StoragePort storage) {
        this.queryService = queryService;
        this.storage = storage;
    }

    @GetMapping("/results/{taskId}")
    public ResponseEntity<Resource> result(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable long taskId,
                                           @RequestParam(name = "download", defaultValue = "false") boolean download) {
        Task task = queryService.requireOwned(principal.userId(), taskId);
        if (!"SUCCEEDED".equals(task.getStatus()) || task.getResultUrl() == null) {
            throw new BizException(ErrorCode.TASK_NOT_SUBMITTABLE, "任务尚未成功，暂无结果");
        }
        Resource resource = loadResult(taskId, task.getResultUrl());
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noCache())
                .header("X-Content-Type-Options", "nosniff");
        if (download) {
            builder.header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename("result-" + taskId + ".png", StandardCharsets.UTF_8).build().toString());
        }
        return builder.body(resource);
    }

    private Resource loadResult(long taskId, String resultUrl) {
        if (resultUrl.startsWith("/demo/")) {
            String name = resultUrl.substring("/demo/results/".length());
            ClassPathResource cp = new ClassPathResource("static/demo/results/" + name);
            if (!cp.exists()) {
                throw new BizException(ErrorCode.INTERNAL_ERROR, "结果文件缺失");
            }
            return cp;
        }
        Path path = storage.resolve("results/" + taskId + ".png");
        try {
            if (!Files.isReadable(path)) {
                throw new BizException(ErrorCode.INTERNAL_ERROR, "结果文件缺失");
            }
            return new ByteArrayResource(Files.readAllBytes(path));
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "结果文件不可读");
        }
    }
}
