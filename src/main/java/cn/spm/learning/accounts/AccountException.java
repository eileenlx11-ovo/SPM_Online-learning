package cn.spm.learning.accounts;

/** 账号模块内部使用的业务异常，携带与接口约定一致的错误码。 */
class AccountException extends RuntimeException {
    private final int status;
    private final String code;

    AccountException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    int status() {
        return status;
    }

    String code() {
        return code;
    }

    static AccountException invalid(String message) {
        return new AccountException(400, "INVALID_ARGUMENT", message);
    }

    static AccountException unauthenticated() {
        return new AccountException(401, "UNAUTHENTICATED", "请先登录");
    }

    static AccountException forbidden(String message) {
        return new AccountException(403, "FORBIDDEN", message);
    }

    static AccountException conflict(String message) {
        return new AccountException(409, "CONFLICT", message);
    }
}
