package cn.spm.learning.attempts;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:g-workflow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class AttemptWorkflowTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired AttemptService service;

    @Autowired MockHttpServletRequest request;

    TestAccounts admin;
    TestAccounts student;

    @BeforeEach
    void login() throws Exception {
        admin = TestAccounts.admin(http);
        student = admin.resetAndLogin(http, 101, "demo-a");
    }

    MockHttpServletRequestBuilder read(String path) {
        return get(path).session(student.session());
    }

    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, TestAccounts client) {
        return request.session(client.session()).header("X-CSRF-Token", client.csrf()).contentType("application/json");
    }

    JsonNode data(String content) throws Exception { return json.readTree(content).path("data"); }

    long newQuiz(int limit, boolean shortQuestion) {
        long id = 6001;
        db.update("""
                INSERT INTO quizzes (id, course_id, chapter_id, teacher_id, title, requirements, status, max_attempts, published_at)
                VALUES (?, 1001, 1101, 2, 'G 独立测试卷', '单选、判断、简答', 'PUBLISHED', ?, CURRENT_TIMESTAMP)
                """, id, limit);
        db.update("""
                INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type,
                    knowledge_point, difficulty, content, options_json, correct_answer)
                SELECT ?, question_id, course_id, position_no, points, type, knowledge_point, difficulty,
                    content, options_json, correct_answer FROM quiz_questions
                WHERE quiz_id = 3001 AND (? OR type <> 'SHORT')
                """, id, shortQuestion);
        return id;
    }

    long start(long quizId, TestAccounts client) throws Exception {
        return data(http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), client))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("id").asLong();
    }

    void answer(long attemptId, TestAccounts client, String judgment) throws Exception {
        http.perform(write(put("/api/v1/me/attempts/" + attemptId + "/answers"), client).header("X-Draft-Revision", 0).content("""
                {"answers":[{"questionId":4001,"answerText":"A"},
                    {"questionId":4002,"answerText":"%s"},
                    {"questionId":4003,"answerText":"明确负责人、交付物与验收标准。"}]}
                """.formatted(judgment))).andExpect(status().isOk());
    }

    @Test void anotherTabCannotReplaceOrSubmitADifferentDraft() throws Exception {
        long id = start(newQuiz(1, true), student);
        String path = "/api/v1/me/attempts/" + id;
        var other = TestAccounts.login(http, "demo-a");
        String first = "{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"}]}";
        String second = first.replace("\"A\"", "\"B\"");
        http.perform(write(put(path + "/answers"), student).header("X-Draft-Revision", 0).content(first))
                .andExpect(status().isOk());
        http.perform(write(put(path + "/answers"), other).header("X-Draft-Revision", 0).content(second))
                .andExpect(status().isConflict());
        http.perform(write(post(path + "/submit"), other).header("X-Draft-Revision", 0))
                .andExpect(status().isConflict());
        http.perform(read(path + "/paper")).andExpect(jsonPath("$.data.revision").value(1))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.questions[0].answerText").value("A"));
        http.perform(write(post(path + "/submit"), student).header("X-Draft-Revision", 1))
                .andExpect(status().isOk());
    }

    @Test void writesRequireTheVersionOfTheOpenPaper() throws Exception {
        long id = start(newQuiz(1, false), student);
        String path = "/api/v1/me/attempts/" + id;
        http.perform(write(post(path + "/submit"), student)).andExpect(status().isBadRequest());
        http.perform(write(put(path + "/answers"), student)
                .content("{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"}]}"))
                .andExpect(status().isBadRequest());
        http.perform(read(path + "/paper")).andExpect(jsonPath("$.data.revision").value(0));
    }

    @Test void publicationClosesNewAttemptsAndExistingDrafts() throws Exception {
        long quiz = newQuiz(2, true);
        long id = start(quiz, student);
        var other = admin.resetAndLogin(http, 102, "demo-b");
        db.update("INSERT INTO grade_publications (quiz_id, published_by) VALUES (?, 2)", quiz);
        for (var user : List.of(other, student)) {
            http.perform(write(post("/api/v1/quizzes/" + quiz + "/attempts"), user)).andExpect(status().isConflict());
        }
        String path = "/api/v1/me/attempts/" + id;
        http.perform(write(put(path + "/answers"), student).header("X-Draft-Revision", 0)
                .content("{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"}]}"))
                .andExpect(status().isConflict());
        http.perform(write(post(path + "/submit"), student).header("X-Draft-Revision", 0))
                .andExpect(status().isConflict());
        http.perform(read(path + "/paper")).andExpect(jsonPath("$.data.gradesPublished").value(true))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        http.perform(read("/api/v1/me/quizzes/" + quiz + "/requirements"))
                .andExpect(jsonPath("$.data.gradesPublished").value(true));
    }

    @Test void listsOnlyPublishedQuizzesInEnrolledCourse() throws Exception {
        long quizId = newQuiz(1, true);
        db.update("UPDATE quizzes SET status = 'DRAFT', published_at = NULL WHERE id = ?", quizId);
        http.perform(read("/api/v1/me/courses/1001/quizzes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value(3001))
                .andExpect(jsonPath("$.data[0].usedAttempts").value(1))
                .andExpect(jsonPath("$.data[0].status").value("GRADED"));
        http.perform(read("/api/v1/me/courses/1002/quizzes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        http.perform(read("/api/v1/me/courses/9999/quizzes")).andExpect(status().isNotFound());
        http.perform(read("/api/v1/me/quizzes/" + quizId + "/requirements")).andExpect(status().isNotFound());
    }

    @Test void requirementsAndPaperNeverRevealAnswers() throws Exception {
        http.perform(read("/api/v1/me/quizzes/3001/requirements")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalPoints").value(100))
                .andExpect(jsonPath("$.data.questions.length()").value(3))
                .andExpect(jsonPath("$.data.maxAttempts").value(1))
                .andExpect(jsonPath("$..correctAnswer").doesNotExist())
                .andExpect(jsonPath("$..correct_answer").doesNotExist())
                .andExpect(jsonPath("$..score").doesNotExist());
        http.perform(read("/api/v1/me/attempts/5001/paper")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(1001))
                .andExpect(jsonPath("$.data.objectiveScore").value(30))
                .andExpect(jsonPath("$.data.questions[1].answerText").value("FALSE"))
                .andExpect(jsonPath("$..correctAnswer").doesNotExist());
        http.perform(read("/api/v1/me/attempts/5002/paper")).andExpect(status().isNotFound());
    }

    @Test void draftResumesAcrossSessionsAndCannotBeReadByAnotherStudent() throws Exception {
        long quizId = newQuiz(1, true);
        long attemptId = start(quizId, student);
        assertThat(start(quizId, student)).isEqualTo(attemptId);
        answer(attemptId, student, "FALSE");
        var second = TestAccounts.login(http, "demo-a");
        assertThat(start(quizId, second)).isEqualTo(attemptId);
        http.perform(get("/api/v1/me/attempts/" + attemptId + "/paper").session(second.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.questions[2].answerText").value("明确负责人、交付物与验收标准。"));
        var other = admin.resetAndLogin(http, 102, "demo-b");
        http.perform(get("/api/v1/me/attempts/" + attemptId + "/paper").session(other.session()))
                .andExpect(status().isNotFound());
        http.perform(write(put("/api/v1/me/attempts/" + attemptId + "/answers"), other)
                .content("{\"answers\":[{\"questionId\":4001,\"answerText\":\"B\"}]}"))
                .andExpect(status().isNotFound());
        http.perform(write(post("/api/v1/me/attempts/" + attemptId + "/submit"), other))
                .andExpect(status().isNotFound());
    }

    @Test void objectiveScoringUsesFrozenSnapshotAndSubmitIsIdempotent() throws Exception {
        long quizId = newQuiz(1, true);
        long id = start(quizId, student);
        answer(id, student, "FALSE");
        db.update("UPDATE questions SET correct_answer = 'B' WHERE id = 4001");
        for (int retry = 0; retry < 2; retry++) http.perform(write(post("/api/v1/me/attempts/" + id + "/submit"), student).header("X-Draft-Revision", 1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.objectiveScore").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.pendingManualGrading").value(true));
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("30");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM attempts WHERE quiz_id = ?", Integer.class, quizId)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT score FROM answers WHERE attempt_id = ? AND question_id = 4003", BigDecimal.class, id)).isNull();
        http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), student)).andExpect(status().isConflict());
        http.perform(write(put("/api/v1/me/attempts/" + id + "/answers"), student).header("X-Draft-Revision", 0)
                .content("{\"answers\":[{\"questionId\":4002,\"answerText\":\"TRUE\"}]}"))
                .andExpect(status().isConflict());
        http.perform(read("/api/v1/me/courses/1001/quizzes")).andExpect(jsonPath("$.data[0].status").value("SUBMITTED"));
    }

    @Test void objectiveOnlyPaperIsGradedAndBlankIsZero() throws Exception {
        long quizId = newQuiz(1, false);
        long id = start(quizId, student);
        http.perform(write(post("/api/v1/me/attempts/" + id + "/submit"), student).header("X-Draft-Revision", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.objectiveScore").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.pendingManualGrading").value(false));
        http.perform(read("/api/v1/me/attempts/" + id + "/paper"))
                .andExpect(jsonPath("$.data.objectiveScore").doesNotHaveJsonPath());
        db.update("INSERT INTO grade_publications (quiz_id, published_by) VALUES (?, 2)", quizId);
        http.perform(read("/api/v1/me/attempts/" + id + "/paper")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectiveScore").value(0));
        assertThat(db.queryForObject("SELECT graded_at FROM attempts WHERE id = ?", java.sql.Timestamp.class, id)).isNotNull();
    }

    @Test void malformedAndForeignAnswersAreRejectedAtomically() throws Exception {
        long quizId = newQuiz(1, true);
        long id = start(quizId, student);
        String[] bodies = {
                "{}", "{\"answers\":[]}", "{\"answers\":[null]}",
                "{\"answers\":[{\"questionId\":4001,\"answerText\":\"Z\"}]}",
                "{\"answers\":[{\"questionId\":4002,\"answerText\":\"true\"}]}",
                "{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"},{\"questionId\":9999,\"answerText\":\"A\"}]}",
                "{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"},{\"questionId\":4001,\"answerText\":\"B\"}]}"
        };
        for (String body : bodies) http.perform(write(put("/api/v1/me/attempts/" + id + "/answers"), student).header("X-Draft-Revision", 0).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        assertThat(db.queryForObject("SELECT COUNT(answer_text) FROM answers WHERE attempt_id = ?", Integer.class, id)).isZero();
        http.perform(read("/api/v1/me/quizzes/-1/requirements")).andExpect(status().isBadRequest());
    }

    @Test void limitAllowsExactlyConfiguredNumberOfSubmissions() throws Exception {
        long quizId = newQuiz(2, false);
        long first = start(quizId, student);
        http.perform(write(post("/api/v1/me/attempts/" + first + "/submit"), student).header("X-Draft-Revision", 0)).andExpect(status().isOk());
        long second = start(quizId, student); assertThat(second).isNotEqualTo(first);
        http.perform(write(post("/api/v1/me/attempts/" + second + "/submit"), student).header("X-Draft-Revision", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptNo").value(2));
        http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), student)).andExpect(status().isConflict());
    }

    @Test void archivedCourseKeepsReceiptsButRejectsNewChanges() throws Exception {
        long quizId = newQuiz(1, true);
        long id = start(quizId, student);
        var other = admin.resetAndLogin(http, 102, "demo-b");
        http.perform(write(patch("/api/v1/courses/1001"), admin).content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk());
        http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), other))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
        http.perform(write(post("/api/v1/me/attempts/" + id + "/submit"), student).header("X-Draft-Revision", 0)).andExpect(status().isConflict());
        http.perform(write(put("/api/v1/me/attempts/" + id + "/answers"), student).header("X-Draft-Revision", 0)
                .content("{\"answers\":[{\"questionId\":4001,\"answerText\":\"A\"}]}"))
                .andExpect(status().isConflict());
        http.perform(write(post("/api/v1/me/attempts/5001/submit"), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5001));
        http.perform(read("/api/v1/me/attempts/5001/paper")).andExpect(status().isOk());
    }

    @Test void wrongQuestionsAreCollectedOnlyAfterPublicationAndPracticingNeverChangesOriginal() throws Exception {
        db.update("DELETE FROM wrong_questions WHERE student_id = 101");
        db.update("DELETE FROM grade_publications WHERE quiz_id = 3001");
        http.perform(read("/api/v1/me/wrong-questions")).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM wrong_questions", Integer.class)).isZero();
        db.update("INSERT INTO grade_publications (quiz_id, published_by) VALUES (3001, 2)");
        for (int retry = 0; retry < 2; retry++) http.perform(read("/api/v1/me/wrong-questions"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].questionId").value(4002))
                .andExpect(jsonPath("$..correctAnswer").doesNotExist());
        for (int retry = 1; retry <= 2; retry++) http.perform(write(post("/api/v1/me/wrong-questions/4002/practice"), student)
                .content("{\"answerText\":\"TRUE\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.correct").value(true))
                .andExpect(jsonPath("$..correctAnswer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.practiceCount").value(retry));
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5001", BigDecimal.class))
                .isEqualByComparingTo("70");
        assertThat(db.queryForObject("SELECT answer_text FROM answers WHERE attempt_id = 5001 AND question_id = 4002", String.class))
                .isEqualTo("FALSE");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM attempts WHERE quiz_id = 3001 AND student_id = 101", Integer.class)).isEqualTo(1);
        var other = admin.resetAndLogin(http, 102, "demo-b");
        http.perform(get("/api/v1/me/wrong-questions").session(other.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        http.perform(write(post("/api/v1/me/wrong-questions/4002/practice"), other).content("{\"answerText\":\"TRUE\"}"))
                .andExpect(status().isNotFound());
    }

    @Test void shortAnswersAndUnfinishedGradesNeverAppearInWrongBook() throws Exception {
        db.update("UPDATE answers SET score = 0 WHERE attempt_id = 5001 AND question_id = 4003");
        http.perform(read("/api/v1/me/wrong-questions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].type").value("TRUE_FALSE"));
        db.update("UPDATE answers SET score = NULL WHERE attempt_id = 5001 AND question_id = 4003");
        http.perform(read("/api/v1/me/wrong-questions")).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @Test void reviewAndShortGradingRequireCourseTeacherAndReplaceRatherThanAdd() throws Exception {
        long quizId = newQuiz(1, true);
        long id = start(quizId, student);
        answer(id, student, "FALSE");
        // F 通过服务调用批改，使用真实登录后的会话绑定当前测试请求。
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        request.setSession(student.session());
        assertThatThrownBy(() -> service.gradeShortAnswer(id, 4003, new BigDecimal("40"), "评语"))
                .isInstanceOf(AttemptException.class).hasMessageContaining("教师");
        request.setSession(teacher.session());
        assertThatThrownBy(() -> service.gradeShortAnswer(id, 4003, new BigDecimal("40"), "评语"))
                .hasMessageContaining("草稿");
        http.perform(write(post("/api/v1/me/attempts/" + id + "/submit"), student).header("X-Draft-Revision", 1))
                .andExpect(status().isOk());
        assertThat(service.submittedForReview(quizId)).hasSize(1);
        for (String invalid : List.of("51", "-1", "1.001")) assertThatThrownBy(() ->
                service.gradeShortAnswer(id, 4003, new BigDecimal(invalid), "评语")).isInstanceOf(AttemptException.class);
        for (int retry = 0; retry < 2; retry++) assertThat(service.gradeShortAnswer(id, 4003, new BigDecimal("40"), "补充验收标准").status()).isEqualTo("GRADED");
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = ?", BigDecimal.class, id)).isEqualByComparingTo("70");
        db.update("INSERT INTO grade_publications (quiz_id, published_by) VALUES (?, 2)", quizId);
        assertThatThrownBy(() -> service.gradeShortAnswer(id, 4003, new BigDecimal("45"), "修改"))
                .hasMessageContaining("发布");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM audit_logs
                WHERE actor_id = 2 AND action = 'UPDATE' AND target_type = 'GRADE' AND target_id = ? AND success
                """, Integer.class, id)).isEqualTo(2);
    }

    @Test void writesRequireCsrfSessionAndSameOrigin() throws Exception {
        long quizId = newQuiz(1, true);
        http.perform(post("/api/v1/quizzes/" + quizId + "/attempts"))
                .andExpect(status().isUnauthorized());
        http.perform(post("/api/v1/quizzes/" + quizId + "/attempts").session(student.session()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        http.perform(post("/api/v1/quizzes/" + quizId + "/attempts").session(student.session()).header("X-CSRF-Token", "wrong"))
                .andExpect(status().isForbidden());
        http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), student).header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM attempts WHERE quiz_id = ?", Integer.class, quizId)).isZero();
    }

    @Test void logoutAndSwitchingAccountsRejectStaleTokens() throws Exception {
        long quizId = newQuiz(1, false);
        http.perform(read("/api/v1/me/attempts/security")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/api/v1/auth/session"));
        http.perform(read("/api/v1/auth/session"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.csrfToken").value(student.csrf()));
        http.perform(write(post("/api/v1/auth/logout"), student)).andExpect(status().isOk());
        http.perform(write(post("/api/v1/quizzes/" + quizId + "/attempts"), student))
                .andExpect(status().isUnauthorized());
        var other = admin.resetAndLogin(http, 102, "demo-b");
        http.perform(post("/api/v1/quizzes/" + quizId + "/attempts").session(other.session())
                        .header("X-CSRF-Token", student.csrf()))
                .andExpect(status().isForbidden());
        long id = start(quizId, other);
        assertThat(db.queryForObject("SELECT student_id FROM attempts WHERE id = ?", Long.class, id))
                .isEqualTo(102L);
    }

    @Test void inactiveVisitorTeacherAndUnenrolledUsersAreRejected() throws Exception {
        http.perform(get("/api/v1/me/attempts/courses")).andExpect(status().isUnauthorized());
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        for (var client : List.of(teacher, admin)) {
            http.perform(get("/api/v1/me/courses/1001/quizzes").session(client.session()))
                    .andExpect(status().isForbidden());
            http.perform(write(post("/api/v1/quizzes/3001/attempts"), client)).andExpect(status().isForbidden());
        }
        db.update("DELETE FROM course_members WHERE course_id = 1001 AND user_id = 101");
        http.perform(read("/api/v1/me/attempts/5001/paper")).andExpect(status().isNotFound());
        http.perform(write(patch("/api/v1/users/101/status"), admin).content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());
        http.perform(read("/api/v1/me/attempts/5001/paper")).andExpect(status().isUnauthorized());
        http.perform(write(post("/api/v1/me/attempts/5001/submit"), student)).andExpect(status().isUnauthorized());
    }

    @Test void businessPageAndOriginalWorkbenchEntryRemainAvailable() throws Exception {
        var page = http.perform(get("/attempts/study.html")).andExpect(status().isOk()).andReturn();
        assertThat(new String(page.getResponse().getContentAsByteArray(), UTF_8)).contains("答卷与错题");
        http.perform(get("/attempts/index.js")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/v1/me/attempts/5001")));
        http.perform(read("/api/v1/me/attempts/5001")).andExpect(status().isOk()).andExpect(jsonPath("$.data.quizId").value(3001));
    }
}
