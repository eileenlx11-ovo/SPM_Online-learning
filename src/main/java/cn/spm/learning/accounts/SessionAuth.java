package cn.spm.learning.accounts;

import jakarta.servlet.http.HttpSession;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/**
 * 登录身份只保存在服务端会话里。浏览器得到的是会话编号，账号编号不随请求正文传递。
 * 本地样例在没有人登录时仍以 101（学生甲）显示，便于各模块先用模拟数据独立开发。
 */
@Component
@Profile("local")
class SessionAuth {
    static final String USER_ID = "spm.userId";
    static final String CSRF = "spm.csrfToken";
    static final String LOGGED_OUT = "spm.loggedOut";
    private static final long SAMPLE_STUDENT = 101L;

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

    long requireId() {
        HttpSession current = session(false);
        if (current != null) {
            Object value = current.getAttribute(USER_ID);
            if (value instanceof Long id) {
                return id;
            }
            if (Boolean.TRUE.equals(current.getAttribute(LOGGED_OUT))) {
                throw AccountException.unauthenticated();
            }
        }
        return SAMPLE_STUDENT;
    }

    void signIn(long userId, String csrfToken) {
        HttpSession web = session(true);
        web.setAttribute(USER_ID, userId);
        web.setAttribute(CSRF, csrfToken);
        web.removeAttribute(LOGGED_OUT);
    }

    void signOut() {
        HttpSession web = session(false);
        if (web != null) {
            web.removeAttribute(USER_ID);
            web.removeAttribute(CSRF);
            web.setAttribute(LOGGED_OUT, Boolean.TRUE);
        }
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
