package com.materialstudio.upload;

import com.materialstudio.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Component
public class LocalFileStorage implements StoragePort {
    private final Path root;

    public LocalFileStorage(AppProperties props) {
        this.root = Path.of(props.storage().root()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root.resolve("uploads"));
            Files.createDirectories(root.resolve("results"));
        } catch (IOException e) {
            throw new UncheckedIOException("无法初始化存储目录: " + root, e);
        }
    }

    @Override
    public String storeUpload(long userId, String ext, byte[] bytes) {
        String relative = "uploads/" + userId + "/" + UUID.randomUUID() + "." + ext;
        Path target = safeResolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.write(tmp, bytes);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("保存上传文件失败", e);
        }
        return relative;
    }

    @Override
    public Path resolve(String relativePath) {
        return safeResolve(relativePath);
    }

    @Override
    public void delete(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return;
        try {
            Files.deleteIfExists(safeResolve(relativePath));
        } catch (IOException ignored) {
            // 删除失败不影响主流程
        }
    }

    @Override
    public Path root() {
        return root;
    }

    private Path safeResolve(String relativePath) {
        Path p = root.resolve(relativePath).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("非法存储路径");
        }
        return p;
    }
}
