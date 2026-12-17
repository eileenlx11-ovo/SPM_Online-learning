package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import static cn.spm.learning.accounts.AccountDtos.*;

/** 管理员：审核申请、查看状态、启停账号与重置密码。所有入口校验管理员会话与 CSRF。 */
@Profile("local")
@RestController
class AdminAccountController {
    private final AccountService service;
    private final SessionAuth auth;

    AdminAccountController(AccountService service, SessionAuth auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping("/api/v1/admin/users")
    ApiResponse<AccountList> list() {
        return ApiResponse.ok(new AccountList(service.accounts()));
    }

    @PostMapping("/api/v1/admin/users/{userId}/review")
    ApiResponse<AccountView> review(@PathVariable long userId, @RequestBody ReviewRequest request,
                                    @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.review(userId, request));
    }

    @PatchMapping("/api/v1/users/{userId}/status")
    ApiResponse<AccountView> changeStatus(@PathVariable long userId, @RequestBody StatusRequest request,
                                          @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.changeStatus(userId, request));
    }

    @PostMapping("/api/v1/admin/users/{userId}/reset-password")
    ApiResponse<ResetResponse> resetPassword(@PathVariable long userId,
                                             @RequestBody(required = false) ResetRequest request,
                                             @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.resetPassword(userId,
                request == null ? new ResetRequest(null) : request));
    }
}
