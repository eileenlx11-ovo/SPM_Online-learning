package cn.spm.learning.quizzes;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 批改页面读取答卷 answers 并保存简答得分。 */
@Repository
class GradingRepository {
    private final JdbcClient db;

    GradingRepository(JdbcClient db) {
        this.db = db;
    }

    record AttemptRow(
            long id,
            long quizId,
            long courseId,
            long studentId,
            String studentName,
            String status,
            Instant submittedAt,
            Instant gradedAt,
            String quizTitle) {
    }

    record SummaryRow(
            long id,
            long studentId,
            String studentName,
            String status,
            Instant submittedAt,
            BigDecimal totalScore,
            long pendingCount) {
    }

    record AnswerRow(
            long questionId,
            String type,
            String content,
            String answerText,
            BigDecimal points,
            BigDecimal score,
            String feedback,
            String correctAnswer) {
    }

    Optional<AttemptRow> findAttempt(long attemptId) {
        return db.sql("""
                SELECT a.id, a.quiz_id, q.course_id, a.student_id, u.display_name AS student_name,
                       a.status, a.submitted_at, a.graded_at, q.title AS quiz_title
                FROM attempts a
                JOIN quizzes q ON q.id = a.quiz_id
                JOIN users u ON u.id = a.student_id
                WHERE a.id = ?
                """).params(attemptId).query((rs, rowNum) -> new AttemptRow(
                        rs.getLong("id"),
                        rs.getLong("quiz_id"),
                        rs.getLong("course_id"),
                        rs.getLong("student_id"),
                        rs.getString("student_name"),
                        rs.getString("status"),
                        toInstant(rs.getObject("submitted_at", OffsetDateTime.class)),
                        toInstant(rs.getObject("graded_at", OffsetDateTime.class)),
                        rs.getString("quiz_title"))).optional();
    }

    List<SummaryRow> findSummaries(long quizId) {
        return db.sql("""
                SELECT a.id, a.student_id, u.display_name AS student_name, a.status, a.submitted_at,
                       (SELECT COALESCE(SUM(score), 0) FROM answers WHERE attempt_id = a.id) AS total_score,
                       (SELECT COUNT(*) FROM answers WHERE attempt_id = a.id AND score IS NULL) AS pending_count
                FROM attempts a JOIN users u ON u.id = a.student_id
                WHERE a.quiz_id = ?
                ORDER BY a.submitted_at, a.id
                """).params(quizId).query((rs, rowNum) -> new SummaryRow(
                        rs.getLong("id"),
                        rs.getLong("student_id"),
                        rs.getString("student_name"),
                        rs.getString("status"),
                        toInstant(rs.getObject("submitted_at", OffsetDateTime.class)),
                        rs.getBigDecimal("total_score"),
                        rs.getLong("pending_count"))).list();
    }

    Optional<AnswerRow> findAnswer(long attemptId, long questionId) {
        return db.sql("""
                SELECT ans.question_id, qq.type, qq.content, ans.answer_text,
                       ans.points, ans.score, ans.feedback, qq.correct_answer
                FROM answers ans
                JOIN quiz_questions qq ON qq.quiz_id = ans.quiz_id AND qq.question_id = ans.question_id
                WHERE ans.attempt_id = ? AND ans.question_id = ?
                """).params(attemptId, questionId).query(this::mapAnswer).optional();
    }

    List<AnswerRow> findAnswers(long attemptId) {
        return db.sql("""
                SELECT ans.question_id, qq.type, qq.content, ans.answer_text,
                       ans.points, ans.score, ans.feedback, qq.correct_answer
                FROM answers ans
                JOIN quiz_questions qq ON qq.quiz_id = ans.quiz_id AND qq.question_id = ans.question_id
                WHERE ans.attempt_id = ?
                ORDER BY qq.position_no
                """).params(attemptId).query(this::mapAnswer).list();
    }

    void updateGrade(long attemptId, long questionId, BigDecimal score, String feedback) {
        db.sql("UPDATE answers SET score = ?, feedback = ? WHERE attempt_id = ? AND question_id = ?")
                .params(score, feedback, attemptId, questionId).update();
    }

    long countUngraded(long attemptId) {
        return db.sql("SELECT COUNT(*) FROM answers WHERE attempt_id = ? AND score IS NULL")
                .params(attemptId).query(Long.class).single();
    }

    int markGraded(long attemptId, Instant now) {
        return db.sql("""
                UPDATE attempts SET status = 'GRADED', graded_at = ?
                WHERE id = ? AND status = 'SUBMITTED'
                """).params(Timestamp.from(now), attemptId).update();
    }

    private AnswerRow mapAnswer(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new AnswerRow(
                rs.getLong("question_id"),
                rs.getString("type"),
                rs.getString("content"),
                rs.getString("answer_text"),
                rs.getBigDecimal("points"),
                rs.getBigDecimal("score"),
                rs.getString("feedback"),
                rs.getString("correct_answer"));
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
