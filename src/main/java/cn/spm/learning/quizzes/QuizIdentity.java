package cn.spm.learning.quizzes;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 当前身份与课程权限入口。
 * CurrentUser 由 B 提供，正式会话合并前在 mysql 环境可能不存在，因此用 ObjectProvider 延迟取。
 */
@Component
class QuizIdentity {
    private final ObjectProvider<CurrentUser> currentUser;
    private final JdbcClient db;

    QuizIdentity(ObjectProvider<CurrentUser> currentUser, JdbcClient db) {
        this.currentUser = currentUser;
        this.db = db;
    }

    long requireId() {
        CurrentUser user = currentUser.getIfAvailable();
        if (user == null) {
            throw QuizException.unauthenticated();
        }
        return user.requireId();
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
        if (!member) {
            throw QuizException.forbidden("你不是该课程的成员");
        }
    }

    String role(long userId) {
        return db.sql("SELECT role FROM users WHERE id = ?")
                .params(userId).query(String.class).optional()
                .orElseThrow(QuizException::unauthenticated);
    }
}
