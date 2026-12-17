package cn.spm.learning.attempts;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:g-concurrency;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Import(AttemptWorkflowTest.IdentityConfiguration.class)
class AttemptConcurrencyTest {
    @Autowired AttemptService service;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;

    @Test void fiftyStudentsSubmitDistinctAnswersAtOnce() throws Exception {
        db.update("""
                INSERT INTO quizzes (id, course_id, teacher_id, title, requirements, status, max_attempts, published_at)
                VALUES (7002, 1001, 2, '多人并发测验', '单选、判断、简答', 'PUBLISHED', 1, CURRENT_TIMESTAMP)
                """);
        db.update("""
                INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type,
                    knowledge_point, difficulty, content, options_json, correct_answer)
                SELECT 7002, question_id, course_id, position_no, points, type, knowledge_point, difficulty,
                    content, options_json, correct_answer FROM quiz_questions WHERE quiz_id = 3001
                """);
        int count = 50;
        var ready = new CyclicBarrier(count);
        var calls = new java.util.ArrayList<Callable<Long>>();
        for (long student = 8001; student <= 8000 + count; student++) {
            long user = student;
            db.update("""
                    INSERT INTO users (id, login_name, display_name, role, status)
                    VALUES (?, ?, ?, 'STUDENT', 'ACTIVE')
                    """, user, "test-" + user, "模拟学生" + user);
            db.update("INSERT INTO course_members (course_id, user_id) VALUES (1001, ?)", user);
            calls.add(() -> {
                AttemptWorkflowTest.USER.set(user);
                try {
                    var login = http.perform(get("/api/v1/me/attempts/security")).andExpect(status().isOk()).andReturn();
                    var session = (MockHttpSession) login.getRequest().getSession(false);
                    String csrf = json.readTree(login.getResponse().getContentAsByteArray()).at("/data/csrfToken").asText();
                    long id = service.start(7002).id();
                    service.save(id, new AttemptModels.SaveAnswers(List.of(
                            new AttemptModels.AnswerInput(4001, "A"),
                            new AttemptModels.AnswerInput(4002, user % 2 == 0 ? "TRUE" : "FALSE"),
                            new AttemptModels.AnswerInput(4003, "工作包-" + user))));
                    ready.await(25, TimeUnit.SECONDS);
                    long start = System.nanoTime();
                    http.perform(post("/api/v1/me/attempts/{id}/submit", id).session(session)
                                    .header("X-CSRF-Token", csrf))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id))
                            .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
                    long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    System.out.printf("quiz=7002 student=%d attempt=%d status=200 elapsedMs=%d%n", user, id, millis);
                    return millis;
                } finally {
                    AttemptWorkflowTest.USER.remove();
                }
            });
        }
        try (var pool = Executors.newFixedThreadPool(count)) {
            long total = 0;
            for (var result : pool.invokeAll(calls, 45, TimeUnit.SECONDS)) total += result.get();
            System.out.printf("quiz=7002 submissions=%d meanMs=%.2f%n", count, total / (double) count);
        }
        var rows = db.queryForList("""
                SELECT a.student_id, SUM(s.score) AS score, MAX(CASE WHEN s.question_id = 4003 THEN s.answer_text END) AS reply
                FROM attempts a JOIN answers s ON a.id = s.attempt_id
                WHERE a.quiz_id = 7002 GROUP BY a.id, a.student_id
                HAVING COUNT(*) = 3 AND COUNT(s.score) = 2 ORDER BY a.student_id
                """);
        assertThat(rows).hasSize(count);
        for (int i = 0; i < count; i++) {
            long user = 8001L + i;
            assertThat(rows.get(i).get("student_id")).isEqualTo(user);
            assertThat(rows.get(i).get("reply")).isEqualTo("工作包-" + user);
            assertThat(((Number) rows.get(i).get("score")).intValue()).isEqualTo(user % 2 == 0 ? 50 : 30);
        }
    }

    @Test void concurrentStartSubmitAndWrongBookKeepOneRecord() throws Exception {
        db.update("""
                INSERT INTO quizzes (id, course_id, teacher_id, title, requirements, status, max_attempts, published_at)
                VALUES (7001, 1001, 2, '并发专用卷', '判断题', 'PUBLISHED', 1, CURRENT_TIMESTAMP)
                """);
        db.update("""
                INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type,
                    knowledge_point, difficulty, content, options_json, correct_answer)
                SELECT 7001, question_id, course_id, 1, points, type, knowledge_point, difficulty,
                    content, options_json, correct_answer FROM quiz_questions WHERE quiz_id = 3001 AND question_id = 4002
                """);
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Callable<Long>> starts = IntStream.range(0, 12).mapToObj(i -> (Callable<Long>) () -> service.start(7001).id()).toList();
            var results = pool.invokeAll(starts, 15, TimeUnit.SECONDS);
            long id = results.getFirst().get();
            for (var result : results) assertThat(result.get()).isEqualTo(id);
            var answers = List.of(new AttemptModels.AnswerInput(4002, "FALSE"));
            service.save(id, new AttemptModels.SaveAnswers(answers));
            List<Callable<Long>> submits = IntStream.range(0, 12).mapToObj(i -> (Callable<Long>) () -> service.submit(id).id()).toList();
            for (var result : pool.invokeAll(submits, 15, TimeUnit.SECONDS)) assertThat(result.get()).isEqualTo(id);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM attempts WHERE quiz_id = 7001", Integer.class)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM answers WHERE attempt_id = ?", Integer.class, id)).isEqualTo(1);
            db.update("DELETE FROM wrong_questions WHERE student_id = 101");
            db.update("INSERT INTO grade_publications (quiz_id, published_by) VALUES (7001, 2)");
            List<Callable<Integer>> collects = IntStream.range(0, 8).mapToObj(i -> (Callable<Integer>) () -> service.wrongQuestions().size()).toList();
            for (var result : pool.invokeAll(collects, 15, TimeUnit.SECONDS)) assertThat(result.get()).isEqualTo(1);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM wrong_questions WHERE student_id = 101", Integer.class)).isEqualTo(1);
        }
    }
}
