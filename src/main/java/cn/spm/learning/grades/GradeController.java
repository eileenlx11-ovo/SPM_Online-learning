package cn.spm.learning.grades;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import static cn.spm.learning.grades.GradeService.*;

@RestController
@RequestMapping("/api/v1")
class GradeController {
    private final GradeService service;
    GradeController(GradeService service) { this.service = service; }

    @GetMapping("/grades/context")
    ApiResponse<?> context() { return ApiResponse.ok(service.context()); }

    @GetMapping("/me/grades")
    ApiResponse<?> history() { return ApiResponse.ok(service.mine(null)); }

    @GetMapping("/me/grades/{attemptId}")
    ApiResponse<?> get(@PathVariable long attemptId) {
        return ApiResponse.ok(service.mineById(positive(attemptId)));
    }

    @GetMapping("/me/grades/{attemptId}/mistakes")
    ApiResponse<?> mistakes(@PathVariable long attemptId) {
        return ApiResponse.ok(service.mistakes(positive(attemptId)));
    }

    @GetMapping("/courses/{courseId}/learning")
    ApiResponse<?> learning(@PathVariable long courseId) {
        return ApiResponse.ok(service.learning(positive(courseId)));
    }

    @GetMapping("/quizzes/{quizId}/grades")
    ApiResponse<?> report(@PathVariable long quizId) {
        return ApiResponse.ok(service.report(positive(quizId)));
    }

    @PostMapping("/quizzes/{quizId}/grades/publish")
    ApiResponse<?> publish(@PathVariable long quizId,
                           @RequestHeader(value="X-CSRF-Token", required=false) String token) {
        return ApiResponse.ok(service.publish(positive(quizId),token));
    }

    @GetMapping("/quizzes/{quizId}/grades.csv")
    ResponseEntity<byte[]> csv(@PathVariable long quizId) {
        return ResponseEntity.ok().header("Content-Type","text/csv;charset=UTF-8")
                .header("Cache-Control","no-store")
                .header("Content-Disposition","attachment; filename=grades-" + quizId + ".csv")
                .body(service.csv(positive(quizId)).getBytes(StandardCharsets.UTF_8));
    }

    private long positive(long id) {
        if (id<=0) throw new Failure(400,"编号应为正整数");
        return id;
    }

    @ExceptionHandler(Failure.class)
    ResponseEntity<?> error(Failure failure) {
        String code = switch (failure.status) {
            case 400 -> "INVALID_ARGUMENT";
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            default -> "CONFLICT";
        };
        return ResponseEntity.status(failure.status).body(ApiResponse.error(code,failure.getMessage()));
    }
}
