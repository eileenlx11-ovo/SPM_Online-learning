package cn.spm.learning.attempts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/** 仅约束新增 G 接口，不注册全局过滤器，不改变其他模块的请求。 */
@Component
class AttemptSecurity {
    // 读取 B 登录会话的令牌。当前主分支的模拟身份只使用 G 的独立令牌。
    private static final String ACCOUNT_TOKEN = "spm.csrfToken";
    private static final String LOCAL_TOKEN = AttemptSecurity.class.getName() + ".CSRF";
    private static final SecureRandom RANDOM = new SecureRandom();
    private record Token(long userId, String value) {}
    private final AttemptAccess access;
    AttemptSecurity(AttemptAccess access) { this.access = access; }

    String token(HttpServletRequest request) {
        long userId = access.student();
        var session = request.getSession(true);
        synchronized (session) {
            String token = currentToken(session, userId);
            if (token == null) {
                byte[] bytes = new byte[32];
                RANDOM.nextBytes(bytes);
                token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
                session.setAttribute(LOCAL_TOKEN, new Token(userId, token));
            }
            return token;
        }
    }

    private String currentToken(HttpSession session, long userId) {
        if (session == null) return null;
        if (session.getAttribute(ACCOUNT_TOKEN) instanceof String token && !token.isBlank()) return token;
        if (session.getAttribute(LOCAL_TOKEN) instanceof Token token && token.userId() == userId) return token.value();
        return null;
    }

    void check(HttpServletRequest request) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) return;
        String expected = currentToken(request.getSession(false), access.student());
        String actual = request.getHeader("X-CSRF-Token");
        if (expected == null || actual == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8))) throw AttemptException.forbidden("页面校验已失效，请刷新后重试");
        String origin = request.getHeader("Origin");
        if (origin != null) {
            try {
                URI uri = URI.create(origin);
                int port = uri.getPort() < 0 ? ("https".equals(uri.getScheme()) ? 443 : 80) : uri.getPort();
                if (!request.getScheme().equals(uri.getScheme()) || !request.getServerName().equalsIgnoreCase(uri.getHost())
                        || request.getServerPort() != port) throw AttemptException.forbidden("请从本站页面提交");
            } catch (IllegalArgumentException ex) { throw AttemptException.forbidden("请求来源无效"); }
        }
    }

}
