package cn.spm.learning.assignments;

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
class AssignmentController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    AssignmentController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Assignment(long id, String title, String description, BigDecimal maxScore, Instant dueAt) {}

    @GetMapping("/api/v1/assignments/{assignmentId}")
    ApiResponse<Assignment> get(@PathVariable long assignmentId) {
        var result = db.sql("""
                SELECT a.id, a.title, a.description, a.max_score, a.due_at
                FROM assignments a JOIN course_members cm ON cm.course_id = a.course_id
                WHERE a.id = ? AND a.status = 'PUBLISHED' AND cm.user_id = ?
                """)
                .params(assignmentId, currentUser.requireId())
                .query((rs, row) -> new Assignment(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getBigDecimal("max_score"),
                        rs.getObject("due_at", OffsetDateTime.class).toInstant()))
                .single();
        return ApiResponse.ok(result);
    }
}
