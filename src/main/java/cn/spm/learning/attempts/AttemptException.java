package cn.spm.learning.attempts;

final class AttemptException extends RuntimeException {
    final int status;
    final String code;

    private AttemptException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static AttemptException invalid(String message) { return new AttemptException(400, "INVALID_ARGUMENT", message); }
    static AttemptException unauthenticated() { return new AttemptException(401, "UNAUTHENTICATED", "请先登录有效账号"); }
    static AttemptException forbidden(String message) { return new AttemptException(403, "FORBIDDEN", message); }
    static AttemptException missing() { return new AttemptException(404, "NOT_FOUND", "找不到对应的资源"); }
    static AttemptException conflict(String message) { return new AttemptException(409, "CONFLICT", message); }
}
