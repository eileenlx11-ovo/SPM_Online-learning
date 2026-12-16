package cn.spm.learning.grades;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;

@Profile("local")
@RestController
class GradeController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    GradeController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Grade(long attemptId, long quizId, BigDecimal totalScore, Instant publishedAt) {}

    @GetMapping("/api/v1/me/grades/{attemptId}")
    ApiResponse<Grade> get(@PathVariable long attemptId) {
        var result = db.sql("""
                SELECT a.id AS attempt_id, a.quiz_id, SUM(s.score) AS total_score, p.published_at
                FROM attempts a JOIN grade_publications p ON p.quiz_id = a.quiz_id
                JOIN answers s ON s.attempt_id = a.id
                WHERE a.id = ? AND a.student_id = ? AND a.status = 'GRADED'
                GROUP BY a.id, a.quiz_id, p.published_at
                HAVING COUNT(s.score) = (SELECT COUNT(*) FROM quiz_questions qq WHERE qq.quiz_id = a.quiz_id)
                """)
                .params(attemptId, currentUser.requireId())
                .query((rs, row) -> new Grade(
                        rs.getLong("attempt_id"),
                        rs.getLong("quiz_id"),
                        rs.getBigDecimal("total_score"),
                        rs.getObject("published_at", OffsetDateTime.class).toInstant()))
                .single();
        return ApiResponse.ok(result);
    }
}
