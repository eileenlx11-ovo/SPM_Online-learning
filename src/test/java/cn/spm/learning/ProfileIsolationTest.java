package cn.spm.learning;

import cn.spm.learning.accounts.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 使用全新内存库验证 mysql 配置不会加载模拟身份和样例，不连接开发者的数据库。
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:isolation;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spm.admin.password=FixtureOnly123"
})
@ActiveProfiles("mysql")
@AutoConfigureMockMvc
class ProfileIsolationTest {
    @Test
    void noLocalFixtures(@Autowired ApplicationContext context, @Autowired JdbcTemplate db,
                         @Autowired MockMvc http) throws Exception {
        assertThat(context.getBeansOfType(CurrentUser.class)).hasSize(1);
        assertThat(db.queryForList("SELECT role FROM users", String.class)).containsExactly("ADMIN");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM courses", Integer.class)).isZero();
        http.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/me/grades/5001")).andExpect(status().isUnauthorized());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/init-admin"))
                .andExpect(status().isNotFound());
        var admin = TestAccounts.login(http, "admin");
        http.perform(get("/api/v1/auth/session").session(admin.session())).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.csrfToken")
                        .value(admin.csrf()));
        http.perform(get("/dev.js")).andExpect(status().isNotFound());
        http.perform(get("/platform/index.html")).andExpect(status().isOk());
        http.perform(get("/")).andExpect(status().is3xxRedirection());
    }
}
