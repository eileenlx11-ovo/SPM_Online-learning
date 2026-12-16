package cn.spm.learning.quizzes;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
class QuizController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    QuizController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Quiz(long id, String title, String requirements, int maxAttempts) {}

    @GetMapping("/api/v1/quizzes/{quizId}")
    ApiResponse<Quiz> get(@PathVariable long quizId) {
        var result = db.sql("""
                SELECT q.id, q.title, q.requirements, q.max_attempts
                FROM quizzes q JOIN course_members cm ON cm.course_id = q.course_id
                WHERE q.id = ? AND q.status = 'PUBLISHED' AND cm.user_id = ?
                """)
                .params(quizId, currentUser.requireId())
                .query(Quiz.class)
                .single();
        return ApiResponse.ok(result);
    }
}
