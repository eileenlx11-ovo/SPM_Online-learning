package cn.spm.learning.platform;

import cn.spm.learning.common.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class CourseAccess {
    private final JdbcClient db;

    CourseAccess(JdbcClient db) {
        this.db = db;
    }

    // 写操作在同一事务中先锁定课程，避免归档或调整名单时仍写入新内容。
    public String memberRole(long user, long course, boolean write) {
        String state = db.sql("SELECT status FROM courses WHERE id=?" + (write ? " FOR UPDATE" : ""))
                .param(course).query(String.class).single();
        String role = db.sql("""
                SELECT u.role FROM users u JOIN course_members m ON m.user_id=u.id
                WHERE u.id=? AND m.course_id=? AND u.status='ACTIVE' AND u.role IN ('STUDENT','TEACHER')
                """).params(user,course).query(String.class).optional()
                .orElseThrow(() -> ApiException.forbidden("只有本课程的师生可以访问该内容"));
        if (!state.equals("ACTIVE")) throw ApiException.conflict("课程已归档");
        return role;
    }
}
