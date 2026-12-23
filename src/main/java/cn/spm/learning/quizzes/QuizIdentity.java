package cn.spm.learning.quizzes;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 当前身份、CSRF 与课程权限入口。
 * 身份和会话校验统一委托给 B 提供的 CurrentUser。
 */
@Component
class QuizIdentity {
    private final CurrentUser currentUser;
    private final JdbcClient db;

    QuizIdentity(CurrentUser currentUser, JdbcClient db) {
        this.currentUser = currentUser;
        this.db = db;
    }

    long requireId() {
        return currentUser.requireId();
    }

    /** 写操作在确认身份后校验 CSRF 令牌。 */
    void requireCsrf(String token) {
        currentUser.requireCsrf(token);
    }

    /** 教师必须是该课程成员，学生和管理员不能调用教师接口。 */
    long requireTeacher(long courseId) {
        long userId = requireId();
        String role = role(userId);
        if (!"TEACHER".equals(role)) {
            throw QuizException.forbidden("只有教师可以执行该操作");
        }
        requireMember(courseId, userId);
        return userId;
    }

    /** 课程成员才能查看该课程的测验。 */
    long requireMember(long courseId) {
        long userId = requireId();
        requireMember(courseId, userId);
        return userId;
    }

    private void requireMember(long courseId, long userId) {
        boolean member = db.sql("SELECT COUNT(*) FROM course_members WHERE course_id = ? AND user_id = ?")
                .params(courseId, userId).query(Long.class).single() > 0;
        // 非成员按不存在处理，避免暴露其他课程的对象是否存在
        if (!member) {
            throw QuizException.notFound("课程不存在或你不是该课程的成员");
        }
    }

    String role(long userId) {
        return db.sql("SELECT role FROM users WHERE id = ?")
                .params(userId).query(String.class).optional()
                .orElseThrow(QuizException::unauthenticated);
    }
}
