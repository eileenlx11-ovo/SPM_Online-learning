package cn.spm.learning.announcements;

import cn.spm.learning.common.ApiResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 公告业务错误统一映射为 ApiResponse，正常和失败响应保持同一结构。 */
class AnnouncementException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    private AnnouncementException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static AnnouncementException invalid(String message) {
        return new AnnouncementException(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", message);
    }

    static AnnouncementException forbidden(String message) {
        return new AnnouncementException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    static AnnouncementException notFound(String message) {
        return new AnnouncementException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    static AnnouncementException conflict(String message) {
        return new AnnouncementException(HttpStatus.CONFLICT, "CONFLICT", message);
    }

    @Order(0)
    @RestControllerAdvice
    static class Handler {
        @ExceptionHandler(AnnouncementException.class)
        ResponseEntity<ApiResponse<Void>> handle(AnnouncementException error) {
            return ResponseEntity.status(error.status).body(ApiResponse.error(error.code, error.getMessage()));
        }
    }
}
