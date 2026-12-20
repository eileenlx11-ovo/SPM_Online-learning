package cn.spm.learning.quizzes;

import cn.spm.learning.common.ApiResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 只处理 quizzes 包内的业务异常，不影响其他模块的 ApiErrors。 */
@RestControllerAdvice(basePackages = "cn.spm.learning.quizzes")
@Order(Ordered.HIGHEST_PRECEDENCE)
class QuizExceptionHandler {
    @ExceptionHandler(QuizException.class)
    ResponseEntity<ApiResponse<Void>> handle(QuizException ex) {
        return ResponseEntity.status(ex.status())
                .body(ApiResponse.error(ex.code(), ex.getMessage()));
    }
}
