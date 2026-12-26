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
import java.util.List;
import java.util.Map;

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
    void onlyTheCurrentDraftCanBeEditedAndPublished() throws Exception {
        String initial = quizBody("初稿", List.of(Map.of("questionId",4001,"points",20)));
        String updated = quizBody("修改稿", List.of(Map.of("questionId",4002,"points",30)));
        String path = "/api/v1/quizzes/" + createQuiz(1001, initial);
        String revision = "X-Draft-Revision";
        mvc.perform(write(student,put(path)).header(revision,0)
                .contentType(MediaType.APPLICATION_JSON).content(updated)).andExpect(status().isForbidden());
        mvc.perform(put(path).session(teacher.session()).header(revision,0)
                .contentType(MediaType.APPLICATION_JSON).content(updated)).andExpect(status().isForbidden());
        mvc.perform(write(teacher,put(path)).header(revision,0)
                .contentType(MediaType.APPLICATION_JSON).content(updated)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.title").value("修改稿"))
                .andExpect(jsonPath("$.data.totalPoints").value(30))
                .andExpect(jsonPath("$.data.revision").value(1));
        mvc.perform(get(path+"/questions").session(student.session())).andExpect(status().isNotFound());
        mvc.perform(write(teacher,put(path)).header(revision,0)
                .contentType(MediaType.APPLICATION_JSON).content(initial)).andExpect(status().isConflict());
        mvc.perform(write(teacher,post(path+"/publish")).header(revision,0)).andExpect(status().isConflict());
        mvc.perform(write(teacher,post(path+"/publish")).header(revision,1)).andExpect(status().isOk());
        mvc.perform(write(teacher,put(path)).header(revision,1)
                .contentType(MediaType.APPLICATION_JSON).content(initial)).andExpect(status().isConflict());
        mvc.perform(get(path+"/questions").session(student.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].questionId").value(4002))
                .andExpect(jsonPath("$.data[0].correctAnswer").doesNotExist());
    }

    @Test
    void singleChoiceOptionsMustFitTheAnswerAlphabet() throws Exception {
        var options = java.util.stream.IntStream.rangeClosed(1, 27).mapToObj(i -> "选项" + i).toList();
        var valid = Map.of("type", "SINGLE", "knowledgePoint", "边界", "difficulty", "EASY",
                "content", "选择最后一项", "options", options.subList(0, 26), "correctAnswer", "Z");
        long id = createQuestion(json.writeValueAsString(valid));
        mvc.perform(patch("/api/v1/questions/" + id).session(teacher.session())
                        .header("X-CSRF-Token", teacher.csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("options", options, "correctAnswer", "["))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/courses/1001/questions").session(teacher.session())
                        .header("X-CSRF-Token", teacher.csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("type", "SINGLE", "knowledgePoint", "边界",
                                "difficulty", "EASY", "content", "选项过多", "options", options, "correctAnswer", "A"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void existingDraftWithUnsupportedOptionsCannotBePublished() throws Exception {
        long id = createQuiz(1001, quizBody("旧草稿", List.of(Map.of("questionId", 4001, "points", 20))));
        var options = java.util.stream.IntStream.rangeClosed(1, 27).mapToObj(i -> "选项" + i).toList();
        db.update("UPDATE quiz_questions SET options_json=?,correct_answer='[' WHERE quiz_id=?",
                json.writeValueAsString(options), id);
        mvc.perform(write(teacher, post("/api/v1/quizzes/" + id + "/publish")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/quizzes/" + id).session(student.session())).andExpect(status().isNotFound());
    }

    @Test
    void textLimitsApplyToStoredUtf8IncludingEncodedOptions() throws Exception {
        String limit = "中".repeat(21845);
        long question = createShort(limit, "长度");
        expectBadQuestion(json.writeValueAsString(Map.of("type", "SHORT", "knowledgePoint", "长度",
                "difficulty", "EASY", "content", limit + "a")));
        expectBadQuestion(json.writeValueAsString(Map.of("type", "SINGLE", "knowledgePoint", "长度",
                "difficulty", "EASY", "content", "选项长度", "options", List.of("一", limit), "correctAnswer", "A")));
        var items = List.of(Map.of("questionId", question, "points", 20));
        createQuiz(1001, json.writeValueAsString(Map.of("title", "边界", "requirements", limit, "questions", items)));
        expectBadQuiz(1001, json.writeValueAsString(Map.of("title", "超长", "requirements", limit + "字", "questions", items)));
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
        long single = createSingle("组卷单选题", "组卷知识点");
        long judge = createJudge("组卷判断题", "组卷知识点");
        long shortQ = createShort("组卷简答题", "组卷知识点");
        long quizId = createQuiz(1001, quizBody("1.3.4 模拟组卷", List.of(
                Map.of("questionId", single, "points", 30),
                Map.of("questionId", judge, "points", 20),
                Map.of("questionId", shortQ, "points", 50))));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'CREATE' "
                + "AND target_type = 'QUIZ' AND target_id = ?", Long.class, quizId)).isOne();

        mvc.perform(get("/api/v1/quizzes/" + quizId).session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.totalPoints").value(100.0))
                .andExpect(jsonPath("$.data.questionCount").value(3))
                .andExpect(jsonPath("$.data.maxAttempts").value(1));

        expectBadQuiz(1001, quizBody("重复题", List.of(
                Map.of("questionId", single, "points", 10),
                Map.of("questionId", single, "points", 20))));
        expectBadQuiz(1001, quizBody("零分题", List.of(
                Map.of("questionId", single, "points", 0))));
        expectBadQuiz(1001, quizBody("超上限分值", List.of(
                Map.of("questionId", single, "points", 100000))));
        expectBadQuiz(1001, quizBody("三位小数", List.of(
                Map.of("questionId", single, "points", 10.123))));
        long otherCourseQuestion = createQuestion(1002, """
                {"type":"SINGLE","knowledgePoint":"实践知识点","difficulty":"EASY","content":"实践课单选题",
                 "options":["选项一","选项二"],"correctAnswer":"A"}
                """);
        expectBadQuiz(1001, quizBody("跨课程题目", List.of(
                Map.of("questionId", otherCourseQuestion, "points", 10))));

        String valid = quizBody("缺少令牌", List.of(Map.of("questionId", single, "points", 10)));
        mvc.perform(post("/api/v1/courses/1001/quizzes").session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/courses/1001/quizzes")
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isUnauthorized());

        mvc.perform(write(student, post("/api/v1/courses/1001/quizzes"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quizBody("学生不能组卷", List.of(Map.of("questionId", single, "points", 10)))))
                .andExpect(status().isForbidden());

        // 组卷时复制快照，之后修改题库不影响已建试卷
        db.update("UPDATE questions SET content = '修改后的题库题干' WHERE id = ?", single);
        mvc.perform(get("/api/v1/quizzes/" + quizId + "/questions").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value("组卷单选题"))
                .andExpect(jsonPath("$.data[0].correctAnswer").value("A"));
    }

    @Test
    void publishHidesDraftAndHidesAnswersFromStudents() throws Exception {
        long single = createSingle("发布单选题", "发布知识点");
        long judge = createJudge("发布判断题", "发布知识点");
        long shortQ = createShort("发布简答题", "发布知识点");
        long quizId = createQuiz(1001, quizBody("1.3.4 模拟发布", List.of(
                Map.of("questionId", single, "points", 30),
                Map.of("questionId", judge, "points", 20),
                Map.of("questionId", shortQ, "points", 50))));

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
                .andExpect(jsonPath("$.data[0].content").value("发布单选题"))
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
        PublishedQuiz quiz = publishedQuiz();
        seedSubmittedAttempt(quiz);

        mvc.perform(get("/api/v1/quizzes/" + quiz.quizId() + "/attempts").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(5103))
                .andExpect(jsonPath("$.data[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data[0].pendingCount").value(1))
                .andExpect(jsonPath("$.data[0].totalScore").value(30.0));

        mvc.perform(get("/api/v1/quizzes/" + quiz.quizId() + "/attempts/5103").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answers.length()").value(3))
                .andExpect(jsonPath("$.data.answers[2].type").value("SHORT"))
                .andExpect(jsonPath("$.data.answers[2].score").doesNotExist());

        mvc.perform(put("/api/v1/attempts/5103/questions/" + quiz.shortId() + "/grade").session(teacher.session())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":40}"))
                .andExpect(status().isForbidden());
        grade(student, 5103, quiz.shortId(), "{\"score\":40}", 403);
        grade(teacher, 5103, quiz.shortId(), "{\"score\":51,\"feedback\":\"超分\"}", 400);
        grade(teacher, 5103, quiz.shortId(), "{\"score\":-1}", 400);
        grade(teacher, 5103, quiz.singleId(), "{\"score\":10}", 400);
        grade(teacher, 5103, quiz.shortId(), "{\"score\":40,\"feedback\":\"" + "长".repeat(20001) + "\"}", 400);

        mvc.perform(write(teacher, put("/api/v1/attempts/5103/questions/" + quiz.shortId() + "/grade"))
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
        grade(teacher, 5103, quiz.shortId(), "{\"score\":35,\"feedback\":\"改分\"}", 200);
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5103",
                BigDecimal.class)).isEqualByComparingTo("65");
        grade(teacher, 5103, quiz.shortId(), "{\"score\":40,\"feedback\":\"模拟评语\"}", 200);
        assertThat(db.queryForObject("SELECT SUM(score) FROM answers WHERE attempt_id = 5103",
                BigDecimal.class)).isEqualByComparingTo("70");

        mvc.perform(get("/api/v1/quizzes/" + quiz.quizId() + "/attempts/5103").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.answers[2].score").value(40.0))
                .andExpect(jsonPath("$.data.answers[2].feedback").value("模拟评语"));

        // 与 H 的只读成绩接口对接：批完后按答卷编号读到 70 分
        db.update("INSERT INTO grade_publications (quiz_id, published_by, published_at) "
                + "VALUES (?, 2, CURRENT_TIMESTAMP)", quiz.quizId());
        mvc.perform(get("/api/v1/me/grades/5103").session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalScore").value(70.0));
        mvc.perform(get("/api/v1/me/grades/5103").session(studentB.session()))
                .andExpect(status().isNotFound());

        // 成绩发布后由 G 的逻辑拒绝改分
        mvc.perform(write(teacher, put("/api/v1/attempts/5103/questions/" + quiz.shortId() + "/grade"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":30,\"feedback\":\"发布后改分\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message", containsString("成绩已发布")));
        assertThat(db.queryForObject("SELECT score FROM answers WHERE attempt_id = 5103 AND question_id = ?",
                BigDecimal.class, quiz.shortId())).isEqualByComparingTo("40");
    }

    @Test
    void draftAttemptsAreHiddenAndCannotBeGraded() throws Exception {
        PublishedQuiz quiz = publishedQuiz();
        db.update("""
                INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status)
                VALUES (5104, ?, 102, 1, 'DRAFT')
                """, quiz.quizId());

        mvc.perform(get("/api/v1/quizzes/" + quiz.quizId() + "/attempts").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/v1/quizzes/" + quiz.quizId() + "/attempts/5104").session(teacher.session()))
                .andExpect(status().isNotFound());
        grade(teacher, 5104, quiz.shortId(), "{\"score\":10}", 409);
    }

    @Test
    void localFixturesKeepOnlyBaselineQuestionsAndQuiz() throws Exception {
        // 后加的 F 演示题目和演示测验已删除，只保留初始基准 4001-4003 与测验 3001
        mvc.perform(get("/api/v1/courses/1001/questions").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[*].id", hasItem(4001)))
                .andExpect(jsonPath("$.data[*].id", hasItem(4002)))
                .andExpect(jsonPath("$.data[*].id", hasItem(4003)));
        mvc.perform(get("/api/v1/courses/1001/quizzes").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(3001));

        mvc.perform(get("/api/v1/quizzes/3001").session(teacher.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        mvc.perform(get("/api/v1/quizzes/3001/questions").session(student.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.correctAnswer != null)]").isEmpty());
        mvc.perform(get("/api/v1/quizzes/3001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void multipleAndFillAreCheckedFromThePublishedSnapshotIncludingPractice() throws Exception {
        String multi = """
                {"type":"MULTIPLE","difficulty":"EASY","knowledgePoint":"范围","content":"选择工作分解的用途",
                 "options":["分配责任","跳过测试","估算工作量"],"correctAnswer":"C,A"}
                """;
        String fill = """
                {"type":"FILL","difficulty":"MEDIUM","knowledgePoint":"范围","content":"工作分解结构简称____",
                 "correctAnswer":"WBS\\nWork Breakdown Structure"}
                """;
        for (String key : List.of("C", "A,A", "A,D", "A,,C", " ")) {
            expectBadQuestion(multi.replace("C,A", key));
        }
        expectBadQuestion(fill.replace("WBS\\nWork Breakdown Structure"," "));
        long m = createQuestion(multi);
        long f = createQuestion(fill);
        String quiz = "/api/v1/quizzes/" + createQuiz(1001, quizBody("范围自测",List.of(
                Map.of("questionId",m,"points",60),Map.of("questionId",f,"points",40))));
        mvc.perform(write(teacher,post(quiz+"/publish"))).andExpect(status().isOk());
        mvc.perform(write(teacher,patch("/api/v1/questions/"+f)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"correctAnswer\":\"修改后的答案\"}")).andExpect(status().isOk());
        mvc.perform(get(quiz+"/questions").session(student.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].type").value("MULTIPLE"))
                .andExpect(jsonPath("$.data[1].type").value("FILL"))
                .andExpect(jsonPath("$.data[0].correctAnswer").doesNotExist())
                .andExpect(jsonPath("$.data[1].correctAnswer").doesNotExist());
        long a = submitPair(student,quiz,m,f,"C,A","  ｗＢｓ　");
        long b = submitPair(studentB,quiz,m,f,"A","WB");
        mvc.perform(get("/api/v1/me/grades/"+b+"/mistakes").session(studentB.session()))
                .andExpect(status().isNotFound());
        mvc.perform(write(teacher,post(quiz+"/grades/publish"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/me/grades/"+a).session(student.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalScore").value(100));
        mvc.perform(get("/api/v1/me/grades/"+b+"/mistakes").session(studentB.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].correctAnswer").value("A,C"))
                .andExpect(jsonPath("$.data[1].correctAnswer").value("WBS\nWork Breakdown Structure"));
        for (var practice : Map.of(m,"A,C",f,"work breakdown structure").entrySet()) {
            mvc.perform(write(studentB,post("/api/v1/me/wrong-questions/"+practice.getKey()+"/practice"))
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("answerText",practice.getValue()))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.correct").value(true));
        }
        mvc.perform(get("/api/v1/me/grades/"+b).session(studentB.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalScore").value(0));
    }

    private long submitPair(TestAccounts actor,String quiz,long multi,long fill,String selected,String typed) throws Exception {
        var start = mvc.perform(write(actor,post(quiz+"/attempts"))).andExpect(status().isOk())
                .andReturn().getResponse();
        long id = json.readTree(start.getContentAsByteArray()).path("data").path("id").asLong();
        String path = "/api/v1/me/attempts/"+id;
        String revision = "X-Draft-Revision";
        for (String invalid : List.of("A,A","A,D")) {
            var body = Map.of("answers",List.of(Map.of("questionId",multi,"answerText",invalid)));
            mvc.perform(write(actor,put(path+"/answers")).header(revision,0).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(body))).andExpect(status().isBadRequest());
        }
        var body = Map.of("answers",List.of(Map.of("questionId",multi,"answerText",selected),
                Map.of("questionId",fill,"answerText",typed)));
        mvc.perform(write(actor,put(path+"/answers")).header(revision,0).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body))).andExpect(status().isOk());
        mvc.perform(get(path+"/paper").session(actor.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions[1].answerText").value(typed));
        mvc.perform(write(actor,post(path+"/submit")).header(revision,1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("GRADED"));
        return id;
    }

    private MockHttpServletRequestBuilder write(TestAccounts client, MockHttpServletRequestBuilder builder) {
        return builder.session(client.session()).header("X-CSRF-Token", client.csrf());
    }

    private long createQuestion(long courseId, String body) throws Exception {
        String response = mvc.perform(write(teacher, post("/api/v1/courses/" + courseId + "/questions"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data").path("id").asLong();
    }

    private long createQuestion(String body) throws Exception {
        return createQuestion(1001, body);
    }

    private long createSingle(String content, String knowledgePoint) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "chapterId", 1101,
                "type", "SINGLE",
                "knowledgePoint", knowledgePoint,
                "difficulty", "EASY",
                "content", content,
                "options", List.of("选项一", "选项二", "选项三", "选项四"),
                "correctAnswer", "A"));
        return createQuestion(body);
    }

    private long createJudge(String content, String knowledgePoint) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "chapterId", 1101,
                "type", "TRUE_FALSE",
                "knowledgePoint", knowledgePoint,
                "difficulty", "MEDIUM",
                "content", content,
                "correctAnswer", "TRUE"));
        return createQuestion(body);
    }

    private long createShort(String content, String knowledgePoint) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "chapterId", 1101,
                "type", "SHORT",
                "knowledgePoint", knowledgePoint,
                "difficulty", "HARD",
                "content", content));
        return createQuestion(body);
    }

    private String quizBody(String title, List<Map<String, Object>> questions) throws Exception {
        return json.writeValueAsString(Map.of(
                "title", title,
                "requirements", "模拟要求",
                "chapterId", 1101,
                "maxAttempts", 1,
                "questions", questions));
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

    private record PublishedQuiz(long quizId, long singleId, long judgeId, long shortId) {
    }

    /** 通过 F 的组卷与发布接口创建一份含单选 30 分、判断 20 分、简答 50 分的已发布测验。 */
    private PublishedQuiz publishedQuiz() throws Exception {
        long single = createSingle("批改联调单选题", "批改联调知识点");
        long judge = createJudge("批改联调判断题", "批改联调知识点");
        long shortQ = createShort("批改联调简答题", "批改联调知识点");
        long quizId = createQuiz(1001, quizBody("1.3.4 批改联调测验", List.of(
                Map.of("questionId", single, "points", 30),
                Map.of("questionId", judge, "points", 20),
                Map.of("questionId", shortQ, "points", 50))));
        mvc.perform(write(teacher, post("/api/v1/quizzes/" + quizId + "/publish")))
                .andExpect(status().isOk());
        return new PublishedQuiz(quizId, single, judge, shortQ);
    }

    private void seedSubmittedAttempt(PublishedQuiz quiz) {
        db.update("""
                INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status, submitted_at)
                VALUES (5103, ?, 101, 1, 'SUBMITTED', CURRENT_TIMESTAMP)
                """, quiz.quizId());
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, ?, 'A', 30.00, 30.00)
                """, quiz.quizId(), quiz.singleId());
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, ?, 'TRUE', 20.00, 0.00)
                """, quiz.quizId(), quiz.judgeId());
        db.update("""
                INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score)
                VALUES (5103, ?, ?, '这是联调简答题的模拟作答。', 50.00, NULL)
                """, quiz.quizId(), quiz.shortId());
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
