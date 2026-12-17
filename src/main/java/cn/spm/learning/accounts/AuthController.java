package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static cn.spm.learning.accounts.AccountDtos.*;

@Profile("local")
@RestController
class AuthController {
    private final AccountService service;

    AuthController(AccountService service) {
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
    ApiResponse<MessageResponse> logout() {
        service.logout();
        return ApiResponse.ok(new MessageResponse("已退出登录"));
    }

    /** 幂等的预置管理员初始化，重复调用不会新增管理员。 */
    @PostMapping("/api/v1/auth/init-admin")
    ApiResponse<InitResponse> initialize(@RequestBody(required = false) InitRequest request) {
        return ApiResponse.ok(service.initialize(request == null ? new InitRequest(null, null) : request));
    }
}
