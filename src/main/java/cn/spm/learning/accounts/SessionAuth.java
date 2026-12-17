package cn.spm.learning.accounts;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/** 登录时更换会话编号。账号停用或密码变化时，旧版本的会话全部失效。 */
@Component
class SessionAuth {
    static final String USER_ID = "spm.userId";
    static final String CSRF = "spm.csrfToken";
    static final String VERSION = "spm.version";

    private HttpSession session(boolean create) {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes web) {
            return web.getRequest().getSession(create);
        }
        return null;
    }

    Optional<Long> currentUserId() {
        HttpSession current = session(false);
        if (current == null) {
            return Optional.empty();
        }
        Object value = current.getAttribute(USER_ID);
        return value instanceof Long id ? Optional.of(id) : Optional.empty();
    }

    long version() {
        var web = session(false);
        if (web != null && web.getAttribute(VERSION) instanceof Long version) return version;
        throw AccountException.unauthenticated();
    }

    void signIn(long userId, long version, String csrfToken) {
        HttpSession web = session(true);
        ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest().changeSessionId();
        web.setAttribute(USER_ID, userId);
        web.setAttribute(VERSION, version);
        web.setAttribute(CSRF, csrfToken);
    }

    void signOut() {
        HttpSession web = session(false);
        if (web != null) web.invalidate();
    }

    String currentCsrf() {
        HttpSession web = session(false);
        Object token = web == null ? null : web.getAttribute(CSRF);
        return token instanceof String value ? value : "";
    }

    void requireCsrf(String provided) {
        String expected = currentCsrf();
        if (expected.isEmpty() || !expected.equals(provided)) {
            throw AccountException.forbidden("请求校验失败，请重新登录");
        }
    }
}
