package cn.spm.learning.accounts;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
class MysqlAdmin implements ApplicationRunner {
    private final AccountRepository accounts;
    private final AccountService service;
    private final String login;
    private final String password;

    MysqlAdmin(AccountRepository accounts, AccountService service,
               @Value("${spm.admin.login}") String login, @Value("${spm.admin.password}") String password) {
        this.accounts = accounts;
        this.service = service;
        this.login = login;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (accounts.countByRole("ADMIN") > 0) return;
        if (password.isBlank() || password.length() < 8) {
            throw new IllegalStateException("首次启动请通过 SPM_ADMIN_PASSWORD 设置至少 8 位的管理员密码");
        }
        service.initialize(new AccountDtos.InitRequest(login, password));
    }
}
