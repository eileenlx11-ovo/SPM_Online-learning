package cn.spm.learning.quizzes;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 测验 quizzes 与试卷快照 quiz_questions 的读写。 */
@Repository
class QuizRepository {
    private final JdbcClient db;
    private final JdbcTemplate jdbc;

    QuizRepository(JdbcClient db, JdbcTemplate jdbc) {
        this.db = db;
        this.jdbc = jdbc;
    }

    record Row(
            long id,
            long courseId,
            Long chapterId,
            long teacherId,
            String title,
            String requirements,
            String status,
            int maxAttempts,
            Instant publishedAt,
            long revision,
            BigDecimal totalPoints,
            int questionCount) {
    }

    record QuestionRow(
            long questionId,
            int positionNo,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            String optionsJson,
            String correctAnswer,
            BigDecimal points) {
    }

    private static final String SELECT_QUIZ = """
            SELECT id, course_id, chapter_id, teacher_id, title, requirements, status,
                   max_attempts, published_at, revision,
                   (SELECT COALESCE(SUM(points),0) FROM quiz_questions WHERE quiz_id=q.id) AS total_points,
                   (SELECT COUNT(*) FROM quiz_questions WHERE quiz_id=q.id) AS question_count
            FROM quizzes q
            """;

    Optional<Row> findById(long quizId) {
        return db.sql(SELECT_QUIZ + " WHERE id=?").param(quizId).query(this::map).optional();
    }

    List<Row> findByCourse(long courseId) {
        return db.sql(SELECT_QUIZ + " WHERE course_id=? ORDER BY id DESC")
                .param(courseId).query(this::map).list();
    }

    long insert(long courseId, Long chapterId, long teacherId, String title,
                String requirements, int maxAttempts) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO quizzes
                        (course_id, chapter_id, teacher_id, title, requirements, status, max_attempts)
                    VALUES (?, ?, ?, ?, ?, 'DRAFT', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, courseId);
            if (chapterId == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, chapterId);
            }
            ps.setLong(3, teacherId);
            ps.setString(4, title);
            ps.setString(5, requirements);
            ps.setInt(6, maxAttempts);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("测验插入后没有返回主键");
        }
        return key.longValue();
    }

    /** 组卷时复制题干、选项、答案、难度和知识点，发布后判分只读这张快照。 */
    void insertQuestion(long quizId, long questionId, long courseId, int positionNo, BigDecimal points,
                        String type, String knowledgePoint, String difficulty, String content,
                        String optionsJson, String correctAnswer) {
        db.sql("""
                INSERT INTO quiz_questions
                    (quiz_id, question_id, course_id, position_no, points, type,
                     knowledge_point, difficulty, content, options_json, correct_answer)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(quizId, questionId, courseId, positionNo, points, type,
                        knowledgePoint, difficulty, content, optionsJson, correctAnswer)
                .update();
    }

    void replaceDraft(long id, long revision, Long chapterId, String title, String requirements, int maxAttempts) {
        int updated = db.sql("""
                UPDATE quizzes SET title=?, requirements=?, chapter_id=?, max_attempts=?, revision=revision+1
                WHERE id=? AND status='DRAFT' AND revision=?
                """).params(title,requirements,chapterId,maxAttempts,id,revision).update();
        if (updated == 0) throw QuizException.conflict("草稿已修改或已发布，请刷新后重新查看");
        db.sql("DELETE FROM quiz_questions WHERE quiz_id=?").param(id).update();
    }

    List<QuestionRow> findQuestions(long quizId) {
        return db.sql("""
                SELECT question_id, position_no, type, knowledge_point, difficulty,
                       content, options_json, correct_answer, points
                FROM quiz_questions WHERE quiz_id = ? ORDER BY position_no
                """).params(quizId).query((rs, rowNum) -> new QuestionRow(
                        rs.getLong("question_id"),
                        rs.getInt("position_no"),
                        rs.getString("type"),
                        rs.getString("knowledge_point"),
                        rs.getString("difficulty"),
                        rs.getString("content"),
                        rs.getString("options_json"),
                        rs.getString("correct_answer"),
                        rs.getBigDecimal("points"))).list();
    }

    /** 只有草稿可以发布，重复发布返回 0。 */
    int publish(long quizId, long revision, Instant now) {
        return db.sql("""
                UPDATE quizzes SET status = 'PUBLISHED', published_at = ?
                WHERE id = ? AND status = 'DRAFT' AND revision = ?
                """).params(Timestamp.from(now), quizId, revision).update();
    }

    private Row map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        long chapter = rs.getLong("chapter_id");
        boolean chapterNull = rs.wasNull();
        OffsetDateTime published = rs.getObject("published_at", OffsetDateTime.class);
        return new Row(
                rs.getLong("id"),
                rs.getLong("course_id"),
                chapterNull ? null : chapter,
                rs.getLong("teacher_id"),
                rs.getString("title"),
                rs.getString("requirements"),
                rs.getString("status"),
                rs.getInt("max_attempts"),
                published == null ? null : published.toInstant(),
                rs.getLong("revision"),
                rs.getBigDecimal("total_points"),
                rs.getInt("question_count"));
    }
}
