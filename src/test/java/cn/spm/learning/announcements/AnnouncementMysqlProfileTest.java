package cn.spm.learning.announcements;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证 mysql 联调配置下根路径进入 C 首页，且不加载本地样例公告。 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:c_mysql_profile;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spm.admin.password=FixtureOnly123"
})
@ActiveProfiles("mysql")
@AutoConfigureMockMvc
class AnnouncementMysqlProfileTest {
    @Autowired MockMvc http;

    @Test
    void rootOpensPublicHomeAndHelpWithoutLocalFixtures() throws Exception {
        http.perform(get("/")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/announcements/index.html"));
        assertThat(page("/announcements/index.html")).contains("SPM 在线学习");
        assertThat(page("/announcements/help.html")).contains("帮助中心");
        http.perform(get("/api/v1/courses/1001/announcements")).andExpect(status().isNotFound());
        http.perform(get("/api/v1/help")).andExpect(status().isOk());
    }

    private String page(String path) throws Exception {
        var response = http.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        return response.getContentAsString(StandardCharsets.UTF_8);
    }
}
