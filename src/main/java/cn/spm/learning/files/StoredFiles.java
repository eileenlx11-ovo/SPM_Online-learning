package cn.spm.learning.files;

import cn.spm.learning.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 文件的物理位置只在服务器使用。业务记录与元数据同事务，回滚清理新文件，提交后才清理旧文件。 */
@Service
public class StoredFiles {
    public enum Purpose {
        AVATAR("accounts/avatars/"), MATERIAL("materials/"), ASSIGNMENT("assignments/"), SUBMISSION("submissions/");

        private final String base;
        Purpose(String base) { this.base = base; }
        String folder(long courseId) { return this == AVATAR ? base : base + courseId + "/"; }
    }

    private static final Logger log = LoggerFactory.getLogger(StoredFiles.class);
    private final JdbcClient db;
    private final Path root;
    private final boolean local;

    StoredFiles(JdbcClient db, @Value("${spm.storage-root:./uploads}") String root, Environment env) {
        this.db = db;
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.local = env.matchesProfiles("local");
    }

    public boolean belongsTo(StoredFileMeta file, Purpose purpose, long courseId) {
        return file.storageKey().startsWith(purpose.folder(courseId));
    }

    public Optional<StoredFileMeta> find(long id) {
        return db.sql("""
            SELECT id, uploaded_by, original_name, storage_key, content_type, size_bytes FROM stored_files WHERE id=?
            """).param(id).query(StoredFileMeta.class).optional();
    }

    @Transactional
    public StoredFileInfo store(long user, MultipartFile part, Purpose purpose, long courseId) {
        try {
            return store(user, part.getOriginalFilename(), part.getContentType(), part.getBytes(), purpose, courseId);
        } catch (IOException ex) {
            throw new IllegalStateException("读取上传文件失败", ex);
        }
    }

    @Transactional
    public StoredFileInfo store(long user, String name, String type, byte[] bytes, Purpose purpose, long courseId) {
        name = UploadRules.safeOriginalName(name);
        type = UploadRules.contentType(type);
        if (bytes.length == 0 || bytes.length > UploadRules.MAX_SIZE) {
            throw ApiException.invalid("文件内容不能为空，且大小不能超过 30 MB");
        }
        String key = purpose.folder(courseId) + UUID.randomUUID();
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException ex) {
            throw new IllegalStateException("无法保存上传文件", ex);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) remove(target);
            }
        });
        var keys = new GeneratedKeyHolder();
        db.sql("""
            INSERT INTO stored_files(uploaded_by,original_name,storage_key,content_type,size_bytes)
            VALUES(?,?,?,?,?)
            """).params(user, name, key, type, bytes.length).update(keys, "id");
        return new StoredFileInfo(Objects.requireNonNull(keys.getKey()).longValue(), name, bytes.length, type);
    }

    @Transactional
    public void release(long fileId) {
        var meta = find(fileId);
        if (meta.isEmpty()) return;
        int removed = db.sql("""
            DELETE FROM stored_files WHERE id=:id
              AND NOT EXISTS (SELECT 1 FROM submissions WHERE file_id=:id)
              AND NOT EXISTS (SELECT 1 FROM assignments WHERE attachment_file_id=:id)
              AND NOT EXISTS (SELECT 1 FROM materials WHERE file_id=:id)
              AND NOT EXISTS (SELECT 1 FROM users WHERE avatar_file_id=:id)
            """).param("id",fileId).update();
        if (removed == 1 && !meta.get().storageKey().startsWith("demo/")) {
            Path target = resolve(meta.get().storageKey());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { remove(target); }
            });
        }
    }

    /** 通用下载只认仍有效的业务关联，上传者身份不能绕开退课、换版或删除。 */
    @Transactional(readOnly = true)
    FileDownload download(long user, long fileId) {
        boolean allowed = db.sql("""
            SELECT 1 FROM users u WHERE u.id=:user AND u.status='ACTIVE' AND (
                u.avatar_file_id=:id OR EXISTS (
                    SELECT 1 FROM course_members cm JOIN courses c ON cm.course_id=c.id
                    JOIN chapters ch ON ch.course_id=c.id JOIN materials m ON m.chapter_id=ch.id
                    WHERE cm.user_id=u.id AND c.status='ACTIVE' AND m.file_id=:id
                ) OR EXISTS (
                    SELECT 1 FROM course_members cm JOIN assignments a ON a.course_id=cm.course_id
                    WHERE cm.user_id=u.id AND a.attachment_file_id=:id AND (a.status='PUBLISHED' OR u.role='TEACHER')
                ) OR EXISTS (
                    SELECT 1 FROM course_members cm JOIN assignments a ON a.course_id=cm.course_id
                    JOIN submissions s ON s.assignment_id=a.id
                    WHERE cm.user_id=u.id AND s.file_id=:id AND (s.student_id=u.id OR u.role='TEACHER')
                )
            )
            """).param("user",user).param("id",fileId).query(Integer.class).optional().isPresent();
        if (!allowed) throw ApiException.notFound("找不到可下载的文件");
        var meta = find(fileId).orElseThrow(() -> ApiException.notFound("文件不存在"));
        return new FileDownload(meta.originalName(),meta.contentType(),load(meta));
    }

    public byte[] load(StoredFileMeta file) {
        try {
            if (local && file.storageKey().matches("demo/materials/[0-9]+\\.(pdf|docx|pptx)")) {
                return new ClassPathResource(file.storageKey()).getContentAsByteArray();
            }
            if (local && file.storageKey().startsWith("demo/submissions/")) {
                byte[] demo = DemoFileContent.forMissingDemoFile(file);
                if (demo != null) return demo;
            }
            return Files.readAllBytes(resolve(file.storageKey()));
        } catch (IOException ex) {
            throw ApiException.notFound("文件内容不存在，请联系上传者");
        }
    }

    private Path resolve(String key) {
        Path file = root.resolve(key).normalize();
        if (!file.startsWith(root) || file.equals(root)) throw new IllegalStateException("非法存储路径");
        return file;
    }

    private void remove(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            log.warn("文件清理失败，请检查上传目录", ex);
        }
    }
}
