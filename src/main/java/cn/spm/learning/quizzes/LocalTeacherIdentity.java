package cn.spm.learning.quizzes;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 本地查看教师界面用的教师身份：仅 local 且启动参数 -Dspm.local.demo-teacher=true 时生效，
 * 以样例教师（编号 2）作为当前身份；默认不注册，仍是 B 的学生甲样例，不影响自动化测试。
 * 只用于本地开发，不提供界面切换入口，不使用 Cookie 覆盖身份；B 的正式登录合并后可删除本类。
 */
@Component
@Primary
@Profile("local")
@ConditionalOnProperty(name = "spm.local.demo-teacher", havingValue = "true")
class LocalTeacherIdentity implements CurrentUser {
    @Override
    public long requireId() {
        return 2L;
    }
}
