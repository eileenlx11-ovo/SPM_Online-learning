package cn.spm.learning.announcements;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** C 岗 14 项验收：真实登录、课程成员、公告表、操作日志与帮助内容。 */
@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class AnnouncementFlowTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    private final ObjectMapper json = new ObjectMapper();

    private MvcResult perform(String method, String path, MockHttpSession session, String csrf, Object body) throws Exception {
        MockHttpServletRequestBuilder request = switch (method) {
            case "GET" -> get(path);
            case "POST" -> post(path);
            case "PATCH" -> patch(path);
            case "DELETE" -> delete(path);
            default -> throw new IllegalArgumentException(method);
        };
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        if (session != null) request.session(session);
        if (csrf != null) request.header("X-CSRF-Token", csrf);
        return http.perform(request).andReturn();
    }

    private JsonNode ok(MvcResult result, int expectedStatus) throws Exception {
        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getStatus()).as(raw).isEqualTo(expectedStatus);
        JsonNode root = json.readTree(raw);
        assertThat(root.path("code").asText()).as(raw).isEqualTo("OK");
        return root.path("data");
    }

    private void error(MvcResult result, int expectedStatus, String expectedCode) throws Exception {
        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getStatus()).as(raw).isEqualTo(expectedStatus);
        JsonNode root = json.readTree(raw);
        assertThat(root.path("code").asText()).as(raw).isEqualTo(expectedCode);
        assertThat(root.path("message").asText()).isNotBlank();
    }

    private List<Long> ids(JsonNode array) {
        var result = new ArrayList<Long>();
        array.forEach(item -> result.add(item.path("id").asLong()));
        return result;
    }

    @Test
    void wbs_1_1_1_1_to_3_courseInfoTeamAndPublicAnnouncementsUsePlatformAndDatabase() throws Exception {
        var admin = TestAccounts.admin(http);
        var updated = ok(perform("PATCH", "/api/v1/courses/1001", admin.session(), admin.csrf(),
                Map.of("description", "访客刷新后应立即看到的新课程简介。")), 200);
        assertThat(updated.path("description").asText()).isEqualTo("访客刷新后应立即看到的新课程简介。");

        var course1001 = ok(perform("GET", "/api/v1/courses/1001", null, null, null), 200);
        assertThat(course1001.path("title").asText()).isEqualTo("项目过程管理");
        assertThat(course1001.path("description").asText()).isEqualTo("访客刷新后应立即看到的新课程简介。");
        assertThat(course1001.path("team")).hasSize(1);
        assertThat(course1001.at("/team/0/displayName").asText()).isEqualTo("示例教师");
        assertThat(course1001.at("/team/0/responsibility").asText()).isEqualTo("主讲教师");

        var course1002 = ok(perform("GET", "/api/v1/courses/1002", null, null, null), 200);
        assertThat(course1002.path("title").asText()).isEqualTo("项目管理实践");
        assertThat(course1002.at("/team/0/responsibility").asText()).isEqualTo("实践指导");

        var announcements1001 = ok(perform("GET", "/api/v1/courses/1001/announcements", null, null, null), 200);
        assertThat(announcements1001).hasSize(1);
        assertThat(announcements1001.at("/0/id").asLong()).isEqualTo(1201);
        assertThat(announcements1001.at("/0/status").asText()).isEqualTo("PUBLISHED");

        var detail = ok(perform("GET", "/api/v1/announcements/1201", null, null, null), 200);
        assertThat(detail.path("title").asText()).isEqualTo(announcements1001.at("/0/title").asText());
        assertThat(detail.path("content").asText()).isEqualTo(announcements1001.at("/0/content").asText());
        assertThat(ok(perform("GET", "/api/v1/courses/1002/announcements", null, null, null), 200)).isEmpty();
        error(perform("GET", "/api/v1/announcements/999999", null, null, null), 404, "NOT_FOUND");
    }

    @Test
    void wbs_1_1_3_1_and_2_twoAnnouncementsAreNewestFirstWithoutDuplicatesAndDetailsMatch() throws Exception {
        var admin = TestAccounts.admin(http);
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        var first = ok(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(),
                Map.of("title", "第一条测试公告", "content", "第一条正文")), 201);
        var second = ok(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(),
                Map.of("title", "第二条测试公告", "content", "第二条正文")), 201);

        var list = ok(perform("GET", "/api/v1/courses/1001/announcements", null, null, null), 200);
        assertThat(list).hasSize(3);
        assertThat(ids(list)).containsExactly(second.path("id").asLong(), first.path("id").asLong(), 1201L);
        assertThat(ids(list)).doesNotHaveDuplicates();

        var firstDetail = ok(perform("GET", "/api/v1/announcements/" + first.path("id").asLong(), null, null, null), 200);
        var secondDetail = ok(perform("GET", "/api/v1/announcements/" + second.path("id").asLong(), null, null, null), 200);
        assertThat(firstDetail.path("title").asText()).isEqualTo("第一条测试公告");
        assertThat(firstDetail.path("content").asText()).isEqualTo("第一条正文");
        assertThat(secondDetail.path("title").asText()).isEqualTo("第二条测试公告");
        assertThat(secondDetail.path("content").asText()).isEqualTo("第二条正文");
    }

    @Test
    void wbs_1_3_1_1_to_3_teacherPublishesUpdatesDeletesWithRealPermissionAndAudit() throws Exception {
        var admin = TestAccounts.admin(http);
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        var student = admin.resetAndLogin(http, 101, "demo-a");
        db.update("""
                INSERT INTO users(login_name,display_name,role,status,password_hash)
                SELECT 'teacher-outside','外聘教师','TEACHER','ACTIVE',password_hash FROM users WHERE id=2
                """);
        var outsider = TestAccounts.login(http, "teacher-outside");
        int before = db.queryForObject("SELECT COUNT(*) FROM announcements WHERE course_id=1001", Integer.class);

        var valid = Map.of("title", "权限测试公告", "content", "初始正文");
        error(perform("POST", "/api/v1/courses/1001/announcements", null, null, valid), 401, "UNAUTHENTICATED");
        error(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), null, valid), 403, "FORBIDDEN");
        error(perform("POST", "/api/v1/courses/1001/announcements", student.session(), student.csrf(), valid), 403, "FORBIDDEN");
        error(perform("POST", "/api/v1/courses/1001/announcements", outsider.session(), outsider.csrf(), valid), 403, "FORBIDDEN");
        error(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(),
                Map.of("title", "   ", "content", "正文存在")), 400, "INVALID_ARGUMENT");
        error(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(),
                Map.of("title", "标题存在", "content", "   ")), 400, "INVALID_ARGUMENT");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM announcements WHERE course_id=1001", Integer.class)).isEqualTo(before);

        var created = ok(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(), valid), 201);
        long id = created.path("id").asLong();
        assertThat(created.path("status").asText()).isEqualTo("PUBLISHED");
        assertThat(created.path("authorId").asLong()).isEqualTo(2L);
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, null, null, null), 200).path("content").asText()).isEqualTo("初始正文");
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, student.session(), null, null), 200).path("title").asText()).isEqualTo("权限测试公告");
        assertThat(ok(perform("GET", "/api/v1/courses/1002/announcements", null, null, null), 200)).isEmpty();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM audit_logs WHERE actor_id=2 AND action='PUBLISH'
                AND target_type='ANNOUNCEMENT' AND target_id=? AND success=TRUE
                """, Integer.class, id)).isOne();

        var updated = ok(perform("PATCH", "/api/v1/announcements/" + id, teacher.session(), teacher.csrf(),
                Map.of("content", "修改后的正文")), 200);
        assertThat(updated.path("title").asText()).isEqualTo("权限测试公告");
        assertThat(updated.path("content").asText()).isEqualTo("修改后的正文");
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, null, null, null), 200).path("content").asText()).isEqualTo("修改后的正文");
        var matching = new ArrayList<JsonNode>();
        ok(perform("GET", "/api/v1/courses/1001/announcements", null, null, null), 200).forEach(item -> {
            if (item.path("id").asLong() == id) matching.add(item);
        });
        assertThat(matching).hasSize(1);
        error(perform("PATCH", "/api/v1/announcements/" + id, teacher.session(), teacher.csrf(),
                Map.of("title", " ")), 400, "INVALID_ARGUMENT");
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, null, null, null), 200).path("content").asText()).isEqualTo("修改后的正文");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM audit_logs WHERE actor_id=2 AND action='UPDATE'
                AND target_type='ANNOUNCEMENT' AND target_id=? AND success=TRUE
                """, Integer.class, id)).isOne();

        var deleted = ok(perform("DELETE", "/api/v1/announcements/" + id, teacher.session(), teacher.csrf(), null), 200);
        assertThat(deleted.path("id").asLong()).isEqualTo(id);
        assertThat(deleted.path("courseId").asLong()).isEqualTo(1001L);
        error(perform("GET", "/api/v1/announcements/" + id, null, null, null), 404, "NOT_FOUND");
        assertThat(ids(ok(perform("GET", "/api/v1/courses/1001/announcements", null, null, null), 200))).doesNotContain(id);
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM audit_logs WHERE actor_id=2 AND action='DELETE'
                AND target_type='ANNOUNCEMENT' AND target_id=? AND success=TRUE
                """, Integer.class, id)).isOne();
    }

    @Test
    void wbs_1_4_3_1_and_2_adminCorrectsOfflinesAndMaintainsRecords() throws Exception {
        var admin = TestAccounts.admin(http);
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        var student = admin.resetAndLogin(http, 101, "demo-a");
        var created = ok(perform("POST", "/api/v1/courses/1001/announcements", teacher.session(), teacher.csrf(),
                Map.of("title", "待处理异常公告", "content", "原始正文")), 201);
        long id = created.path("id").asLong();

        var corrected = ok(perform("PATCH", "/api/v1/announcements/" + id, admin.session(), admin.csrf(),
                Map.of("title", "已修正公告标题", "content", "管理员修正后的正文")), 200);
        assertThat(corrected.path("title").asText()).isEqualTo("已修正公告标题");
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, null, null, null), 200).path("content").asText()).isEqualTo("管理员修正后的正文");
        assertThat(ok(perform("GET", "/api/v1/announcements/" + id, student.session(), null, null), 200).path("content").asText()).isEqualTo("管理员修正后的正文");

        var updateLogs = ok(perform("GET", "/api/v1/admin/audit-logs?action=UPDATE&targetType=ANNOUNCEMENT&targetId=" + id,
                admin.session(), null, null), 200);
        assertThat(updateLogs.path("total").asInt()).isOne();
        assertThat(updateLogs.at("/items/0/actorId").asLong()).isEqualTo(1L);
        assertThat(updateLogs.at("/items/0/success").asBoolean()).isTrue();
        error(perform("GET", "/api/v1/admin/audit-logs?targetType=ANNOUNCEMENT&targetId=" + id, student.session(), null, null), 403, "FORBIDDEN");
        error(perform("GET", "/api/v1/admin/audit-logs?targetType=ANNOUNCEMENT&targetId=" + id, null, null, null), 401, "UNAUTHENTICATED");

        var offline = ok(perform("POST", "/api/v1/admin/announcements/" + id + "/offline", admin.session(), admin.csrf(), null), 200);
        assertThat(offline.path("status").asText()).isEqualTo("OFFLINE");
        assertThat(ids(ok(perform("GET", "/api/v1/courses/1001/announcements", null, null, null), 200))).doesNotContain(id);
        error(perform("GET", "/api/v1/announcements/" + id, null, null, null), 404, "NOT_FOUND");
        error(perform("GET", "/api/v1/announcements/" + id, student.session(), null, null), 404, "NOT_FOUND");
        error(perform("PATCH", "/api/v1/announcements/" + id, teacher.session(), teacher.csrf(),
                Map.of("content", "下线后不能修改")), 409, "CONFLICT");
        error(perform("DELETE", "/api/v1/announcements/" + id, teacher.session(), teacher.csrf(), null), 409, "CONFLICT");

        var teaching = ok(perform("GET", "/api/v1/teaching/courses/1001/announcements", teacher.session(), null, null), 200);
        assertThat(teaching.findValuesAsText("id")).contains(String.valueOf(id));
        assertThat(teaching.findValuesAsText("status")).contains("OFFLINE");
        var adminList = ok(perform("GET", "/api/v1/admin/announcements?courseId=1001&status=OFFLINE", admin.session(), null, null), 200);
        assertThat(ids(adminList)).contains(id);
        assertThat(adminList.findValuesAsText("status")).containsOnly("OFFLINE");

        var offlineLogs = ok(perform("GET", "/api/v1/admin/audit-logs?action=OFFLINE&targetType=ANNOUNCEMENT&targetId=" + id,
                admin.session(), null, null), 200);
        assertThat(offlineLogs.path("total").asInt()).isOne();
        assertThat(offlineLogs.at("/items/0/actorId").asLong()).isEqualTo(1L);
        assertThat(offlineLogs.at("/items/0/targetId").asLong()).isEqualTo(id);
        assertThat(offlineLogs.at("/items/0/success").asBoolean()).isTrue();
    }

    @Test
    void wbs_1_1_4_1_to_3_helpCatalogCoversGuidesFaqAboutAndStaticPages() throws Exception {
        var help = ok(perform("GET", "/api/v1/help", null, null, null), 200);
        assertThat(help.path("guides").findValuesAsText("id")).containsExactlyInAnyOrder(
                "teacher-publish-quiz","student-submit-quiz","teacher-materials","student-materials",
                "teacher-assignment","student-assignment","teacher-grades","student-grades","discussion");
        JsonNode teacherGuide = null;
        JsonNode studentGuide = null;
        for (JsonNode guide : help.path("guides")) {
            checkCourseLink(guide, guide.path("entryPath").asText().split("[?]")[0]);
            if ("教师发卷".equals(guide.path("title").asText())) teacherGuide = guide;
            if ("学生交卷".equals(guide.path("title").asText())) studentGuide = guide;
        }
        assertThat(teacherGuide).isNotNull();
        assertThat(teacherGuide.path("entry").asText()).isEqualTo("出卷与阅卷");
        checkCourseLink(teacherGuide, "/quizzes/index.html");
        assertThat(teacherGuide.path("steps")).isNotEmpty();
        assertThat(studentGuide).isNotNull();
        assertThat(studentGuide.path("entry").asText()).isEqualTo("答卷与错题");
        checkCourseLink(studentGuide, "/attempts/study.html");
        assertThat(studentGuide.path("steps")).isNotEmpty();

        var faqText = help.path("faq").findValuesAsText("title").toString();
        var submitFaq = help.path("faq").findParents("entryPath").stream()
                .filter(faq -> "submission-exception".equals(faq.path("id").asText()))
                .findFirst().orElseThrow();
        assertThat(submitFaq.path("entryPath")).isEqualTo(studentGuide.path("entryPath"));
        assertThat(faqText).contains("登录失败", "课件打不开", "交卷异常");
        assertThat(help.path("faq").findValuesAsText("solution").toString()).contains("管理员", "刷新", "答卷");
        assertThat(help.path("about").findValuesAsText("title")).containsExactly("项目介绍", "团队说明");
        assertThat(ok(perform("GET", "/api/v1/help/guides", null, null, null), 200)).isEqualTo(help.path("guides"));
        error(perform("GET", "/api/v1/help/unknown", null, null, null), 404, "NOT_FOUND");

        for (String page : List.of("index.html", "help.html", "manage.html", "admin.html", "style.css", "app.js")) {
            assertThat(perform("GET", "/announcements/" + page, null, null, null).getResponse().getStatus()).isEqualTo(200);
        }
    }

    private void checkCourseLink(JsonNode guide, String page) throws Exception {
        var link = guide.path("entryPath");
        assertThat(getClass().getResource("/static" + page)).isNotNull();
        assertThat(link.asText()).isEqualTo(page + "?courseId={courseId}");
        var response = perform("GET", link.asText().replace("{courseId}", "1002"), null, null, null).getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("text/html");
    }
}
