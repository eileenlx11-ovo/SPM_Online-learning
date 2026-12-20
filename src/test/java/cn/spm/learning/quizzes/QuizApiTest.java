package cn.spm.learning.quizzes;

import cn.spm.learning.accounts.CurrentUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 覆盖 README 中 F 的 7 项验收：正常、失败输入和越权访问。 */
@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class QuizApiTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    JdbcTemplate db;
    @Autowired
    MutableCurrentUser actor;

    @BeforeEach
    void resetActor() {
        actor.id = 2L;
    }

    @Test
    void questionBankCrudAndValidation() throws Exception {
        long id = createQuestion("""
                {"chapterId":1101,"type":"SINGLE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                 "content":"1.3.4.1 模拟单选","options":["A. 选项一","B. 选项二","C. 选项三","D. 选项四"],
                 "correctAnswer":"A"}
                """);

        mvc.perform(get("/api/v1/courses/1001/questions")
                        .param("type", "SINGLE")
                        .param("difficulty", "EASY")
                        .param("knowledgePoint", "模拟知识点一"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem((int) id)));

        mvc.perform(patch("/api/v1/questions/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"difficulty\":\"HARD\",\"content\":\"1.3.4.1 修改后的模拟单选\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.difficulty").value("HARD"))
                .andExpect(jsonPath("$.data.content").value("1.3.4.1 修改后的模拟单选"));

        mvc.perform(get("/api/v1/courses/1001/questions")
                        .param("difficulty", "HARD")
                        .param("knowledgePoint", "模拟知识点一"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem((int) id)));

        long judge = createQuestion("""
                {"chapterId":1101,"type":"TRUE_FALSE","knowledgePoint":"模拟知识点一","difficulty":"MEDIUM",
                 "content":"1.3.4.2 模拟判断","correctAnswer":"TRUE"}
                """);
        long shortId = createQuestion("""
                {"chapterId":1101,"type":"SHORT","knowledgePoint":"模拟知识点一","difficulty":"HARD",
                 "content":"1.3.4.3 模拟简答"}
                """);
        assertThat(judge).isPositive();
        assertThat(shortId).isPositive();

        mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SINGLE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                                 "content":"缺答案单选","options":["A. 选项一","B. 选项二"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"TRUE_FALSE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                                 "content":"缺答案判断"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SHORT","knowledgePoint":"模拟知识点一","difficulty":"SUPER",
                                 "content":"非法难度"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        actor.id = 101L;
        mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SHORT","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                                 "content":"学生不能建题"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/courses/1001/questions"))
                .andExpect(status().isForbidden());

        db.update("INSERT INTO users (id, login_name, display_name, role, status) "
                + "VALUES (990, 'demo-t2', '其他教师', 'TEACHER', 'ACTIVE')");
        actor.id = 990L;
        mvc.perform(patch("/api/v1/questions/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"difficulty\":\"EASY\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void quizAssemblyCalculatesTotalAndRejectsInvalidQuestions() throws Exception {
        long quizId = createQuiz(1001, """
                {"title":"1.3.4 模拟组卷","requirements":"模拟要求","chapterId":1101,"maxAttempts":1,
                 "questions":[{"questionId":4011,"points":30},{"questionId":4012,"points":20},
                              {"questionId":4013,"points":50}]}
                """);

        mvc.perform(get("/api/v1/quizzes/" + quizId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.totalPoints").value(100.0))
                .andExpect(jsonPath("$.data.questionCount").value(3))
                .andExpect(jsonPath("$.data.maxAttempts").value(1));

        mvc.perform(post("/api/v1/courses/1001/quizzes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"重复题","requirements":"","maxAttempts":1,
                                 "questions":[{"questionId":4011,"points":10},{"questionId":4011,"points":20}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        mvc.perform(post("/api/v1/courses/1001/quizzes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"零分题","requirements":"","maxAttempts":1,
                                 "questions":[{"questionId":4011,"points":0}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        mvc.perform(post("/api/v1/courses/1002/quizzes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"跨课程题目","requirements":"","maxAttempts":1,
                                 "questions":[{"questionId":4011,"points":10}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        actor.id = 101L;
        mvc.perform(post("/api/v1/courses/1001/quizzes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"学生不能组卷","requirements":"","maxAttempts":1,
                                 "questions":[{"questionId":4011,"points":10}]}
                                """))
                .andExpect(status().isForbidden());

        // 组卷时复制快照，之后修改题库不影响已建试卷
        db.update("UPDATE questions SET content = '修改后的题库题干' WHERE id = 4011");
        actor.id = 2L;
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value("1.3.4.1 模拟单选题（知识点一）"))
                .andExpect(jsonPath("$.data[0].correctAnswer").value("A"));
    }

    @Test
    void publishHidesDraftAndHidesAnswersFromStudents() throws Exception {
        long quizId = createQuiz(1001, """
                {"title":"1.3.4 模拟发布","requirements":"模拟要求","chapterId":1101,"maxAttempts":1,
                 "questions":[{"questionId":4011,"points":30},{"questionId":4012,"points":20},
                              {"questionId":4013,"points":50}]}
                """);

        actor.id = 101L;
        mvc.perform(get("/api/v1/quizzes/" + quizId))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions"))
                .andExpect(status().isNotFound());

        actor.id = 2L;
        mvc.perform(post("/api/v1/quizzes/" + quizId + "/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
        mvc.perform(post("/api/v1/quizzes/" + quizId + "/publish"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        actor.id = 101L;
        mvc.perform(get("/api/v1/quizzes/" + quizId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.totalPoints").value(100.0));
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].type").value("SINGLE"))
                .andExpect(jsonPath("$.data[0].content").value("1.3.4.1 模拟单选题（知识点一）"))
                .andExpect(jsonPath("$.data[0].options.length()").value(4))
                .andExpect(jsonPath("$.data[?(@.correctAnswer != null)]").isEmpty());

        actor.id = 2L;
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].correctAnswer").value("A"));

        db.update("INSERT INTO users (id, login_name, display_name, role, status) "
                + "VALUES (991, 'demo-s2', '其他学生', 'STUDENT', 'ACTIVE')");
        actor.id = 991L;
        mvc.perform(get("/api/v1/quizzes/" + quizId))
                .andExpect(status().isForbidden());
    }

    @Test
    void gradingValidatesScoreAndDoesNotAccumulate() throws Exception {
        db.update("""
                INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status, submitted_at)
                VALUES (5103, 3003, 101, 1, 'SUBMITTED', CURRENT_TIMESTAMP)
                """);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, 3003, 4014, 'B', 30.00, 30.00)
                """);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, 3003, 4015, 'TRUE', 20.00, 0.00)
                """);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, 3003, 4016, '这是 1.3.4.6 的模拟作答。', 50.00, NULL)
                """);

        actor.id = 2L;
        mvc.perform(get("/api/v1/quizzes/3003/attempts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(5103))
                .andExpect(jsonPath("$.data[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data[0].pendingCount").value(1))
                .andExpect(jsonPath("$.data[0].totalScore").value(30.0));

        mvc.perform(get("/api/v1/quizzes/3003/attempts/5103"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answers.length()").value(3))
                .andExpect(jsonPath("$.data.answers[2].type").value("SHORT"))
                .andExpect(jsonPath("$.data.answers[2].score").doesNotExist());

        grade(5103, 4016, "{\"score\":51,\"feedback\":\"超分\"}", 400);
        grade(5103, 4016, "{\"score\":-1}", 400);
        grade(5103, 4014, "{\"score\":10}", 400);

        actor.id = 101L;
        grade(5103, 4016, "{\"score\":40}", 403);

        actor.id = 2L;
        mvc.perform(put("/api/v1/attempts/5103/questions/4016/grade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":40,\"feedback\":\"模拟评语\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.score").value(40.0))
                .andExpect(jsonPath("$.data.allGraded").value(true));

        grade(5103, 4016, "{\"score\":40,\"feedback\":\"模拟评语\"}", 200);
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5103",
                BigDecimal.class)).isEqualByComparingTo("70");

        mvc.perform(get("/api/v1/quizzes/3003/attempts/5103"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.answers[2].score").value(40.0))
                .andExpect(jsonPath("$.data.answers[2].feedback").value("模拟评语"));

        // 与 H 的只读成绩接口对接：批完后按答卷编号读到 70 分
        db.update("INSERT INTO grade_publications (quiz_id, published_by, published_at) "
                + "VALUES (3003, 2, CURRENT_TIMESTAMP)");
        actor.id = 101L;
        mvc.perform(get("/api/v1/me/grades/5103"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalScore").value(70.0));

        actor.id = 102L;
        mvc.perform(get("/api/v1/me/grades/5103"))
                .andExpect(status().isNotFound());
    }

    @Test
    void localDemoFixturesAreAvailable() throws Exception {
        mvc.perform(get("/api/v1/courses/1001/questions")
                        .param("knowledgePoint", "模拟知识点二"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        mvc.perform(get("/api/v1/quizzes/3002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        actor.id = 101L;
        mvc.perform(get("/api/v1/quizzes/3002"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/quizzes/3003/questions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.correctAnswer != null)]").isEmpty());
    }

    private long createQuestion(String body) throws Exception {
        String response = mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data").path("id").asLong();
    }

    private long createQuiz(long courseId, String body) throws Exception {
        String response = mvc.perform(post("/api/v1/courses/" + courseId + "/quizzes")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data").path("id").asLong();
    }

    private void grade(long attemptId, long questionId, String body, int expectedStatus) throws Exception {
        mvc.perform(put("/api/v1/attempts/" + attemptId + "/questions/" + questionId + "/grade")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus));
    }

    @TestConfiguration
    static class IdentityOverride {
        @Bean
        @Primary
        MutableCurrentUser mutableCurrentUser() {
            return new MutableCurrentUser();
        }
    }

    static class MutableCurrentUser implements CurrentUser {
        volatile long id = 2L;

        @Override
        public long requireId() {
            return id;
        }
    }
}
