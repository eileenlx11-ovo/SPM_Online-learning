package cn.spm.learning.assignments;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 本地演示用的身份入口：B 的正式登录尚未合入前，通过请求头 X-Dev-User 切换身份，
 * 便于分别验证学生、教师与访客的权限。只在 local 环境生效，不读取也不接受生产请求头。
 * 不带头时仍是学生甲（101），与项目原有样例一致。B 的登录合入后删除本类即可。
 */
@Component
@Primary
@Profile("local")
class DevCurrentUser implements CurrentUser {

    @Override
    public long requireId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return 101L;
        }
        String raw = attributes.getRequest().getHeader("X-Dev-User");
        if (raw == null || raw.isBlank()) {
            return 101L;
        }
        String value = raw.trim();
        if ("guest".equalsIgnoreCase(value)) {
            return 0L;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
