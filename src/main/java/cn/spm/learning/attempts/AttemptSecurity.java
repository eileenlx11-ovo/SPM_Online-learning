package cn.spm.learning.attempts;

import cn.spm.learning.accounts.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.URI;

/** 答卷写请求使用账号模块的会话校验，浏览器请求同时检查来源。 */
@Component
class AttemptSecurity {
    private final CurrentUser currentUser;

    AttemptSecurity(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    void check(HttpServletRequest request) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) return;
        currentUser.requireId();
        currentUser.requireCsrf(request.getHeader("X-CSRF-Token"));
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
