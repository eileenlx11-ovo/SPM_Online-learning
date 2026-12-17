package cn.spm.learning.platform;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:platform;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class PlatformFlowTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired AuditLog audit;
    @Autowired SubmissionGuard guard;
    private TestAccounts admin;
    private static final String COURSES = "/api/v1/courses";
    private static final String LOGS = "/api/v1/admin/audit-logs";
    private static final String COURSE = """
            {"title":"课程实验","description":"课程简介","team":[{"userId":2,"responsibility":"授课"}],
             "studentIds":[101],"chapters":["第一章","第二章"]}
            """;

    @BeforeEach
    void setup() throws Exception {
        admin = TestAccounts.admin(http);
    }

    private JsonNode request(MockHttpServletRequestBuilder builder, String body, int expected) throws Exception {
        builder.session(admin.session()).header("X-CSRF-Token", admin.csrf());
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
        var response = http.perform(builder).andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray()).path("data");
    }

    @Test
    void wbs_1_4_2_1_independentCourses() throws Exception {
        var first = request(post(COURSES), COURSE, 201);
        var second = request(post(COURSES), COURSE, 201);
        long a = first.get("id").asLong(), b = second.get("id").asLong();
        assertThat(a).isPositive().isNotEqualTo(b);
        var chapters = request(get(COURSES + "/" + a + "/chapters"), null, 200);
        assertThat(chapters.get(1).get("title").asText()).isEqualTo("第二章");
        long chapter = chapters.get(0).get("id").asLong();
        var other = request(get(COURSES + "/" + b + "/chapters"), null, 200).get(0).get("id").asLong();
        assertThat(other).isNotEqualTo(chapter);
        db.update("INSERT INTO materials(chapter_id,file_id,title,position_no) VALUES(?,1301,'讲义',1)", chapter);
        db.update("INSERT INTO announcements(course_id,author_id,title,content,status,published_at) VALUES(?,2,'通知','内容','PUBLISHED',CURRENT_TIMESTAMP)",a);
        db.update("INSERT INTO quizzes(course_id,teacher_id,title,requirements,status,published_at) VALUES(?,2,'小测','说明','PUBLISHED',CURRENT_TIMESTAMP)",a);
        http.perform(get(COURSES + "/" + b + "/announcements")).andExpect(jsonPath("$.data").isEmpty());
        http.perform(get(COURSES + "/" + a + "/announcements")).andExpect(jsonPath("$.data[0].title").value("通知"));
        var student = admin.resetAndLogin(http,101,"demo-a");
        http.perform(get("/api/v1/chapters/{id}/materials", other).session(student.session()))
                .andExpect(jsonPath("$.data").isEmpty());
        http.perform(get("/api/v1/chapters/{id}/materials", chapter).session(student.session()))
                .andExpect(jsonPath("$.data[0].title").value("讲义"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM quizzes WHERE course_id=?", Integer.class,b)).isZero();
        var outsider = admin.resetAndLogin(http,102,"demo-b");
        long quiz = db.queryForObject("SELECT id FROM quizzes WHERE course_id=?", Long.class,a);
        http.perform(get("/api/v1/quizzes/{id}",quiz).session(outsider.session())).andExpect(status().isNotFound());
        http.perform(get("/api/v1/quizzes/{id}",quiz).session(student.session())).andExpect(status().isOk());
    }

    @Test
    void wbs_1_4_2_2_publicTeamAndPrivateStudents() throws Exception {
        request(patch(COURSES + "/1001"), """
                {"title":"新课程","description":"新简介","team":[{"userId":2,"responsibility":"实验指导"}]}
                """,200);
        http.perform(get(COURSES + "/1001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新课程"))
                .andExpect(jsonPath("$.data.description").value("新简介"))
                .andExpect(jsonPath("$.data.team[0].displayName").value("示例教师"))
                .andExpect(jsonPath("$.data.team[0].responsibility").value("实验指导"))
                .andExpect(jsonPath("$..studentIds").doesNotExist())
                .andExpect(jsonPath("$..loginName").doesNotExist());
        assertThat(request(get("/api/v1/admin/courses/1001"),null,200).path("studentIds").size()).isEqualTo(2);
        assertThat(request(get(COURSES + "/1002"),null,200).path("team").get(0).path("responsibility").asText())
                .isEqualTo("实践指导");
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void invalidEditsDoNotLeavePartialCoursesOrRemoveTeachingHistory() throws Exception {
        for (var invalid : new String[]{COURSE.replace("课程实验"," "),COURSE.replace("userId\":2","userId\":101"),
                COURSE.replace("[101]","[101,101]"),COURSE.replace("[101]","[2]"),COURSE.replace("第二章"," ")}) {
            request(post(COURSES),invalid,400);
        }
        request(patch(COURSES + "/1001"),"{\"title\":\"不能部分成功\",\"team\":[]}",409);
        request(patch(COURSES + "/1001"),"{\"status\":\"WRONG\"}",400);
        assertThat(request(get(COURSES + "/1001"),null,200).path("title").asText()).isEqualTo("项目过程管理");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM courses", Integer.class)).isEqualTo(2);
    }

    @Test
    void wbs_1_4_2_3_archivePreservesPublishedScores() throws Exception {
        var student = admin.resetAndLogin(http,101,"demo-a");
        request(patch(COURSES + "/1001"),"{\"status\":\"ARCHIVED\"}",200);
        http.perform(get(COURSES + "/1001")).andExpect(status().isNotFound());
        http.perform(get(COURSES + "/1001/chapters")).andExpect(status().isNotFound());
        assertThat(request(get(COURSES),null,200).size()).isEqualTo(1);
        assertThat(request(get("/api/v1/admin/courses?status=ARCHIVED"),null,200).get(0).path("id").asLong()).isEqualTo(1001);
        request(patch(COURSES + "/1001"),"{\"status\":\"ACTIVE\"}",409);
        http.perform(get("/api/v1/me/grades/5001").session(student.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalScore").value(70));
    }

    @Test
    void archiveBlocksAssignmentQuizAndDraftWrites() throws Exception {
        guard.assignment(2001);
        guard.quiz(3001);
        guard.attempt(5001);
        request(patch(COURSES + "/1001"),"{\"status\":\"ARCHIVED\"}",200);
        for (Runnable write : new Runnable[]{() -> guard.assignment(2001), () -> guard.quiz(3001), () -> guard.attempt(5001)}) {
            assertThatThrownBy(write::run).isInstanceOf(PlatformException.class).hasMessageContaining("归档");
        }
    }

    @Test
    void wbs_1_4_3_3_and_5_announcementEventsUseTheSharedLog() throws Exception {
        for (var action : List.of(AuditLog.Action.UPDATE, AuditLog.Action.OFFLINE, AuditLog.Action.DELETE)) {
            audit.record(1L,action,AuditLog.Target.ANNOUNCEMENT,1201L,true);
        }
        var first = request(get(LOGS + "?targetType=ANNOUNCEMENT&size=2"), null, 200);
        assertThat(first.path("total").asInt()).isEqualTo(4);
        assertThat(first.at("/items/0/action").asText()).isEqualTo("DELETE");
        assertThat(first.at("/items/1/action").asText()).isEqualTo("OFFLINE");
        assertThat(first.at("/items/1/actorId").asLong()).isEqualTo(1);
        assertThat(first.at("/items/1/targetId").asLong()).isEqualTo(1201);
        var second = request(get(LOGS + "?targetType=ANNOUNCEMENT&size=2&page=2"), null, 200);
        assertThat(second.at("/items/0/action").asText()).isEqualTo("UPDATE");
        assertThat(second.at("/items/1/action").asText()).isEqualTo("PUBLISH");
    }

    @Test
    void chaptersAppendInOrderAndRequireAdmin() throws Exception {
        var chapter = request(post(COURSES + "/1001/chapters"),"{\"title\":\"成本控制\"}",201);
        assertThat(chapter.path("positionNo").asInt()).isEqualTo(2);
        request(post(COURSES + "/1001/chapters"),"{\"title\":\" \"}",400);
        http.perform(get("/api/v1/admin/courses/1001")).andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/admin/courses")).andExpect(status().isUnauthorized());
    }

    @Test
    void wbs_1_4_3_3_resetLogsRealAdminAndTarget() throws Exception {
        admin.resetAndLogin(http,101,"demo-a");
        var event = request(get(LOGS+"?action=RESET_PASSWORD&targetId=101"),null,200).path("items").get(0);
        assertThat(event.path("actorId").asLong()).isEqualTo(1);
        assertThat(event.path("targetId").asLong()).isEqualTo(101);
        assertThat(event.path("success").asBoolean()).isTrue();
        assertThat(event.path("createdAt").asText()).endsWith("Z");
    }

    @Test
    void wbs_1_4_3_4_loginFailuresAreAnonymousWhenUnknown() throws Exception {
        for (String name : new String[]{"demo-admin","unknown-login"}) {
            http.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"loginName\":\""+name+"\",\"password\":\"BadSecret\"}"))
                    .andExpect(status().isUnauthorized());
        }
        var events = request(get(LOGS+"?action=LOGIN"),null,200);
        assertThat(events.path("total").asInt()).isEqualTo(3);
        assertThat(events.at("/items/0/actorId").isNull()).isTrue();
        assertThat(events.at("/items/1/success").booleanValue()).isFalse();
        assertThat(events.at("/items/2/success").booleanValue()).isTrue();
        assertThat(events.toString()).doesNotContain("password","BadSecret","unknown-login","FixtureOnly123",admin.csrf());
    }

    @Test
    void inactiveAccountCannotUseOldCredentialsOrReadLogs() throws Exception {
        var student = admin.resetAndLogin(http,101,"demo-a");
        for (String state : List.of("DISABLED","ACTIVE")) {
            request(patch("/api/v1/users/101/status"), "{\"status\":\"" + state + "\"}", 200);
        }
        http.perform(get(LOGS).session(student.session())).andExpect(status().isUnauthorized());
        http.perform(post("/api/v1/auth/logout").session(admin.session())).andExpect(status().isForbidden());
        http.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginName\":\"applicant\",\"displayName\":\"申请人\",\"role\":\"TEACHER\",\"password\":\"FixtureOnly123\"}"))
                .andExpect(status().isCreated());
        http.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginName\":\"applicant\",\"password\":\"FixtureOnly123\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(request(get(LOGS + "?success=false&action=LOGIN"),null,200).path("total").asInt()).isOne();
    }

    @Test
    void wbs_1_4_3_5_adminOnlyAndCsrf() throws Exception {
        http.perform(get(LOGS)).andExpect(status().isUnauthorized());
        http.perform(post(COURSES).contentType(MediaType.APPLICATION_JSON).content(COURSE)).andExpect(status().isUnauthorized());
        http.perform(post(COURSES).session(admin.session()).contentType(MediaType.APPLICATION_JSON).content(COURSE))
                .andExpect(status().isForbidden());
        for (var user : new TestAccounts[]{admin.resetAndLogin(http,101,"demo-a"),admin.resetAndLogin(http,2,"demo-teacher")}) {
            http.perform(get(LOGS).session(user.session())).andExpect(status().isForbidden());
            http.perform(patch(COURSES + "/1001").session(user.session()).header("X-CSRF-Token",user.csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isForbidden());
        }
        request(get(LOGS+"?size=101"),null,400);
        request(get(LOGS+"?page=0"),null,400);
        request(get(LOGS+"?targetId=-1"),null,400);
        request(post(COURSES),COURSE,201);
        var page = request(get(LOGS+"?size=1&targetType=COURSE"),null,200);
        assertThat(page.path("total").asInt()).isEqualTo(1);
        assertThat(page.at("/items/0/action").textValue()).isEqualTo("CREATE");
    }
}
