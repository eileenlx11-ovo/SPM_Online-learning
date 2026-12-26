package cn.spm.learning.grades;

import cn.spm.learning.TestAccounts;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:grades;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class GradeTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    private TestAccounts admin, teacher;
    private MockHttpSession session;
    static final String MINE="/api/v1/me/grades", REPORT="/api/v1/quizzes/3001/grades";

    @BeforeEach
    void login() throws Exception {
        admin = TestAccounts.admin(http);
        teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        session = teacher.session();
    }

    private String token() { return teacher.csrf(); }

    @Test
    void reviewOnlyMyPublishedObjectiveMistakesFromTheOriginalPaper() throws Exception {
        String path = MINE + "/5001/mistakes";
        http.perform(get(path)).andExpect(status().isUnauthorized());
        http.perform(get(path).session(session)).andExpect(status().isForbidden());
        var a = admin.resetAndLogin(http,101,"demo-a").session();
        var b = admin.resetAndLogin(http,102,"demo-b").session();
        http.perform(get(path).session(b)).andExpect(status().isNotFound());
        http.perform(get(MINE+"/5002/mistakes").session(b)).andExpect(jsonPath("$.data").isEmpty());
        db.update("UPDATE questions SET correct_answer='FALSE' WHERE id=4002");
        http.perform(get(path).session(a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].positionNo").value(2))
                .andExpect(jsonPath("$.data[0].answerText").value("FALSE"))
                .andExpect(jsonPath("$.data[0].correctAnswer").value("TRUE"));
        db.update("UPDATE answers SET answer_text='B',score=0 WHERE attempt_id=5001 AND question_id=4001");
        http.perform(get(path).session(a)).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].options[0]").value("工作包"));
        db.update("UPDATE answers SET score=NULL WHERE attempt_id=5001 AND question_id=4003");
        http.perform(get(path).session(a)).andExpect(status().isNotFound());
        db.update("UPDATE answers SET score=0 WHERE attempt_id=5001 AND question_id=4003");
        db.update("DELETE FROM grade_publications WHERE quiz_id=3001");
        http.perform(get(path).session(a)).andExpect(status().isNotFound());
    }

    @Test
    void learningIsVisibleOnlyToCourseTeachersEvenWithoutQuizzes() throws Exception {
        String path="/api/v1/courses/1002/learning";
        http.perform(get("/api/v1/grades/context").session(session))
                .andExpect(jsonPath("$.data.quizzes[0].submittedCount").value(2))
                .andExpect(jsonPath("$.data.quizzes[0].pendingCount").value(0));
        http.perform(get(path).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.students.length()").value(2))
                .andExpect(jsonPath("$.data.chapters").isEmpty());
        http.perform(get("/api/v1/courses/1001/learning").session(session))
                .andExpect(jsonPath("$.data.chapters[0].completed").value(1))
                .andExpect(jsonPath("$.data.homework[0].score").value(86));
        http.perform(get(path).session(admin.resetAndLogin(http,101,"demo-a").session()))
                .andExpect(status().isForbidden());
        db.update("DELETE FROM course_members WHERE user_id=2 AND course_id=1002");
        http.perform(get(path).session(session)).andExpect(status().isNotFound());
    }

    @Test
    void personalFeedbackAndPermissions() throws Exception {
        session = admin.resetAndLogin(http,101,"demo-a").session();
        http.perform(get(MINE+"/5001").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalScore").value(70))
                .andExpect(jsonPath("$.data.items[1].score").value(0))
                .andExpect(jsonPath("$.data.items[2].feedback").value("还需要明确交付物和验收标准。"))
                .andExpect(jsonPath("$.data.items[0].correctAnswer").doesNotExist());
        http.perform(get(MINE+"/5002").session(session)).andExpect(status().isNotFound());
        http.perform(get(MINE+"/0").session(session)).andExpect(status().isBadRequest());
        http.perform(get(REPORT).session(session)).andExpect(status().isForbidden());
        http.perform(get(REPORT+".csv").session(session)).andExpect(status().isForbidden());
        http.perform(post(REPORT+"/publish").session(session)).andExpect(status().isForbidden());
        session = admin.resetAndLogin(http,102,"demo-b").session();
        http.perform(get(MINE).session(session)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].totalScore").value(100));
        session = new MockHttpSession();
        http.perform(get(MINE).session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void reportAndCsvAgree() throws Exception {
        http.perform(get(REPORT).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitted").value(2))
                .andExpect(jsonPath("$.data.average").value(85))
                .andExpect(jsonPath("$.data.chapters[0].completed").value(1))
                .andExpect(jsonPath("$.data.homework[0].score").value(86))
                .andExpect(jsonPath("$.data.grades[0].totalScore").value(70))
                .andExpect(jsonPath("$.data.grades[1].totalScore").value(100));
        String csv=http.perform(get(REPORT+".csv").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.lines().toList()).hasSize(3);
        assertThat(csv).startsWith("\uFEFF测验").contains("学生甲","学生乙",
                ",30.00,0.00,40.00,70.00\r\n",",30.00,20.00,50.00,100.00\r\n");
    }

    @Test
    void missingAndZeroAreDifferent() throws Exception {
        db.update("DELETE FROM submissions WHERE id=2101");
        db.update("UPDATE submissions SET score=0 WHERE id=2102");
        db.update("UPDATE learning_progress SET completed=true");
        http.perform(get(REPORT).session(session)).andExpect(jsonPath("$.data.homework[0].submissionId").isEmpty())
                .andExpect(jsonPath("$.data.homework[1].score").value(0))
                .andExpect(jsonPath("$.data.chapters[0].completed").value(2));
    }

    @Test
    void blockPendingThenPublishOnce() throws Exception {
        var token=token();
        db.update("DELETE FROM grade_publications");
        db.update("UPDATE answers SET score=NULL WHERE attempt_id=5002 AND question_id=4003");
        http.perform(post(REPORT+"/publish").session(session)).andExpect(status().isForbidden());
        http.perform(post(REPORT+"/publish").session(session).header("X-CSRF-Token",token))
                .andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM grade_publications",Integer.class)).isZero();
        session = admin.resetAndLogin(http,101,"demo-a").session();
        http.perform(get(MINE).session(session)).andExpect(jsonPath("$.data").isEmpty());
        session = teacher.session();
        db.update("UPDATE answers SET score=50 WHERE attempt_id=5002 AND question_id=4003");
        for(int i=0;i<2;i++) http.perform(post(REPORT+"/publish").session(session).header("X-CSRF-Token",token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.quizId").value(3001));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM grade_publications",Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE target_type='GRADE' AND target_id=3001 AND action='PUBLISH'",Integer.class)).isOne();
        session = admin.resetAndLogin(http,102,"demo-b").session();
        http.perform(get(MINE+"/5002").session(session)).andExpect(jsonPath("$.data.totalScore").value(100));
    }

    @Test
    void twoQuizzesAndCourseIsolation() throws Exception {
        db.update("""
                INSERT INTO quizzes(id,course_id,teacher_id,title,requirements,status,published_at)
                VALUES (3002,1001,2,'范围复习','复习','PUBLISHED','2026-01-14 08:00:00')
                """);
        db.update("""
                INSERT INTO quiz_questions(quiz_id,question_id,course_id,position_no,points,type,
                    knowledge_point,difficulty,content,correct_answer)
                SELECT 3002,question_id,course_id,1,points,type,knowledge_point,difficulty,content,correct_answer
                FROM quiz_questions WHERE quiz_id=3001 AND question_id=4002
                """);
        db.update("""
                INSERT INTO attempts(id,quiz_id,student_id,status,submitted_at,graded_at)
                VALUES(5003,3002,101,'GRADED','2026-01-14 09:00:00','2026-01-14 09:01:00')
                """);
        db.update("INSERT INTO answers(attempt_id,quiz_id,question_id,points,score) VALUES(5003,3002,4002,20,0)");
        http.perform(post("/api/v1/quizzes/3002/grades/publish").session(session).header("X-CSRF-Token",token()))
                .andExpect(status().isOk());
        session = admin.resetAndLogin(http,101,"demo-a").session();
        http.perform(get(MINE).session(session)).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].courseId").value(1001))
                .andExpect(jsonPath("$.data[0].title").value("范围复习"))
                .andExpect(jsonPath("$.data[0].totalScore").value(0))
                .andExpect(jsonPath("$.data[1].title").value("工作分解结构"))
                .andExpect(jsonPath("$.data[1].publishedAt").value("2026-01-13T10:00:00Z"));
        db.update("DELETE FROM course_members WHERE user_id=101 AND course_id=1001");
        http.perform(get(MINE+"/5001/mistakes").session(session)).andExpect(status().isNotFound());
        http.perform(get(MINE).session(session)).andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void removedStudentCannotLeaveAFrozenUnmarkedAttempt() throws Exception {
        db.update("DELETE FROM grade_publications WHERE quiz_id=3001");
        db.update("UPDATE attempts SET status='SUBMITTED',graded_at=NULL WHERE id=5001");
        db.update("UPDATE answers SET score=NULL WHERE attempt_id=5001 AND question_id=4003");
        db.update("DELETE FROM course_members WHERE user_id=101 AND course_id=1001");
        http.perform(post(REPORT+"/publish").session(session).header("X-CSRF-Token",token()))
                .andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM grade_publications",Integer.class)).isZero();
        http.perform(get(REPORT).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.grades.length()").value(1))
                .andExpect(jsonPath("$.data.grades[0].studentId").value(102))
                .andExpect(jsonPath("$.data.pending").value(0))
                .andExpect(jsonPath("$.data.gradingComplete").value(false));
        http.perform(get(REPORT+".csv").session(session)).andExpect(status().isConflict());

        db.update("UPDATE attempts SET status='GRADED',graded_at=CURRENT_TIMESTAMP WHERE id=5001");
        http.perform(post(REPORT+"/publish").session(session).header("X-CSRF-Token",token()))
                .andExpect(status().isConflict());
        db.update("UPDATE answers SET score=0 WHERE attempt_id=5001 AND question_id=4003");
        http.perform(get(REPORT).session(session)).andExpect(jsonPath("$.data.gradingComplete").value(true));
        http.perform(post(REPORT+"/publish").session(session).header("X-CSRF-Token",token()))
                .andExpect(status().isOk());
        String csv=http.perform(get(REPORT+".csv").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("学生乙").doesNotContain("学生甲");
    }

    @Test
    void rosterControlsReportAndExport() throws Exception {
        db.update("DELETE FROM course_members WHERE user_id=101 AND course_id=1001");
        http.perform(get(REPORT).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitted").value(1))
                .andExpect(jsonPath("$.data.average").value(100))
                .andExpect(jsonPath("$.data.grades.length()").value(1));
        var csv = http.perform(get(REPORT+".csv").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("学生乙").doesNotContain("学生甲");
    }

    @Test
    void noAccessOutsideCourse() throws Exception {
        db.update("INSERT INTO users(id,login_name,display_name,role,status) VALUES(99,'outside','外课教师','TEACHER','ACTIVE')");
        var other = admin.resetAndLogin(http,99,"outside");
        http.perform(get(REPORT).session(other.session())).andExpect(status().isNotFound());
        http.perform(get(REPORT+".csv").session(other.session())).andExpect(status().isNotFound());
        http.perform(post(REPORT+"/publish").session(other.session()).header("X-CSRF-Token",other.csrf()))
                .andExpect(status().isNotFound());
    }
}
