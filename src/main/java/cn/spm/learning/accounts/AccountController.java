package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
class AccountController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    AccountController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Account(long id, String displayName, String role, String status) {}

    @GetMapping("/api/v1/me")
    ApiResponse<Account> get() {
        var result = db.sql("""
                SELECT id, display_name, role, status FROM users
                WHERE id = ? AND status = 'ACTIVE'
                """)
                .params(currentUser.requireId())
                .query(Account.class)
                .single();
        return ApiResponse.ok(result);
    }
}
