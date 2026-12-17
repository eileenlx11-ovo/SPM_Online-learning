package cn.spm.learning.attempts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(-10)
@RestControllerAdvice(basePackages = "cn.spm.learning.attempts")
class AttemptErrors {
    @ExceptionHandler(AttemptException.class)
    ResponseEntity<ApiResponse<Void>> business(AttemptException ex) {
        return ResponseEntity.status(ex.status).body(ApiResponse.error(ex.code, ex.getMessage()));
    }
}
