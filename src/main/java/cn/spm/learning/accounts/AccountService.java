package cn.spm.learning.accounts;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static cn.spm.learning.accounts.AccountDtos.*;

/** 注册、审核、登录、会话和密码的业务规则集中在这里。 */
@Service
@Profile("local")
class AccountService {
    private static final Set<String> APPLICABLE_ROLES = Set.of("STUDENT", "TEACHER");
    private static final Set<String> ASSIGNABLE_STATUSES = Set.of("ACTIVE", "DISABLED", "REJECTED");
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final AccountRepository repository;
    private final PasswordHasher hasher;
    private final SessionAuth auth;
    private final CurrentUser currentUser;
    private final AvatarStorage avatars;
    private final SecureRandom random = new SecureRandom();

    AccountService(AccountRepository repository, PasswordHasher hasher, SessionAuth auth,
                   CurrentUser currentUser, AvatarStorage avatars) {
        this.repository = repository;
        this.hasher = hasher;
        this.auth = auth;
        this.currentUser = currentUser;
        this.avatars = avatars;
    }

    AccountView me() {
        return activeAccount(currentUser.requireId());
    }

    RegisterResult register(RegisterRequest request) {
        String role = normalizeRole(request.role());
        if (!APPLICABLE_ROLES.contains(role)) {
            throw AccountException.forbidden("管理员账号由系统预置，不能自行注册");
        }
        String loginName = requireText(request.loginName(), "登录名");
        String displayName = requireText(request.displayName(), "姓名");
        String password = requirePassword(request.password());
        if (loginName.length() > 80 || displayName.length() > 80) {
            throw AccountException.invalid("登录名或姓名过长");
        }
        if (repository.existsByLoginName(loginName)) {
            throw AccountException.conflict("登录名已存在");
        }
        long id = repository.insert(loginName, displayName, role, "PENDING", hasher.hash(password));
        audit(id, "REGISTER", "USER", id, true);
        return new RegisterResult(repository.findById(id).orElseThrow(), role);
    }

    LoginResponse login(LoginRequest request) {
        String loginName = request.loginName() == null ? "" : request.loginName().trim();
        String password = request.password() == null ? "" : request.password();
        AccountRepository.StoredCredential credential = repository.findCredentialByLoginName(loginName)
                .orElseThrow(() -> {
                    audit(null, "LOGIN", "USER", null, false);
                    return AccountException.unauthenticated();
                });
        if (!hasher.matches(password, credential.passwordHash())) {
            audit(credential.id(), "LOGIN", "USER", credential.id(), false);
            throw AccountException.unauthenticated();
        }
        AccountView account = activeAccount(credential.id());
        String token = newToken();
        auth.signIn(account.id(), token);
        audit(account.id(), "LOGIN", "USER", account.id(), true);
        return new LoginResponse(account, token);
    }

    void logout() {
        auth.signOut();
    }

    AccountView changePassword(long userId, PasswordRequest request) {
        AccountView account = activeAccount(userId);
        String oldPassword = request.oldPassword() == null ? "" : request.oldPassword();
        String newPassword = requirePassword(request.newPassword());
        AccountRepository.StoredCredential credential = repository.findCredentialByLoginName(account.loginName())
                .orElseThrow(AccountException::unauthenticated);
        if (!hasher.matches(oldPassword, credential.passwordHash())) {
            throw AccountException.invalid("原密码不正确");
        }
        repository.updatePassword(userId, hasher.hash(newPassword));
        return repository.findById(userId).orElseThrow();
    }

    AccountView updateProfile(long userId, ProfileRequest request) {
        activeAccount(userId);
        String displayName = requireText(request.displayName(), "姓名");
        if (displayName.length() > 80) {
            throw AccountException.invalid("姓名过长");
        }
        repository.updateDisplayName(userId, displayName);
        return repository.findById(userId).orElseThrow();
    }

    AccountView updateAvatar(long userId, MultipartFile file) throws IOException {
        activeAccount(userId);
        if (file == null || file.isEmpty()) {
            throw AccountException.invalid("请选择图片文件");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        byte[] bytes = file.getBytes();
        if (!isImage(contentType, bytes)) {
            throw AccountException.invalid("头像必须是 JPG、PNG、GIF、BMP 或 WebP 图片");
        }
        String originalName = file.getOriginalFilename() == null ? "avatar" : file.getOriginalFilename();
        String storageKey = "accounts/avatars/" + UUID.randomUUID();
        avatars.save(storageKey, bytes);
        long fileId = repository.insertAvatarFile(userId, originalName, contentType, bytes.length, storageKey);
        repository.updateAvatar(userId, fileId);
        return repository.findById(userId).orElseThrow();
    }

    AvatarBlob avatar(long userId) {
        AccountView account = activeAccount(userId);
        if (account.avatarFileId() == null) {
            throw new AccountException(404, "NOT_FOUND", "尚未设置头像");
        }
        AccountRepository.AvatarBlob meta = repository.findAvatar(account.avatarFileId())
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "头像文件不存在"));
        return new AvatarBlob(avatars.load(meta.storageKey()), meta.contentType());
    }

    List<AccountView> accounts() {
        requireAdmin();
        return repository.listAll();
    }

    AccountView review(long userId, ReviewRequest request) {
        requireAdmin();
        AccountView target = repository.findById(userId)
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "找不到该账号"));
        if (!APPLICABLE_ROLES.contains(target.role())) {
            throw AccountException.invalid("不能审核管理员账号");
        }
        repository.updateStatus(userId, request.approved() ? "ACTIVE" : "REJECTED");
        audit(currentUser.requireId(), request.approved() ? "APPROVE" : "REJECT", "USER", userId, true);
        return repository.findById(userId).orElseThrow();
    }

    AccountView changeStatus(long userId, StatusRequest request) {
        requireAdmin();
        String status = request.status() == null ? "" : request.status().trim().toUpperCase(Locale.ROOT);
        if (!ASSIGNABLE_STATUSES.contains(status)) {
            throw AccountException.invalid("账号状态只能是 ACTIVE、DISABLED 或 REJECTED");
        }
        AccountView target = repository.findById(userId)
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "找不到该账号"));
        if (userId == currentUser.requireId() && "DISABLED".equals(status)) {
            throw AccountException.invalid("不能禁用当前登录的账号");
        }
        repository.updateStatus(userId, status);
        audit(currentUser.requireId(), "SET_STATUS", "USER", userId, true);
        return repository.findById(userId).orElseThrow();
    }

    ResetResponse resetPassword(long userId, ResetRequest request) {
        requireAdmin();
        AccountView target = repository.findById(userId)
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "找不到该账号"));
        if (!APPLICABLE_ROLES.contains(target.role())) {
            throw AccountException.invalid("只能重置学生或教师账号的密码");
        }
        String password = request.newPassword() == null || request.newPassword().isBlank()
                ? newPassword() : requirePassword(request.newPassword());
        repository.updatePassword(userId, hasher.hash(password));
        audit(currentUser.requireId(), "RESET_PASSWORD", "USER", userId, true);
        return new ResetResponse(userId, password);
    }

    InitResponse initialize(InitRequest request) {
        String loginName = request.adminLoginName() == null || request.adminLoginName().isBlank()
                ? "admin" : request.adminLoginName().trim();
        String provided = request.adminPassword();
        long admins = repository.countByRole("ADMIN");
        if (admins > 1) {
            throw AccountException.conflict("管理员账号异常，请检查数据");
        }
        if (admins == 0) {
            String password = provided == null || provided.isBlank() ? newPassword() : requirePassword(provided);
            repository.insert(loginName, "管理员", "ADMIN", "ACTIVE", hasher.hash(password));
            return new InitResponse(true, loginName, password);
        }
        AccountView existing = repository.listAll().stream()
                .filter(item -> "ADMIN".equals(item.role())).findFirst().orElseThrow();
        AccountRepository.StoredCredential credential =
                repository.findCredentialByLoginName(existing.loginName()).orElseThrow();
        if (credential.passwordHash() == null) {
            String password = provided == null || provided.isBlank() ? newPassword() : requirePassword(provided);
            repository.updatePassword(existing.id(), hasher.hash(password));
            return new InitResponse(false, existing.loginName(), password);
        }
        return new InitResponse(false, existing.loginName(), "");
    }

    private AccountView activeAccount(long userId) {
        AccountView account = repository.findById(userId)
                .orElseThrow(AccountException::unauthenticated);
        if (!"ACTIVE".equals(account.status())) {
            throw AccountException.unauthenticated();
        }
        return account;
    }

    private void audit(Long actorId, String action, String targetType, Long targetId, boolean success) {
        repository.writeAudit(actorId, action, targetType, targetId, success);
    }

    private void requireAdmin() {
        AccountView account = activeAccount(currentUser.requireId());
        if (!"ADMIN".equals(account.role())) {
            throw AccountException.forbidden("需要管理员权限");
        }
    }

    private static String normalizeRole(String role) {
        return role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw AccountException.invalid(label + "不能为空");
        }
        return value.trim();
    }

    private static String requirePassword(String value) {
        if (value == null || value.length() < MIN_PASSWORD_LENGTH) {
            throw AccountException.invalid("密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        return value;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String newPassword() {
        return newToken();
    }

    private static boolean isImage(String contentType, byte[] bytes) {
        if (!contentType.startsWith("image/")) {
            return false;
        }
        if (bytes.length >= 8 && startsWith(bytes, new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})) {
            return true;
        }
        if (bytes.length >= 3 && startsWith(bytes, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})) {
            return true;
        }
        if (bytes.length >= 6 && (startsWith(bytes, "GIF87a".getBytes())
                || startsWith(bytes, "GIF89a".getBytes()))) {
            return true;
        }
        if (bytes.length >= 2 && startsWith(bytes, "BM".getBytes())) {
            return true;
        }
        return bytes.length >= 12 && startsWith(bytes, "RIFF".getBytes())
                && new String(bytes, 8, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("WEBP");
    }

    private static boolean startsWith(byte[] actual, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (actual[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    record RegisterResult(AccountView account, String role) {
    }

    record AvatarBlob(byte[] content, String contentType) {
    }
}
