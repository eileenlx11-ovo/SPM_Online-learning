package cn.spm.learning.attempts;

import cn.spm.learning.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static cn.spm.learning.attempts.AttemptModels.*;

/** 新业务入口。原 AttemptController.java 及本地只读查询保持原样。 */
@RestController
@RequestMapping("/api/v1")
class AttemptWorkflowController {
    private final AttemptService service;
    private final AttemptSecurity security;

    AttemptWorkflowController(AttemptService service, AttemptSecurity security) {
        this.service = service;
        this.security = security;
    }

    @ModelAttribute
    void protectWrites(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        security.check(request);
    }

    @GetMapping("/me/attempts/security")
    ApiResponse<Map<String, String>> security(HttpServletRequest request) {
        return ApiResponse.ok(Map.of("csrfToken", security.token(request)));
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
    ApiResponse<Receipt> save(@PathVariable long attemptId, @Valid @RequestBody SaveAnswers request) {
        return ApiResponse.ok(service.save(attemptId, request));
    }

    @PostMapping("/me/attempts/{attemptId}/submit")
    ApiResponse<Receipt> submit(@PathVariable long attemptId) { return ApiResponse.ok(service.submit(attemptId)); }

    @GetMapping("/me/wrong-questions")
    ApiResponse<List<WrongQuestion>> wrongQuestions() { return ApiResponse.ok(service.wrongQuestions()); }

    @PostMapping("/me/wrong-questions/{questionId}/practice")
    ApiResponse<PracticeResult> practice(@PathVariable long questionId, @Valid @RequestBody PracticeInput request) {
        return ApiResponse.ok(service.practice(questionId, request.answerText()));
    }
}
