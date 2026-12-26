package cn.spm.learning.quizzes;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 测验组卷、发布、学生查看题目和教师批改列表。 */
@RestController
class QuizController {
    private final QuizService quizzes;
    private final GradingService grading;

    QuizController(QuizService quizzes, GradingService grading) {
        this.quizzes = quizzes;
        this.grading = grading;
    }

    @GetMapping("/api/v1/courses/{courseId}/quizzes")
    ApiResponse<List<QuizView>> list(@PathVariable long courseId) {
        return ApiResponse.ok(quizzes.listForCourse(courseId));
    }

    @PostMapping("/api/v1/courses/{courseId}/quizzes")
    ResponseEntity<ApiResponse<QuizView>> create(
            @PathVariable long courseId, @RequestBody QuizCreateRequest request,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(quizzes.create(courseId, request, token)));
    }

    @PutMapping("/api/v1/quizzes/{quizId}")
    ApiResponse<QuizView> update(
            @PathVariable long quizId, @RequestBody QuizCreateRequest request,
            @RequestHeader("X-Draft-Revision") long revision,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(quizzes.update(quizId, revision, request, token));
    }

    @GetMapping("/api/v1/quizzes/{quizId}")
    ApiResponse<QuizView> get(@PathVariable long quizId) {
        return ApiResponse.ok(quizzes.get(quizId));
    }

    @PostMapping("/api/v1/quizzes/{quizId}/publish")
    ApiResponse<QuizView> publish(
            @PathVariable long quizId,
            @RequestHeader(value = "X-Draft-Revision", defaultValue = "0") long revision,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(quizzes.publish(quizId, revision, token));
    }

    /** 学生只看到题目和分值，响应不含 correctAnswer；教师草稿也可查看。 */
    @GetMapping("/api/v1/quizzes/{quizId}/questions")
    ApiResponse<List<QuizQuestionView>> questions(@PathVariable long quizId) {
        return ApiResponse.ok(quizzes.questions(quizId));
    }

    @GetMapping("/api/v1/quizzes/{quizId}/attempts")
    ApiResponse<List<AttemptSummary>> attempts(@PathVariable long quizId) {
        return ApiResponse.ok(grading.attempts(quizId));
    }

    @GetMapping("/api/v1/quizzes/{quizId}/attempts/{attemptId}")
    ApiResponse<AttemptDetail> attempt(@PathVariable long quizId, @PathVariable long attemptId) {
        return ApiResponse.ok(grading.detail(quizId, attemptId));
    }
}
