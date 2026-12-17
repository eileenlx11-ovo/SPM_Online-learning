package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static cn.spm.learning.accounts.AccountDtos.*;

@RestController
class AuthController {
    private final AccountService service;
    private final SessionAuth auth;

    AuthController(AccountService service, SessionAuth auth) {
        this.auth = auth;
        this.service = service;
    }

    /** 学生和教师提交注册申请，统一进入待审状态。 */
    @PostMapping("/api/v1/auth/register")
    ResponseEntity<ApiResponse<AccountView>> register(@RequestBody RegisterRequest request) {
        AccountService.RegisterResult result = service.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(result.account()));
    }

    @PostMapping("/api/v1/auth/login")
    ApiResponse<LoginResponse> login(@RequestBody LoginRequest request) {
        return ApiResponse.ok(service.login(request));
    }

    @PostMapping("/api/v1/auth/logout")
    ApiResponse<MessageResponse> logout(@RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        service.logout();
        return ApiResponse.ok(new MessageResponse("已退出登录"));
    }

    @GetMapping("/api/v1/auth/session")
    ResponseEntity<ApiResponse<LoginResponse>> session() {
        LoginResponse info = auth.currentUserId().isEmpty() ? null : new LoginResponse(service.me(), auth.currentCsrf());
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(ApiResponse.ok(info));
    }
}

@RestController
@Profile("local")
class LocalAdminController {
    private final AccountService service;

    LocalAdminController(AccountService service) {
        this.service = service;
    }

    /** 只在本机开发环境允许初始化样例账号。 */
    @PostMapping("/api/v1/auth/init-admin")
    ApiResponse<InitResponse> initialize(@RequestBody(required = false) InitRequest request) {
        return ApiResponse.ok(service.initialize(request == null ? new InitRequest(null, null) : request));
    }
}
