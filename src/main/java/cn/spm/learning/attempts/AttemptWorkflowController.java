package cn.spm.learning.attempts;

import cn.spm.learning.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

import static cn.spm.learning.attempts.AttemptModels.*;

/** 新业务入口。原 AttemptController.java 及本地只读查询保持原样。 */
@RestController
@RequestMapping("/api/v1")
class AttemptWorkflowController {
    private final AttemptService service;
    private final AttemptSecurity security;
    private final AttemptAccess access;

    AttemptWorkflowController(AttemptService service, AttemptSecurity security, AttemptAccess access) {
        this.service = service;
        this.security = security;
        this.access = access;
    }

    @ModelAttribute
    void protectWrites(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        security.check(request);
    }

    // 旧版演练页的 fetch 会跟随跳转，继续从 data.csrfToken 读取登录令牌。
    @GetMapping("/me/attempts/security")
    ResponseEntity<Void> security() {
        access.student();
        return ResponseEntity.status(302).location(URI.create("/api/v1/auth/session")).build();
    }

    @GetMapping("/me/attempts/courses")
    ApiResponse<List<Course>> courses() { return ApiResponse.ok(service.courses()); }

    @GetMapping("/me/courses/{courseId}/quizzes")
    ApiResponse<List<QuizSummary>> quizzes(@PathVariable long courseId) {
        return ApiResponse.ok(service.quizzes(courseId));
    }

    @GetMapping("/me/quizzes/{quizId}/requirements")
    ApiResponse<Requirements> requirements(@PathVariable long quizId) {
        return ApiResponse.ok(service.requirements(quizId));
    }

    @PostMapping("/quizzes/{quizId}/attempts")
    ApiResponse<Receipt> start(@PathVariable long quizId) { return ApiResponse.ok(service.start(quizId)); }

    @GetMapping("/me/attempts/{attemptId}/paper")
    ApiResponse<Detail> paper(@PathVariable long attemptId) { return ApiResponse.ok(service.detail(attemptId)); }

    @PutMapping("/me/attempts/{attemptId}/answers")
    ApiResponse<Receipt> save(@PathVariable long attemptId, @Valid @RequestBody SaveAnswers request,
                              @RequestHeader(name = "X-Draft-Revision", required = false) Long revision) {
        return ApiResponse.ok(service.save(attemptId, request, revision));
    }

    @PostMapping("/me/attempts/{attemptId}/submit")
    ApiResponse<Receipt> submit(@PathVariable long attemptId,
                                @RequestHeader(name = "X-Draft-Revision", required = false) Long revision) {
        return ApiResponse.ok(service.submit(attemptId, revision));
    }

    @GetMapping("/me/wrong-questions")
    ApiResponse<List<WrongQuestion>> wrongQuestions() { return ApiResponse.ok(service.wrongQuestions()); }

    @PostMapping("/me/wrong-questions/{questionId}/practice")
    ApiResponse<PracticeResult> practice(@PathVariable long questionId, @Valid @RequestBody PracticeInput request) {
        return ApiResponse.ok(service.practice(questionId, request.answerText()));
    }
}
