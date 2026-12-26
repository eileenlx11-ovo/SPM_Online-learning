package cn.spm.learning.attempts;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

@Repository
class AttemptRepository {
    private final JdbcClient db;
    AttemptRepository(JdbcClient db) { this.db = db; }

    record Quiz(long id, long courseId, String title, String requirements, String status,
                int maxAttempts, String courseStatus, Instant publishedAt) {}
    record Attempt(long id, long quizId, long studentId, int attemptNo, String status, Instant submittedAt, long revision) {}
    record Item(long questionId, String type, String content, String optionsJson, String correctAnswer,
                BigDecimal points, String answerText, BigDecimal score) {}
    record Wrong(long questionId, long attemptId, long quizId, long courseId, String quizTitle, String type,
                 String content, String optionsJson, String correctAnswer, BigDecimal points,
                 String answerText, int practiceCount, Instant lastPracticedAt) {}

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    Quiz quiz(long id) {
        if (id <= 0) throw AttemptException.invalid("测验编号必须为正整数");
        return db.sql("""
                SELECT q.*, c.status AS course_status FROM quizzes q JOIN courses c ON c.id = q.course_id
                WHERE q.id = ?
                """).param(id).query((rs, row) -> new Quiz(rs.getLong("id"), rs.getLong("course_id"),
                rs.getString("title"), rs.getString("requirements"), rs.getString("status"),
                rs.getInt("max_attempts"), rs.getString("course_status"), instant(rs, "published_at")))
                .optional().orElseThrow(AttemptException::missing);
    }

    // 首次创建时还没有答卷可锁，按测验串行核对次数。
    void lockQuiz(long id) {
        db.sql("SELECT id FROM quizzes WHERE id = ? FOR UPDATE").param(id).query(Long.class).single();
    }

    // 同一份答卷的暂存、交卷和简答批改串行执行，避免读到旧的答卷状态。
    void lockAttempt(long id) {
        db.sql("SELECT id FROM attempts WHERE id = ? FOR UPDATE").param(id).query(Long.class).single();
    }

    List<AttemptModels.Course> courses(long studentId) {
        return db.sql("""
                SELECT c.id, c.title, c.status FROM courses c JOIN course_members cm ON cm.course_id = c.id
                WHERE cm.user_id = ? ORDER BY c.id
                """).param(studentId).query(AttemptModels.Course.class).list();
    }

    List<AttemptModels.QuizSummary> summaries(long courseId, long studentId) {
        return db.sql("""
                SELECT q.id, q.title, q.requirements, q.max_attempts, q.published_at,
                       EXISTS (SELECT 1 FROM grade_publications p WHERE p.quiz_id = q.id) AS grades_published,
                       (SELECT COUNT(*) FROM attempts a WHERE a.quiz_id = q.id AND a.student_id = :student
                            AND a.status <> 'DRAFT') AS used_attempts,
                       latest.id AS current_attempt_id, COALESCE(latest.status, 'NOT_STARTED') AS attempt_status,
                       (SELECT COALESCE(SUM(qq.points), 0) FROM quiz_questions qq WHERE qq.quiz_id = q.id) AS total_points,
                       (SELECT COUNT(*) FROM quiz_questions qq WHERE qq.quiz_id = q.id) AS question_count
                FROM quizzes q LEFT JOIN attempts latest ON latest.quiz_id = q.id AND latest.student_id = :student
                    AND latest.attempt_no = (SELECT MAX(a.attempt_no) FROM attempts a
                        WHERE a.quiz_id = q.id AND a.student_id = :student)
                WHERE q.course_id = :course AND q.status = 'PUBLISHED'
                ORDER BY q.published_at DESC, q.id DESC
                """).param("course", courseId).param("student", studentId)
                .query((rs, row) -> new AttemptModels.QuizSummary(rs.getLong("id"), rs.getString("title"),
                        rs.getString("requirements"), rs.getInt("max_attempts"), rs.getInt("used_attempts"),
                        rs.getObject("current_attempt_id", Long.class), rs.getString("attempt_status"),
                        rs.getBigDecimal("total_points"), rs.getInt("question_count"), instant(rs, "published_at"),
                        rs.getBoolean("grades_published")))
                .list();
    }

    private Attempt mapAttempt(ResultSet rs, int row) throws SQLException {
        return new Attempt(rs.getLong("id"), rs.getLong("quiz_id"), rs.getLong("student_id"),
                rs.getInt("attempt_no"), rs.getString("status"), instant(rs, "submitted_at"), rs.getLong("draft_revision"));
    }

    List<Attempt> attempts(long quizId, long studentId) {
        return db.sql("SELECT * FROM attempts WHERE quiz_id = ? AND student_id = ? ORDER BY attempt_no DESC")
                .params(quizId, studentId).query(this::mapAttempt).list();
    }

    Attempt attempt(long id) {
        if (id <= 0) throw AttemptException.invalid("答卷编号必须为正整数");
        return db.sql("SELECT * FROM attempts WHERE id = ?").param(id).query(this::mapAttempt)
                .optional().orElseThrow(AttemptException::missing);
    }

    List<Attempt> submitted(long quizId) {
        return db.sql("SELECT * FROM attempts WHERE quiz_id = ? AND status <> 'DRAFT' ORDER BY submitted_at, id")
                .param(quizId).query(this::mapAttempt).list();
    }

    List<Item> items(long quizId, Long attemptId) {
        return db.sql("""
                SELECT q.question_id, q.type, q.content, q.options_json, q.correct_answer, q.points,
                       a.answer_text, a.score
                FROM quiz_questions q LEFT JOIN answers a ON a.quiz_id = q.quiz_id
                    AND a.question_id = q.question_id AND a.attempt_id = :attemptId
                WHERE q.quiz_id = :quizId ORDER BY q.position_no
                """).param("quizId", quizId).param("attemptId", attemptId, Types.BIGINT)
                .query((rs, row) -> new Item(rs.getLong("question_id"), rs.getString("type"),
                        rs.getString("content"), rs.getString("options_json"), rs.getString("correct_answer"),
                        rs.getBigDecimal("points"), rs.getString("answer_text"), rs.getBigDecimal("score"))).list();
    }

    long create(long quizId, long studentId, int attemptNo) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO attempts (quiz_id, student_id, attempt_no, status) VALUES (?, ?, ?, 'DRAFT')")
                .params(quizId, studentId, attemptNo).update(key, "id");
        long id = key.getKey().longValue();
        db.sql("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, points)
                SELECT ?, quiz_id, question_id, points FROM quiz_questions WHERE quiz_id = ?
                """).params(id, quizId).update();
        return id;
    }

    void advanceRevision(long id) {
        db.sql("UPDATE attempts SET draft_revision = draft_revision + 1 WHERE id = ?").param(id).update();
    }

    void saveAnswer(long id, long questionId, String text) {
        db.sql("UPDATE answers SET answer_text = :answer WHERE attempt_id = :id AND question_id = :questionId")
                .param("answer", text, Types.LONGVARCHAR).param("id", id).param("questionId", questionId).update();
    }

    void score(long id, long questionId, BigDecimal score, String feedback) {
        db.sql("UPDATE answers SET score = :score, feedback = :feedback WHERE attempt_id = :id AND question_id = :questionId")
                .param("score", score, Types.DECIMAL).param("feedback", feedback, Types.LONGVARCHAR)
                .param("id", id).param("questionId", questionId).update();
    }

    void submit(long id, boolean graded) {
        db.sql("""
                UPDATE attempts SET status = ?, submitted_at = CURRENT_TIMESTAMP(3),
                    graded_at = CASE WHEN ? THEN CURRENT_TIMESTAMP(3) ELSE NULL END WHERE id = ?
                """).params(graded ? "GRADED" : "SUBMITTED", graded, id).update();
    }

    void finishGrading(long id, boolean graded) {
        db.sql("""
                UPDATE attempts SET status = ?,
                    graded_at = CASE WHEN ? THEN CURRENT_TIMESTAMP(3) ELSE NULL END WHERE id = ?
                """).params(graded ? "GRADED" : "SUBMITTED", graded, id).update();
    }

    boolean published(long quizId) {
        return db.sql("SELECT COUNT(*) FROM grade_publications WHERE quiz_id = ?")
                .param(quizId).query(Long.class).single() > 0;
    }

    List<Wrong> wrongCandidates(long studentId) {
        // 每题取最近一份已发布且已批完的错误答卷，同一题在多次测验中只收录一次。
        return db.sql("""
                SELECT q.question_id, a.id AS attempt_id, a.quiz_id, z.course_id, z.title AS quiz_title,
                       q.type, q.content, q.options_json, q.correct_answer, q.points, s.answer_text,
                       0 AS practice_count, NULL AS last_practiced_at
                FROM attempts a JOIN grade_publications p ON p.quiz_id = a.quiz_id
                JOIN quizzes z ON z.id = a.quiz_id
                JOIN course_members cm ON cm.course_id = z.course_id AND cm.user_id = a.student_id
                JOIN answers s ON s.attempt_id = a.id
                JOIN quiz_questions q ON q.quiz_id = a.quiz_id AND q.question_id = s.question_id
                WHERE a.student_id = ? AND a.status = 'GRADED' AND a.graded_at <= p.published_at AND z.status = 'PUBLISHED'
                    AND q.type IN ('SINGLE','TRUE_FALSE')
                    AND s.score < q.points
                    AND NOT EXISTS (SELECT 1 FROM quiz_questions qq LEFT JOIN answers aa
                        ON aa.attempt_id = a.id AND aa.question_id = qq.question_id
                        WHERE qq.quiz_id = a.quiz_id AND aa.score IS NULL)
                ORDER BY a.submitted_at DESC, a.id DESC, q.position_no
                """).param(studentId).query(this::mapWrong).list();
    }

    private Wrong mapWrong(ResultSet rs, int row) throws SQLException {
        return new Wrong(rs.getLong("question_id"), rs.getLong("attempt_id"), rs.getLong("quiz_id"),
                rs.getLong("course_id"), rs.getString("quiz_title"), rs.getString("type"), rs.getString("content"),
                rs.getString("options_json"), rs.getString("correct_answer"), rs.getBigDecimal("points"),
                rs.getString("answer_text"), rs.getInt("practice_count"), instant(rs, "last_practiced_at"));
    }

    void collect(long studentId, long questionId, long attemptId) {
        db.sql("""
                INSERT INTO wrong_questions (student_id, question_id, attempt_id) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE attempt_id = ?
                """).params(studentId, questionId, attemptId, attemptId).update();
    }

    void lockStudentWrongBook(long studentId) {
        db.sql("SELECT id FROM attempts WHERE student_id = ? AND status = 'GRADED' ORDER BY id FOR UPDATE")
                .param(studentId).query(Long.class).list();
    }

    List<Wrong> wrongBook(long studentId) {
        return db.sql("""
                SELECT w.question_id, w.attempt_id, a.quiz_id, z.course_id, z.title AS quiz_title,
                       q.type, q.content, q.options_json, q.correct_answer, q.points,
                       s.answer_text, w.practice_count, w.last_practiced_at
                FROM wrong_questions w JOIN attempts a ON a.id = w.attempt_id
                JOIN quizzes z ON z.id = a.quiz_id JOIN grade_publications p ON p.quiz_id = a.quiz_id
                JOIN course_members cm ON cm.course_id = z.course_id AND cm.user_id = w.student_id
                JOIN answers s ON s.attempt_id = w.attempt_id AND s.question_id = w.question_id
                JOIN quiz_questions q ON q.quiz_id = a.quiz_id AND q.question_id = w.question_id
                WHERE w.student_id = ? AND a.student_id = w.student_id AND a.status = 'GRADED' AND a.graded_at <= p.published_at AND z.status = 'PUBLISHED'
                    AND q.type IN ('SINGLE','TRUE_FALSE')
                    AND s.score < q.points
                    AND NOT EXISTS (SELECT 1 FROM quiz_questions qq LEFT JOIN answers aa
                        ON aa.attempt_id = a.id AND aa.question_id = qq.question_id
                        WHERE qq.quiz_id = a.quiz_id AND aa.score IS NULL)
                ORDER BY a.submitted_at DESC, a.id DESC, q.position_no
                """).param(studentId).query(this::mapWrong).list();
    }

    void practiced(long studentId, long questionId) {
        db.sql("""
                UPDATE wrong_questions SET practice_count = practice_count + 1,
                    last_practiced_at = CURRENT_TIMESTAMP(3) WHERE student_id = ? AND question_id = ?
                """).params(studentId, questionId).update();
    }
}
