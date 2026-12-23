package cn.spm.learning.quizzes;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 题库表 questions 的读写。 */
@Repository
class QuestionRepository {
    private final JdbcClient db;
    private final JdbcTemplate jdbc;

    QuestionRepository(JdbcClient db, JdbcTemplate jdbc) {
        this.db = db;
        this.jdbc = jdbc;
    }

    record Row(
            long id,
            long courseId,
            Long chapterId,
            long teacherId,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            String optionsJson,
            String correctAnswer) {
    }

    List<Row> find(long courseId, Long chapterId, String type, String knowledgePoint, String difficulty) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, course_id, chapter_id, teacher_id, type, knowledge_point,
                       difficulty, content, options_json, correct_answer
                FROM questions WHERE course_id = :courseId
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("courseId", courseId);
        if (chapterId != null) {
            sql.append(" AND chapter_id = :chapterId");
            params.put("chapterId", chapterId);
        }
        if (type != null) {
            sql.append(" AND type = :type");
            params.put("type", type);
        }
        if (knowledgePoint != null) {
            sql.append(" AND knowledge_point = :knowledgePoint");
            params.put("knowledgePoint", knowledgePoint);
        }
        if (difficulty != null) {
            sql.append(" AND difficulty = :difficulty");
            params.put("difficulty", difficulty);
        }
        sql.append(" ORDER BY id");
        return db.sql(sql.toString()).params(params).query(this::map).list();
    }

    Optional<Row> findById(long questionId) {
        return db.sql("""
                SELECT id, course_id, chapter_id, teacher_id, type, knowledge_point,
                       difficulty, content, options_json, correct_answer
                FROM questions WHERE id = ?
                """).params(questionId).query(this::map).optional();
    }

    long insert(long courseId, Long chapterId, long teacherId, String type, String knowledgePoint,
                String difficulty, String content, String optionsJson, String correctAnswer) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO questions
                        (course_id, chapter_id, teacher_id, type, knowledge_point,
                         difficulty, content, options_json, correct_answer)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, courseId);
            if (chapterId == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, chapterId);
            }
            ps.setLong(3, teacherId);
            ps.setString(4, type);
            ps.setString(5, knowledgePoint);
            ps.setString(6, difficulty);
            ps.setString(7, content);
            ps.setString(8, optionsJson);
            ps.setString(9, correctAnswer);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("题目插入后没有返回主键");
        }
        return key.longValue();
    }

    void update(long questionId, Long chapterId, String type, String knowledgePoint, String difficulty,
                String content, String optionsJson, String correctAnswer) {
        db.sql("""
                UPDATE questions
                SET chapter_id = ?, type = ?, knowledge_point = ?, difficulty = ?,
                    content = ?, options_json = ?, correct_answer = ?
                WHERE id = ?
                """)
                .params(chapterId, type, knowledgePoint, difficulty, content, optionsJson, correctAnswer, questionId)
                .update();
    }

    boolean chapterInCourse(long chapterId, long courseId) {
        return db.sql("SELECT COUNT(*) FROM chapters WHERE id = ? AND course_id = ?")
                .params(chapterId, courseId).query(Long.class).single() > 0;
    }

    private Row map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        long chapter = rs.getLong("chapter_id");
        boolean chapterNull = rs.wasNull();
        return new Row(
                rs.getLong("id"),
                rs.getLong("course_id"),
                chapterNull ? null : chapter,
                rs.getLong("teacher_id"),
                rs.getString("type"),
                rs.getString("knowledge_point"),
                rs.getString("difficulty"),
                rs.getString("content"),
                rs.getString("options_json"),
                rs.getString("correct_answer"));
    }
}
