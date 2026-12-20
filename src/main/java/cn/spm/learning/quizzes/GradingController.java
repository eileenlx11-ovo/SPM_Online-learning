package cn.spm.learning.quizzes;

import cn.spm.learning.common.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 教师批改简答，对应接口约定 PUT /attempts/{attemptId}/questions/{questionId}/grade。 */
@RestController
class GradingController {
    private final GradingService grading;

    GradingController(GradingService grading) {
        this.grading = grading;
    }

    @PutMapping("/api/v1/attempts/{attemptId}/questions/{questionId}/grade")
    ApiResponse<GradeResult> grade(
            @PathVariable long attemptId,
            @PathVariable long questionId,
            @RequestBody GradeRequest request,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(grading.grade(attemptId, questionId, request, token));
    }
}
