package cn.spm.learning.accounts;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static cn.spm.learning.accounts.AccountDtos.AccountView;

/** users 表的读写只在这里出现，SQL 全部参数化。 */
@Repository
@Profile("local")
class AccountRepository {
    private final JdbcClient db;

    AccountRepository(JdbcClient db) {
        this.db = db;
    }

    Optional<AccountView> findById(long id) {
        return db.sql("""
                        SELECT id, login_name, display_name, role, status, avatar_file_id, created_at
                        FROM users WHERE id = ?
                        """)
                .params(id)
                .query(AccountRepository::mapAccount)
                .optional();
    }

    Optional<StoredCredential> findCredentialByLoginName(String loginName) {
        return db.sql("SELECT id, password_hash FROM users WHERE login_name = ?")
                .params(loginName)
                .query((rs, row) -> new StoredCredential(rs.getLong("id"), rs.getString("password_hash")))
                .optional();
    }

    boolean existsByLoginName(String loginName) {
        return db.sql("SELECT COUNT(*) FROM users WHERE login_name = ?")
                .params(loginName)
                .query(Integer.class)
                .single() > 0;
    }

    long insert(String loginName, String displayName, String role, String status, String passwordHash) {
        db.sql("""
                        INSERT INTO users (login_name, display_name, role, status, password_hash)
                        VALUES (?, ?, ?, ?, ?)
                        """)
                .params(loginName, displayName, role, status, passwordHash)
                .update();
        return db.sql("SELECT id FROM users WHERE login_name = ?")
                .params(loginName)
                .query(Long.class)
                .single();
    }

    void updatePassword(long userId, String passwordHash) {
        db.sql("UPDATE users SET password_hash = ? WHERE id = ?")
                .params(passwordHash, userId)
                .update();
    }

    void updateStatus(long userId, String status) {
        db.sql("UPDATE users SET status = ? WHERE id = ?")
                .params(status, userId)
                .update();
    }

    void updateDisplayName(long userId, String displayName) {
        db.sql("UPDATE users SET display_name = ? WHERE id = ?")
                .params(displayName, userId)
                .update();
    }

    void updateAvatar(long userId, long fileId) {
        db.sql("UPDATE users SET avatar_file_id = ? WHERE id = ?")
                .params(fileId, userId)
                .update();
    }

    List<AccountView> listAll() {
        return db.sql("""
                        SELECT id, login_name, display_name, role, status, avatar_file_id, created_at
                        FROM users ORDER BY id
                        """)
                .query(AccountRepository::mapAccount)
                .list();
    }

    long countByRole(String role) {
        return db.sql("SELECT COUNT(*) FROM users WHERE role = ?")
                .params(role)
                .query(Long.class)
                .single();
    }

    List<String> loginsWithoutPassword() {
        return db.sql("SELECT login_name FROM users WHERE password_hash IS NULL ORDER BY id")
                .query(String.class)
                .list();
    }

    void writeAudit(Long actorId, String action, String targetType, Long targetId, boolean success) {
        db.sql("""
                        INSERT INTO audit_logs (actor_id, action, target_type, target_id, success)
                        VALUES (?, ?, ?, ?, ?)
                        """)
                .params(actorId, action, targetType, targetId, success)
                .update();
    }

    Optional<StoredFile> findFile(long fileId) {
        return db.sql("SELECT id, original_name, content_type, size_bytes FROM stored_files WHERE id = ?")
                .params(fileId)
                .query((rs, row) -> new StoredFile(
                        rs.getLong("id"), rs.getString("original_name"),
                        rs.getString("content_type"), rs.getLong("size_bytes")))
                .optional();
    }

    long insertAvatarFile(long userId, String originalName, String contentType,
                          long sizeBytes, String storageKey) {
        db.sql("""
                        INSERT INTO stored_files (uploaded_by, original_name, storage_key, content_type, size_bytes)
                        VALUES (?, ?, ?, ?, ?)
                        """)
                .params(userId, originalName, storageKey, contentType, sizeBytes)
                .update();
        return db.sql("SELECT id FROM stored_files WHERE storage_key = ?")
                .params(storageKey)
                .query(Long.class)
                .single();
    }

    Optional<AvatarBlob> findAvatar(long fileId) {
        return db.sql("SELECT storage_key, content_type FROM stored_files WHERE id = ?")
                .params(fileId)
                .query((rs, row) -> new AvatarBlob(
                        rs.getString("storage_key"), rs.getString("content_type")))
                .optional();
    }

    private static AccountView mapAccount(ResultSet rs, int row) throws SQLException {
        long id = rs.getLong("id");
        String loginName = rs.getString("login_name");
        String displayName = rs.getString("display_name");
        String role = rs.getString("role");
        String status = rs.getString("status");
        long avatar = rs.getLong("avatar_file_id");
        Long avatarFileId = rs.wasNull() ? null : avatar;
        Instant createdAt = rs.getObject("created_at", OffsetDateTime.class).toInstant();
        return new AccountView(id, loginName, displayName, role, status, avatarFileId, createdAt);
    }

    record StoredCredential(long id, String passwordHash) {
    }

    record StoredFile(long id, String originalName, String contentType, long sizeBytes) {
    }

    record AvatarBlob(String storageKey, String contentType) {
    }
}
