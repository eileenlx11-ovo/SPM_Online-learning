package cn.spm.learning.accounts;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 本地演示把头像字节放在用户目录之外的独立文件夹，数据库只保存存储键。
 * 联调环境由 D 的文件服务统一保管，届时替换这一层即可。
 */
@Component
@Profile("local")
class AvatarStorage {
    private final Path root = Path.of(System.getProperty("java.io.tmpdir"), "spm-avatars");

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
