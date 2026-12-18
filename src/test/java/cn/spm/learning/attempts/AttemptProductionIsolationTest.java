package cn.spm.learning.attempts;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:g-production;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spm.admin.password=FixtureOnly123"
})
@ActiveProfiles("mysql")
@AutoConfigureMockMvc
class AttemptProductionIsolationTest {
    @Autowired MockMvc http;

    @Test void productionHasNoImplicitStudentAndStillServesOwnPage() throws Exception {
        for (String path : new String[]{"/me/attempts/5001", "/me/attempts/5001/paper", "/me/attempts/security",
                "/me/courses/1001/quizzes", "/me/wrong-questions"}) {
            http.perform(get("/api/v1" + path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        http.perform(post("/api/v1/quizzes/3001/attempts")).andExpect(status().isUnauthorized());
        http.perform(get("/attempts/study.html?courseId=1002")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"));
        http.perform(get("/attempts/course-url.mjs")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/javascript"));
        String home = http.perform(get("/")).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        http.perform(get(home)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"));
    }
}
