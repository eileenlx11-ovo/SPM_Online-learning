package cn.spm.learning.accounts;

import cn.spm.learning.platform.AuditLog;
import cn.spm.learning.platform.AuditLog.Action;
import cn.spm.learning.platform.AuditLog.Target;
import org.springframework.transaction.annotation.Transactional;
import javax.imageio.ImageIO;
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
class AccountService {
    private static final Set<String> APPLICABLE_ROLES = Set.of("STUDENT", "TEACHER");
    private static final Set<String> ASSIGNABLE_STATUSES = Set.of("ACTIVE", "DISABLED");
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final AccountRepository repository;
    private final AuditLog audit;
    private final PasswordHasher hasher;
    private final SessionAuth auth;
    private final CurrentUser currentUser;
    private final AvatarStorage avatars;
    private final SecureRandom random = new SecureRandom();

    AccountService(AccountRepository repository, PasswordHasher hasher, SessionAuth auth,
                   CurrentUser currentUser, AvatarStorage avatars, AuditLog audit) {
        this.audit = audit;
        this.repository = repository;
        this.hasher = hasher;
        this.auth = auth;
        this.currentUser = currentUser;
        this.avatars = avatars;
    }

    AccountView me() {
        return activeAccount(currentUser.requireId());
    }

    @Transactional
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
        audit.record(id, Action.REGISTER, Target.USER, id, true);
        return new RegisterResult(repository.findById(id).orElseThrow(), role);
    }

    LoginResponse login(LoginRequest request) {
        String loginName = request.loginName() == null ? "" : request.loginName().trim();
        String password = request.password() == null ? "" : request.password();
        AccountRepository.StoredCredential credential = repository.findCredentialByLoginName(loginName)
                .orElseThrow(() -> {
                    audit.record(null, Action.LOGIN, Target.USER, null, false);
                    return AccountException.unauthenticated();
                });
        if (!hasher.matches(password, credential.passwordHash()) || !"ACTIVE".equals(credential.status())) {
            audit.record(credential.id(), Action.LOGIN, Target.USER, credential.id(), false);
            throw AccountException.unauthenticated();
        }
        AccountView account = activeAccount(credential.id());
        String token = newToken();
        audit.record(account.id(), Action.LOGIN, Target.USER, account.id(), true);
        auth.signIn(account.id(), credential.sessionVersion(), token);
        return new LoginResponse(account, token);
    }

    void logout() {
        auth.signOut();
    }

    @Transactional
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
        audit.record(userId, Action.CHANGE_PASSWORD, Target.USER, userId, true);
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
        if (bytes.length > 5 * 1024 * 1024 || !isImage(contentType, bytes)) {
            throw AccountException.invalid("请选择 5 MB 以内的 JPG、PNG、GIF 或 BMP 图片");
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

    @Transactional
    AccountView review(long userId, ReviewRequest request) {
        requireAdmin();
        AccountView target = repository.findById(userId)
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "找不到该账号"));
        if (!APPLICABLE_ROLES.contains(target.role())) {
            throw AccountException.invalid("不能审核管理员账号");
        }
        if (!"PENDING".equals(target.status())) throw AccountException.conflict("此账号已审核");
        repository.updateStatus(userId, request.approved() ? "ACTIVE" : "REJECTED");
        audit.record(currentUser.requireId(), request.approved() ? Action.APPROVE : Action.REJECT, Target.USER, userId, true);
        return repository.findById(userId).orElseThrow();
    }

    @Transactional
    AccountView changeStatus(long userId, StatusRequest request) {
        requireAdmin();
        String status = request.status() == null ? "" : request.status().trim().toUpperCase(Locale.ROOT);
        if (!ASSIGNABLE_STATUSES.contains(status)) {
            throw AccountException.invalid("仅允许启用或停用账号");
        }
        AccountView target = repository.findById(userId)
                .orElseThrow(() -> new AccountException(404, "NOT_FOUND", "找不到该账号"));
        if (userId == currentUser.requireId() && "DISABLED".equals(status)) {
            throw AccountException.invalid("不能禁用当前登录的账号");
        }
        if (!ASSIGNABLE_STATUSES.contains(target.status())) throw AccountException.conflict("请先完成账号审核");
        if (status.equals(target.status())) return target;
        repository.updateStatus(userId, status);
        audit.record(currentUser.requireId(), Action.SET_STATUS, Target.USER, userId, true);
        return repository.findById(userId).orElseThrow();
    }

    @Transactional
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
        audit.record(currentUser.requireId(), Action.RESET_PASSWORD, Target.USER, userId, true);
        return new ResetResponse(userId, password);
    }

    @Transactional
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

    private void requireAdmin() {
        currentUser.requireAdmin();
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
        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Set.of("jpeg", "png", "gif", "bmp").contains(format) || !contentType.equals("image/" + format)) {
                    return false;
                }
                return (long) reader.getWidth(0) * reader.getHeight(0) <= 16_000_000 && reader.read(0) != null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            return false;
        }
    }

    record RegisterResult(AccountView account, String role) {
    }

    record AvatarBlob(byte[] content, String contentType) {
    }
}
