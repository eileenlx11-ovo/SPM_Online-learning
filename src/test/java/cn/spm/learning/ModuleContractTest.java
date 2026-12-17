package cn.spm.learning;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class ModuleContractTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;

    private org.springframework.mock.web.MockHttpSession student;

    @org.junit.jupiter.api.BeforeEach
    void signIn() throws Exception {
        student = TestAccounts.admin(http).resetAndLogin(http, 101, "demo-a").session();
    }

    @ParameterizedTest
    @CsvSource({
        "/courses/1001, .id, 1001",
        "/me, .id, 101",
        "/courses/1001/announcements, [0].id, 1201",
        "/chapters/1101/materials, [0].fileId, 1301",
        "/assignments/2001, .maxScore, 100",
        "/quizzes/3001, .maxAttempts, 1",
        "/me/attempts/5001, .quizId, 3001",
        "/me/grades/5001, .totalScore, 70"
    })
    void moduleReadsTheSameFixture(String path, String field, int expected) throws Exception {
        http.perform(get("/api/v1" + path).session(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data" + field).value(org.hamcrest.Matchers.is((double) expected), Double.class))
                .andExpect(jsonPath("$..passwordHash").doesNotExist())
                .andExpect(jsonPath("$..correctAnswer").doesNotExist());
    }

    @Test
    void courseAndStudentBoundaries() throws Exception {
        http.perform(get("/api/v1/courses/1002/announcements"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        for (String path : new String[]{"/me/attempts/5002", "/me/grades/5002", "/courses/9999"}) {
            http.perform(get("/api/v1" + path).session(student)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        http.perform(get("/api/v1/courses/abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        http.perform(get("/api/v1/assignments/2001").session(student))
                .andExpect(jsonPath("$.data.dueAt").value("2026-01-12T12:00:00Z"));
    }

    @Test
    void noPartialOrUnpublishedGrade() throws Exception {
        db.update("UPDATE answers SET score = NULL WHERE attempt_id = 5001 AND question_id = 4003");
        http.perform(get("/api/v1/me/grades/5001").session(student)).andExpect(status().isNotFound());
        db.update("UPDATE answers SET score = 40 WHERE attempt_id = 5001 AND question_id = 4003");
        db.update("DELETE FROM grade_publications WHERE quiz_id = 3001");
        http.perform(get("/api/v1/me/grades/5001").session(student)).andExpect(status().isNotFound());
    }

    @Test
    void scoreAndSubmissionConstraints() {
        assertThat(db.queryForList("SELECT SUM(score) FROM answers GROUP BY attempt_id ORDER BY attempt_id",
                Integer.class)).containsExactly(70, 100);
        assertThatThrownBy(() -> db.update(
                "UPDATE answers SET score = 51 WHERE attempt_id = 5001 AND question_id = 4003"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(
                "INSERT INTO attempts (quiz_id, student_id, attempt_no, status) VALUES (3001, 101, 1, 'DRAFT')"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }
}
