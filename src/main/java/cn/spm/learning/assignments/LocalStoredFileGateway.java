package cn.spm.learning.assignments;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.UUID;

/**
 * D 模块文件服务合入前的临时存储实现：文件内容写入本机 ${spm.files.root:./uploads} 目录，
 * 元数据写入 stored_files。设置 spm.files.local-fallback=false 可关闭本实现，改用 D 提供的网关。
 */
@Component
@ConditionalOnProperty(prefix = "spm.files", name = "local-fallback", havingValue = "true", matchIfMissing = true)
class LocalStoredFileGateway implements StoredFileGateway {
    private static final String PREFIX_ASSIGNMENT = "assignments";
    private static final String PREFIX_SUBMISSION = "submissions";

    private final AssignmentRepository repo;
    private final Path root;

    LocalStoredFileGateway(AssignmentRepository repo, @Value("${spm.files.root:./uploads}") String root) {
        this.repo = repo;
        this.root = Paths.get(root).toAbsolutePath().normalize();
    }

    @Override
    public StoredFileInfo store(long uploaderId, String originalName, String contentType, byte[] content, String purpose) {
        if (content == null || content.length == 0) {
            throw ApiException.invalid("文件内容为空，无法上传");
        }
        String folder = switch (purpose == null ? "" : purpose) {
            case "ASSIGNMENT" -> PREFIX_ASSIGNMENT;
            case "SUBMISSION" -> PREFIX_SUBMISSION;
            default -> throw ApiException.invalid("不支持的文件用途");
        };
        String storageKey = folder + "/" + UUID.randomUUID() + extensionOf(originalName);
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException ex) {
            throw new IllegalStateException("保存上传文件失败", ex);
        }
        try {
            long fileId = repo.insertFile(uploaderId, originalName, storageKey, contentType, content.length);
            return new StoredFileInfo(fileId, originalName, content.length, contentType);
        } catch (RuntimeException ex) {
            deleteQuietly(target);
            throw ex;
        }
    }

    @Override
    public byte[] load(StoredFileMeta meta) {
        Path path = resolve(meta.storageKey());
        try {
            return Files.readAllBytes(path);
        } catch (IOException ex) {
            // 样例数据只有 stored_files 元数据、磁盘上没有文件内容，下载演示文件时即时生成
            byte[] demoContent = DemoFileContent.forMissingDemoFile(meta);
            if (demoContent != null) {
                return demoContent;
            }
            throw ApiException.notFound("文件内容不存在或已被清理");
        }
    }

    @Override
    public void deleteContent(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        deleteQuietly(resolve(storageKey));
    }

    private Path resolve(String storageKey) {
        Path path = root.resolve(storageKey).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalStateException("非法的存储路径");
        }
        return path;
    }

    private static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot).toLowerCase(Locale.ROOT);
        return ext.matches("\\.[a-z0-9]{1,10}") ? ext : "";
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 清理旧文件失败不影响主流程，文件仅留在本机上传目录中
        }
    }
}
