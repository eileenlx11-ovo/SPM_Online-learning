package cn.spm.learning.quizzes;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 题库接口，仅课程教师可访问。 */
@RestController
class QuestionController {
    private final QuestionService service;

    QuestionController(QuestionService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/courses/{courseId}/questions")
    ApiResponse<List<QuestionView>> list(
            @PathVariable long courseId,
            @RequestParam(required = false) Long chapterId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String knowledgePoint,
            @RequestParam(required = false) String difficulty) {
        return ApiResponse.ok(service.list(courseId, chapterId, type, knowledgePoint, difficulty));
    }

    @PostMapping("/api/v1/courses/{courseId}/questions")
    ResponseEntity<ApiResponse<QuestionView>> create(
            @PathVariable long courseId, @RequestBody QuestionRequest request,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(service.create(courseId, request, token)));
    }

    @PatchMapping("/api/v1/questions/{questionId}")
    ApiResponse<QuestionView> update(
            @PathVariable long questionId, @RequestBody QuestionPatch patch,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.update(questionId, patch, token));
    }
}
