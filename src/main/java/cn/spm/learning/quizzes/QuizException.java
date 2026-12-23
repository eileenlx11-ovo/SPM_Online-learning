package cn.spm.learning.quizzes;

import org.springframework.http.HttpStatus;

/** F 模块的业务异常，统一由 QuizExceptionHandler 转成 ApiResponse。 */
class QuizException extends RuntimeException {
    private final String code;
    private final HttpStatus status;

    private QuizException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    String code() {
        return code;
    }

    HttpStatus status() {
        return status;
    }

    static QuizException invalid(String message) {
        return new QuizException("INVALID_ARGUMENT", HttpStatus.BAD_REQUEST, message);
    }

    static QuizException unauthenticated() {
        return new QuizException("UNAUTHENTICATED", HttpStatus.UNAUTHORIZED, "请先登录");
    }

    static QuizException forbidden(String message) {
        return new QuizException("FORBIDDEN", HttpStatus.FORBIDDEN, message);
    }

    static QuizException notFound(String message) {
        return new QuizException("NOT_FOUND", HttpStatus.NOT_FOUND, message);
    }

    static QuizException conflict(String message) {
        return new QuizException("CONFLICT", HttpStatus.CONFLICT, message);
    }
}
