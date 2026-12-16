package cn.spm.learning.accounts;

import java.time.Instant;
import java.util.List;

/** 账号模块各接口共用的请求与响应结构。响应中不出现密码摘要。 */
final class AccountDtos {
    private AccountDtos() {
    }

    record RegisterRequest(String loginName, String displayName, String password, String role) {
    }

    record LoginRequest(String loginName, String password) {
    }

    record LoginResponse(AccountView account, String csrfToken) {
    }

    record AccountView(long id, String loginName, String displayName, String role, String status,
                       Long avatarFileId, Instant createdAt) {
    }

    record PasswordRequest(String oldPassword, String newPassword) {
    }

    record ProfileRequest(String displayName) {
    }

    record StatusRequest(String status) {
    }

    record ReviewRequest(boolean approved) {
    }

    record ResetRequest(String newPassword) {
    }

    record ResetResponse(long userId, String password) {
    }

    record InitRequest(String adminLoginName, String adminPassword) {
    }

    record InitResponse(boolean adminCreated, String adminLoginName, String adminPassword) {
    }

    record AccountList(List<AccountView> items) {
    }

    record MessageResponse(String message) {
    }
}
