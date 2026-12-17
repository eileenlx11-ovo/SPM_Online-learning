package cn.spm.learning.platform;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** E、G 在保存事务中调用，课程锁一直持有到提交，避免归档与提交交错。 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class SubmissionGuard {
    private final JdbcClient db;
    private final CourseRepository courses;

    SubmissionGuard(JdbcClient db, CourseRepository courses) {
        this.db = db;
        this.courses = courses;
    }

    public void assignment(long assignmentId) {
        check("SELECT course_id FROM assignments WHERE id=?", assignmentId);
    }

    public void quiz(long quizId) {
        check("SELECT course_id FROM quizzes WHERE id=?", quizId);
    }

    public void attempt(long attemptId) {
        check("SELECT q.course_id FROM attempts a JOIN quizzes q ON q.id=a.quiz_id WHERE a.id=?", attemptId);
    }

    private void check(String sql, long id) {
        long courseId = db.sql(sql).param(id).query(Long.class).single();
        if (courses.lock(courseId).status() == Courses.Status.ARCHIVED) {
            throw PlatformException.conflict("课程已归档，不能再提交");
        }
    }
}
