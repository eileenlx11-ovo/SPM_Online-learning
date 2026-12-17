package cn.spm.learning.platform;

import cn.spm.learning.common.ApiResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

public class PlatformException extends RuntimeException {
    private final HttpStatus status;

    private PlatformException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    static PlatformException invalid(String message) {
        return new PlatformException(HttpStatus.BAD_REQUEST, message);
    }

    static PlatformException conflict(String message) {
        return new PlatformException(HttpStatus.CONFLICT, message);
    }

    @Order(0)
    @RestControllerAdvice
    static class Handler {
        @ExceptionHandler(PlatformException.class)
        ResponseEntity<ApiResponse<Void>> handle(PlatformException error) {
            String code = error.status == HttpStatus.CONFLICT ? "CONFLICT" : "INVALID_ARGUMENT";
            return ResponseEntity.status(error.status).body(ApiResponse.error(code, error.getMessage()));
        }
    }
}
