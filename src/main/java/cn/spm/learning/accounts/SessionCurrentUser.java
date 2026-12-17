package cn.spm.learning.accounts;

import org.springframework.stereotype.Component;

/** 每次访问受保护资源都核对当前账号状态和会话版本。 */
@Component
class SessionCurrentUser implements CurrentUser {
    private final SessionAuth auth;
    private final AccountRepository repository;

    SessionCurrentUser(SessionAuth auth, AccountRepository repository) {
        this.auth = auth;
        this.repository = repository;
    }

    @Override
    public long requireId() {
        return requireRole(false);
    }

    @Override
    public long requireAdmin() {
        return requireRole(true);
    }

    private long requireRole(boolean admin) {
        long id = auth.currentUserId().orElseThrow(AccountException::unauthenticated);
        String role = repository.activeRole(id, auth.version());
        if (admin && !"ADMIN".equals(role)) throw AccountException.forbidden("需要管理员权限");
        return id;
    }

    @Override
    public void requireCsrf(String token) {
        auth.requireCsrf(token);
    }
}
