package cn.spm.learning.accounts;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 从会话读取身份的实现只在 local 装载，联调环境由组长统一接入真实会话。
 * 每次取身份都复核账号状态，禁用后已有会话立即失效，覆盖所有引用 CurrentUser 的模块。
 */
@Component
@Profile("local")
class SessionCurrentUser implements CurrentUser {
    private final SessionAuth auth;
    private final AccountRepository repository;

    SessionCurrentUser(SessionAuth auth, AccountRepository repository) {
        this.auth = auth;
        this.repository = repository;
    }

    @Override
    public long requireId() {
        long id = auth.requireId();
        var account = repository.findById(id).orElseThrow(AccountException::unauthenticated);
        if (!"ACTIVE".equals(account.status())) {
            throw AccountException.unauthenticated();
        }
        return id;
    }
}
