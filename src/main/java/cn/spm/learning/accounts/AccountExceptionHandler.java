package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 把登录态与权限异常映射成统一的错误响应，所有模块共用这一份错误码。 */
@RestControllerAdvice
@Profile("local")
class AccountExceptionHandler {

    @ExceptionHandler(AccountException.class)
    ResponseEntity<ApiResponse<Void>> handle(AccountException ex) {
        return ResponseEntity.status(ex.status()).body(ApiResponse.error(ex.code(), ex.getMessage()));
    }
}
