package cn.spm.learning.attempts;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
class AttemptController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    AttemptController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Attempt(long id, long quizId, String status, int attemptNo) {}

    @GetMapping("/api/v1/me/attempts/{attemptId}")
    ApiResponse<Attempt> get(@PathVariable long attemptId) {
        var result = db.sql("""
                SELECT id, quiz_id, status, attempt_no FROM attempts
                WHERE id = ? AND student_id = ?
                """)
                .params(attemptId, currentUser.requireId())
                .query(Attempt.class)
                .single();
        return ApiResponse.ok(result);
    }
}
