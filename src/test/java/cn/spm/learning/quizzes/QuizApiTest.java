package cn.spm.learning.quizzes;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 覆盖 README 中 F 的 7 项验收：正常、失败输入、CSRF 与越权访问。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:f-quiz;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE")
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

    TestAccounts admin;
    TestAccounts teacher;
    TestAccounts student;
    TestAccounts studentB;

    @BeforeEach
    void login() throws Exception {
        admin = TestAccounts.admin(mvc);
        teacher = admin.resetAndLogin(mvc, 2, "demo-teacher");
        student = admin.resetAndLogin(mvc, 101, "demo-a");
        studentB = admin.resetAndLogin(mvc, 102, "demo-b");
    }

    @Test
    void questionBankCrudValidationAndCsrf() throws Exception {
        String body = """
                {"chapterId":1101,"type":"SINGLE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                 "content":"1.3.4.1 模拟单选","options":["A. 选项一","B. 选项二","C. 选项三","D. 选项四"],
                 "correctAnswer":"A"}
                """;
        mvc.perform(post("/api/v1/courses/1001/questions")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/courses/1001/questions").session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/api/v1/courses/1001/questions").session(teacher.session())
                        .header("X-CSRF-Token", "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        long id = createQuestion(body);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'CREATE' "
                + "AND target_type = 'QUESTION' AND target_id = ?", Long.class, id)).isOne();

        mvc.perform(get("/api/v1/courses/1001/questions").session(teacher.session())
                        .param("type", "SINGLE")
                        .param("difficulty", "EASY")
                        .param("knowledgePoint", "模拟知识点一"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem((int) id)));

        String patchBody = "{\"difficulty\":\"HARD\",\"content\":\"1.3.4.1 修改后的模拟单选\"}";
        mvc.perform(patch("/api/v1/questions/" + id).session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content(patchBody))
                .andExpect(status().isForbidden());
        mvc.perform(write(teacher, patch("/api/v1/questions/" + id))
                        .contentType(MediaType.APPLICATION_JSON).content(patchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.difficulty").value("HARD"))
                .andExpect(jsonPath("$.data.content").value("1.3.4.1 修改后的模拟单选"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'UPDATE' "
                + "AND target_type = 'QUESTION' AND target_id = ?", Long.class, id)).isOne();

        mvc.perform(get("/api/v1/courses/1001/questions").session(teacher.session())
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

        expectBadQuestion("""
                {"type":"SINGLE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                 "content":"缺答案单选","options":["A. 选项一","B. 选项二"]}
                """);
        expectBadQuestion("""
                {"type":"TRUE_FALSE","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                 "content":"缺答案判断"}
                """);
        expectBadQuestion("""
                {"type":"SHORT","knowledgePoint":"模拟知识点一","difficulty":"SUPER",
                 "content":"非法难度"}
                """);
        expectBadQuestion("{\"type\":\"SHORT\",\"knowledgePoint\":\"" + "长".repeat(161)
                + "\",\"difficulty\":\"EASY\",\"content\":\"知识点超长\"}");

        mvc.perform(write(student, post("/api/v1/courses/1001/questions"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"type":"SHORT","knowledgePoint":"模拟知识点一","difficulty":"EASY",
                                 "content":"学生不能建题"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/courses/1001/questions").session(student.session()))
                .andExpect(status().isForbidden());

        // 非课程教师不能读写该课程题库，统一按不存在处理
        long foreignQuestion = foreignCourseFixtures();
        mvc.perform(write(teacher, patch("/api/v1/questions/" + foreignQuestion))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"difficulty\":\"EASY\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(write(teacher, post("/api/v1/courses/9901/questions"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"type":"SHORT","knowledgePoint":"对照","difficulty":"EASY","content":"越权建题"}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void quizAssemblyCalculatesTotalAndRejectsInvalidQuestions() throws Exception {
        long quizId = createQuiz(1001, """
                {"title":"1.3.4 模拟组卷","requirements":"模拟要求","chapterId":1101,"maxAttempts":1,
                 "questions":[{"questionId":4011,"points":30},{"questionId":4012,"points":20},
                              {"questionId":4013,"points":50}]}
                """);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'CREATE' "
                + "AND target_type = 'QUIZ' AND target_id = ?", Long.class, quizId)).isOne();

        mvc.perform(get("/api/v1/quizzes/" + quizId).session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.totalPoints").value(100.0))
                .andExpect(jsonPath("$.data.questionCount").value(3))
                .andExpect(jsonPath("$.data.maxAttempts").value(1));

        String duplicate = """
                {"title":"重复题","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":10},{"questionId":4011,"points":20}]}
                """;
        expectBadQuiz(1001, duplicate);
        expectBadQuiz(1001, """
                {"title":"零分题","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":0}]}
                """);
        expectBadQuiz(1001, """
                {"title":"超上限分值","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":100000}]}
                """);
        expectBadQuiz(1001, """
                {"title":"三位小数","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":10.123}]}
                """);
        expectBadQuiz(1002, """
                {"title":"跨课程题目","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":10}]}
                """);

        String valid = """
                {"title":"缺少令牌","requirements":"","maxAttempts":1,
                 "questions":[{"questionId":4011,"points":10}]}
                """;
        mvc.perform(post("/api/v1/courses/1001/quizzes").session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/courses/1001/quizzes")
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isUnauthorized());

        mvc.perform(write(student, post("/api/v1/courses/1001/quizzes"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"title":"学生不能组卷","requirements":"","maxAttempts":1,
                                 "questions":[{"questionId":4011,"points":10}]}
                                """))
                .andExpect(status().isForbidden());

        // 组卷时复制快照，之后修改题库不影响已建试卷
        db.update("UPDATE questions SET content = '修改后的题库题干' WHERE id = 4011");
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions").session(teacher.session()))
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

        mvc.perform(get("/api/v1/quizzes/" + quizId).session(student.session()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions").session(student.session()))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/quizzes/" + quizId + "/publish").session(teacher.session()))
                .andExpect(status().isForbidden());
        mvc.perform(write(teacher, post("/api/v1/quizzes/" + quizId + "/publish")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'PUBLISH' "
                + "AND target_type = 'QUIZ' AND target_id = ?", Long.class, quizId)).isOne();
        mvc.perform(write(teacher, post("/api/v1/quizzes/" + quizId + "/publish")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mvc.perform(get("/api/v1/quizzes/" + quizId).session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.totalPoints").value(100.0));
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions").session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].type").value("SINGLE"))
                .andExpect(jsonPath("$.data[0].content").value("1.3.4.1 模拟单选题（知识点一）"))
                .andExpect(jsonPath("$.data[0].options.length()").value(4))
                .andExpect(jsonPath("$.data[?(@.correctAnswer != null)]").isEmpty());

        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].correctAnswer").value("A"));
        mvc.perform(get("/api/v1/courses/1001/quizzes").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem((int) quizId)));
        mvc.perform(get("/api/v1/courses/1001/quizzes").session(student.session()))
                .andExpect(status().isForbidden());

        // 跨课程学生和非成员教师访问测验均返回 404
        foreignCourseFixtures();
        mvc.perform(get("/api/v1/quizzes/3901").session(student.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/v1/quizzes/3901/questions").session(student.session()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quizzes/3901").session(teacher.session()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quizzes/3901/attempts").session(teacher.session()))
                .andExpect(status().isNotFound());
    }

    @Test
    void gradingValidatesScoreAndDelegatesToG() throws Exception {
        long quizId = publishedQuiz();
        seedSubmittedAttempt(quizId);

        mvc.perform(get("/api/v1/quizzes/" + quizId + "/attempts").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(5103))
                .andExpect(jsonPath("$.data[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data[0].pendingCount").value(1))
                .andExpect(jsonPath("$.data[0].totalScore").value(30.0));

        mvc.perform(get("/api/v1/quizzes/" + quizId + "/attempts/5103").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answers.length()").value(3))
                .andExpect(jsonPath("$.data.answers[2].type").value("SHORT"))
                .andExpect(jsonPath("$.data.answers[2].score").doesNotExist());

        mvc.perform(put("/api/v1/attempts/5103/questions/4016/grade").session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":40}"))
                .andExpect(status().isForbidden());
        grade(student, 5103, 4016, "{\"score\":40}", 403);
        grade(teacher, 5103, 4016, "{\"score\":51,\"feedback\":\"超分\"}", 400);
        grade(teacher, 5103, 4016, "{\"score\":-1}", 400);
        grade(teacher, 5103, 4014, "{\"score\":10}", 400);
        grade(teacher, 5103, 4016, "{\"score\":40,\"feedback\":\"" + "长".repeat(20001) + "\"}", 400);

        mvc.perform(write(teacher, put("/api/v1/attempts/5103/questions/4016/grade"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":40,\"feedback\":\"模拟评语\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.score").value(40.0))
                .andExpect(jsonPath("$.data.allGraded").value(true));

        assertThat(db.queryForObject("SELECT status FROM attempts WHERE id = 5103", String.class)).isEqualTo("GRADED");
        assertThat(db.queryForObject("SELECT graded_at IS NOT NULL FROM attempts WHERE id = 5103", Boolean.class)).isTrue();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'UPDATE' "
                + "AND target_type = 'GRADE' AND target_id = 5103 AND success = TRUE", Long.class)).isPositive();

        // 覆盖保存而不是累加：30 + 0 + 40 = 70，再次改为 35 后总分为 65
        grade(teacher, 5103, 4016, "{\"score\":35,\"feedback\":\"改分\"}", 200);
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5103",
                BigDecimal.class)).isEqualByComparingTo("65");
        grade(teacher, 5103, 4016, "{\"score\":40,\"feedback\":\"模拟评语\"}", 200);
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5103",
                BigDecimal.class)).isEqualByComparingTo("70");

        mvc.perform(get("/api/v1/quizzes/" + quizId + "/attempts/5103").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.answers[2].score").value(40.0))
                .andExpect(jsonPath("$.data.answers[2].feedback").value("模拟评语"));

        // 与 H 的只读成绩接口对接：批完后按答卷编号读到 70 分
        db.update("INSERT INTO grade_publications (quiz_id, published_by, published_at) "
                + "VALUES (?, 2, CURRENT_TIMESTAMP)", quizId);
        mvc.perform(get("/api/v1/me/grades/5103").session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalScore").value(70.0));
        mvc.perform(get("/api/v1/me/grades/5103").session(studentB.session()))
                .andExpect(status().isNotFound());

        // 成绩发布后由 G 的逻辑拒绝改分
        mvc.perform(write(teacher, put("/api/v1/attempts/5103/questions/4016/grade"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":30,\"feedback\":\"发布后改分\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message", containsString("成绩已发布")));
        assertThat(db.queryForObject("SELECT score FROM answers WHERE attempt_id = 5103 AND question_id = 4016",
                BigDecimal.class)).isEqualByComparingTo("40");
    }

    @Test
    void draftAttemptsAreHiddenAndCannotBeGraded() throws Exception {
        long quizId = publishedQuiz();
        db.update("""
                INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status)
                VALUES (5104, ?, 102, 1, 'DRAFT')
                """, quizId);

        mvc.perform(get("/api/v1/quizzes/" + quizId + "/attempts").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/attempts/5104").session(teacher.session()))
                .andExpect(status().isNotFound());
        grade(teacher, 5104, 4016, "{\"score\":10}", 409);
    }

    @Test
    void localDemoFixturesAreAvailable() throws Exception {
        mvc.perform(get("/api/v1/courses/1001/questions").session(teacher.session())
                        .param("knowledgePoint", "模拟知识点二"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        mvc.perform(get("/api/v1/quizzes/3002").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(get("/api/v1/quizzes/3002").session(student.session()))
                .andExpect(status().isNotFound());
        // 3003 也是草稿：学生不可见，教师可查看题目和标准答案
        mvc.perform(get("/api/v1/quizzes/3003/questions").session(student.session()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quizzes/3003/questions").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].correctAnswer").value("B"));

        mvc.perform(get("/api/v1/quizzes/3001/questions").session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.correctAnswer != null)]").isEmpty());
        mvc.perform(get("/api/v1/quizzes/3003"))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder write(TestAccounts client, MockHttpServletRequestBuilder builder) {
        return builder.session(client.session()).header("X-CSRF-Token", client.csrf());
    }

    private long createQuestion(String body) throws Exception {
        String response = mvc.perform(write(teacher, post("/api/v1/courses/1001/questions"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data").path("id").asLong();
    }

    private long createQuiz(long courseId, String body) throws Exception {
        String response = mvc.perform(write(teacher, post("/api/v1/courses/" + courseId + "/quizzes"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data").path("id").asLong();
    }

    private void expectBadQuestion(String body) throws Exception {
        mvc.perform(write(teacher, post("/api/v1/courses/1001/questions"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    private void expectBadQuiz(long courseId, String body) throws Exception {
        mvc.perform(write(teacher, post("/api/v1/courses/" + courseId + "/quizzes"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    private void grade(TestAccounts client, long attemptId, long questionId, String body, int expectedStatus)
            throws Exception {
        mvc.perform(write(client, put("/api/v1/attempts/" + attemptId + "/questions/" + questionId + "/grade"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus));
    }

    /** 通过 F 的组卷与发布接口创建一份含 4014/4015/4016 的已发布测验。 */
    private long publishedQuiz() throws Exception {
        long id = createQuiz(1001, """
                {"title":"1.3.4 批改联调测验","requirements":"联调","chapterId":1101,"maxAttempts":1,
                 "questions":[{"questionId":4014,"points":30},{"questionId":4015,"points":20},
                              {"questionId":4016,"points":50}]}
                """);
        mvc.perform(write(teacher, post("/api/v1/quizzes/" + id + "/publish")))
                .andExpect(status().isOk());
        return id;
    }

    private void seedSubmittedAttempt(long quizId) {
        db.update("""
                INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status, submitted_at)
                VALUES (5103, ?, 101, 1, 'SUBMITTED', CURRENT_TIMESTAMP)
                """, quizId);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, 4014, 'B', 30.00, 30.00)
                """, quizId);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, 4015, 'TRUE', 20.00, 0.00)
                """, quizId);
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, 4016, '这是 1.3.4.6 的模拟作答。', 50.00, NULL)
                """, quizId);
    }

    /** 对照课程 9901：教师 990 授课，包含已发布测验 3901 和题目 4990，教师 2 不是成员。 */
    private long foreignCourseFixtures() {
        db.update("INSERT INTO users (id, login_name, display_name, role, status) "
                + "VALUES (990, 'other-teacher', '其他教师', 'TEACHER', 'ACTIVE')");
        db.update("INSERT INTO courses (id, title, description, status) "
                + "VALUES (9901, '对照课程', '仅用于越权测试', 'ACTIVE')");
        db.update("INSERT INTO course_members (course_id, user_id, responsibility) "
                + "VALUES (9901, 990, '授课')");
        db.update("""
                INSERT INTO questions (id, course_id, chapter_id, teacher_id, type, knowledge_point,
                                       difficulty, content, options_json, correct_answer)
                VALUES (4990, 9901, NULL, 990, 'TRUE_FALSE', '对照知识点', 'EASY', '对照题', NULL, 'TRUE')
                """);
        db.update("""
                INSERT INTO quizzes (id, course_id, chapter_id, teacher_id, title, requirements,
                                     status, max_attempts, published_at)
                VALUES (3901, 9901, NULL, 990, '对照测验', '说明', 'PUBLISHED', 1, CURRENT_TIMESTAMP)
                """);
        return 4990;
    }
}
