package cn.spm.learning.accounts;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 本地和联调环境分开存储，备份时与数据库一起保留。 */
@Component
class AvatarStorage {
    private final Path root;

    AvatarStorage(@org.springframework.beans.factory.annotation.Value("${spm.storage-root:${java.io.tmpdir}/spm}") String root) {
        this.root = Path.of(root, "accounts", "avatars");
    }

    void save(String storageKey, byte[] bytes) throws IOException {
        Files.createDirectories(root);
        Path target = resolve(storageKey);
        Files.write(target, bytes);
    }

    byte[] load(String storageKey) {
        try {
            return Files.readAllBytes(resolve(storageKey));
        } catch (IOException ex) {
            throw new AccountException(404, "NOT_FOUND", "头像文件不存在");
        }
    }

    private Path resolve(String storageKey) {
        String name = storageKey.substring(storageKey.lastIndexOf('/') + 1);
        return root.resolve(name);
    }
}
