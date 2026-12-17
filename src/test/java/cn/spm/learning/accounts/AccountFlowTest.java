package cn.spm.learning.accounts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 按 README 逐项验收 B 的 14 项功能，覆盖正常、错误输入与越权三类路径。 */
@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class AccountFlowTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    private final ObjectMapper json = new ObjectMapper();

    private record Actor(MockHttpSession session, String csrf, JsonNode account) {
    }

    private MvcResult perform(String method, String path, MockHttpSession session,
                              String csrf, String body) throws Exception {
        var builder = switch (method) {
            case "GET" -> get(path);
            case "POST" -> post(path);
            case "PATCH" -> patch(path);
            default -> throw new IllegalArgumentException(method);
        };
        builder.contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            builder.content(body);
        }
        if (session != null) {
            builder.session(session);
        }
        if (csrf != null) {
            builder.header("X-CSRF-Token", csrf);
        }
        return http.perform(builder).andReturn();
    }

    private JsonNode ok(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode root = json.readTree(result.getResponse().getContentAsString());
        assertThat(root.path("code").asText()).isEqualTo("OK");
        return root.path("data");
    }

    private void error(MvcResult result, int status, String code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        JsonNode root = json.readTree(result.getResponse().getContentAsString());
        assertThat(root.path("code").asText()).isEqualTo(code);
    }

    private String json(Object value) throws Exception {
        return json.writeValueAsString(value);
    }

    private long register(String loginName, String role, String password) throws Exception {
        String body = json(new AccountDtos.RegisterRequest(loginName, loginName + "同学", password, role));
        MvcResult result = perform("POST", "/api/v1/auth/register", null, null, body);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode data = json.readTree(result.getResponse().getContentAsString()).path("data");
        assertThat(data.path("status").asText()).isEqualTo("PENDING");
        assertThat(data.path("passwordHash").isMissingNode()).isTrue();
        return data.path("id").asLong();
    }

    private Actor login(String loginName, String password) throws Exception {
        MockHttpSession session = new MockHttpSession();
        String body = json(new AccountDtos.LoginRequest(loginName, password));
        MvcResult result = perform("POST", "/api/v1/auth/login", session, null, body);
        JsonNode data = ok(result);
        return new Actor(session, data.path("csrfToken").asText(), data.path("account"));
    }

    private Actor admin() throws Exception {
        String body = json(new AccountDtos.InitRequest("admin", "AdminPass123"));
        perform("POST", "/api/v1/auth/init-admin", null, null, body);
        return login("demo-admin", "AdminPass123");
    }

    private long approve(String loginName, String role) throws Exception {
        long id = register(loginName, role, "StudentPass123");
        Actor root = admin();
        String review = json(new AccountDtos.ReviewRequest(true));
        ok(perform("POST", "/api/v1/admin/users/" + id + "/review", root.session(), root.csrf(), review));
        return id;
    }

    @Test
    void wbs_1_1_2_1_studentRegistrationRejectsDuplicate() throws Exception {
        long id = register("stu-new-01", "STUDENT", "StudentPass123");
        assertThat(db.queryForObject("SELECT status FROM users WHERE id = ?", String.class, id)).isEqualTo("PENDING");

        String body = json(new AccountDtos.RegisterRequest("stu-new-01", "重复", "StudentPass123", "STUDENT"));
        error(perform("POST", "/api/v1/auth/register", null, null, body), 409, "CONFLICT");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM users WHERE login_name = 'stu-new-01'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void wbs_1_1_2_2_teacherRegistrationWaitsForReview() throws Exception {
        register("tea-new-01", "TEACHER", "TeacherPass123");
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("tea-new-01", "TeacherPass123"))), 401, "UNAUTHENTICATED");
        assertThat(db.queryForObject("SELECT status FROM users WHERE login_name = 'tea-new-01'", String.class))
                .isEqualTo("PENDING");
    }

    @Test
    void wbs_1_1_2_3_studentLoginLogoutBlocksAnswers() throws Exception {
        approve("stu-login", "STUDENT");
        Actor student = login("stu-login", "StudentPass123");
        assertThat(student.account().path("role").asText()).isEqualTo("STUDENT");
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-login", "wrong-pass"))), 401, "UNAUTHENTICATED");

        ok(perform("POST", "/api/v1/auth/logout", student.session(), student.csrf(), null));
        error(perform("GET", "/api/v1/me/attempts/5001", student.session(), null, null), 401, "UNAUTHENTICATED");
    }

    @Test
    void wbs_1_1_2_4_teacherLoginAndRoleSeparation() throws Exception {
        approve("tea-login", "TEACHER");
        Actor teacher = login("tea-login", "StudentPass123");
        assertThat(teacher.account().path("role").asText()).isEqualTo("TEACHER");
        ok(perform("GET", "/api/v1/me", teacher.session(), null, null));

        approve("stu-role", "STUDENT");
        Actor student = login("stu-role", "StudentPass123");
        error(perform("GET", "/api/v1/admin/users", student.session(), null, null), 403, "FORBIDDEN");
    }

    @Test
    void wbs_1_1_2_5_adminLoginAndNoSelfRegistration() throws Exception {
        Actor root = admin();
        assertThat(root.account().path("role").asText()).isEqualTo("ADMIN");
        ok(perform("GET", "/api/v1/admin/users", root.session(), null, null));

        String body = json(new AccountDtos.RegisterRequest("fake-admin", "伪造", "AdminPass123", "ADMIN"));
        error(perform("POST", "/api/v1/auth/register", null, null, body), 403, "FORBIDDEN");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM users WHERE login_name = 'fake-admin'", Integer.class))
                .isZero();
    }

    @Test
    void wbs_1_2_5_1_changePasswordRequiresOldAndInvalidatesIt() throws Exception {
        approve("stu-pwd", "STUDENT");
        Actor student = login("stu-pwd", "StudentPass123");
        error(perform("PATCH", "/api/v1/me/password", student.session(), student.csrf(),
                json(new AccountDtos.PasswordRequest("wrong-old", "NewPass123"))), 400, "INVALID_ARGUMENT");

        ok(perform("PATCH", "/api/v1/me/password", student.session(), student.csrf(),
                json(new AccountDtos.PasswordRequest("StudentPass123", "NewPass123"))));
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-pwd", "StudentPass123"))), 401, "UNAUTHENTICATED");
        Actor again = login("stu-pwd", "NewPass123");
        assertThat(again.account().path("displayName").asText()).isEqualTo("stu-pwd同学");
    }

    @Test
    void wbs_1_2_5_2_avatarPersistsAndRejectsNonImage() throws Exception {
        approve("stu-avatar", "STUDENT");
        Actor student = login("stu-avatar", "StudentPass123");

        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", bytes);
        byte[] png = bytes.toByteArray();
        MvcResult uploaded = http.perform(multipart("/api/v1/me/avatar")
                        .file(new MockMultipartFile("file", "me.png", "image/png", png))
                        .session(student.session()).header("X-CSRF-Token", student.csrf()))
                .andReturn();
        JsonNode data = ok(uploaded);
        long fileId = data.path("avatarFileId").asLong();
        assertThat(fileId).isPositive();

        MvcResult image = http.perform(get("/api/v1/me/avatar").session(student.session())).andReturn();
        assertThat(image.getResponse().getStatus()).isEqualTo(200);
        assertThat(image.getResponse().getContentType()).startsWith("image/png");

        Actor again = login("stu-avatar", "StudentPass123");
        assertThat(again.account().path("avatarFileId").asLong()).isEqualTo(fileId);

        MvcResult rejected = http.perform(multipart("/api/v1/me/avatar")
                        .file(new MockMultipartFile("file", "note.txt", "text/plain",
                                "not an image".getBytes(StandardCharsets.UTF_8)))
                        .session(student.session()).header("X-CSRF-Token", student.csrf()))
                .andReturn();
        error(rejected, 400, "INVALID_ARGUMENT");
    }

    @Test
    void wbs_1_2_5_3_profileCannotChangeRoleOrOthers() throws Exception {
        long self = approve("stu-profile", "STUDENT");
        Actor student = login("stu-profile", "StudentPass123");
        ok(perform("PATCH", "/api/v1/me/profile", student.session(), student.csrf(),
                json(new AccountDtos.ProfileRequest("改名成功"))));
        assertThat(ok(perform("GET", "/api/v1/me", student.session(), null, null))
                .path("displayName").asText()).isEqualTo("改名成功");

        String tamper = "{\"displayName\":\"越权\",\"role\":\"ADMIN\",\"status\":\"ACTIVE\"}";
        JsonNode after = ok(perform("PATCH", "/api/v1/me/profile", student.session(), student.csrf(), tamper));
        assertThat(after.path("role").asText()).isEqualTo("STUDENT");
        assertThat(after.path("id").asLong()).isEqualTo(self);
        assertThat(db.queryForObject("SELECT display_name FROM users WHERE id = 101", String.class))
                .isEqualTo("学生甲");
    }

    @Test
    void wbs_1_4_1_1_initAdminIsIdempotent() throws Exception {
        Actor root = admin();
        assertThat(root.account().path("role").asText()).isEqualTo("ADMIN");
        JsonNode second = ok(perform("POST", "/api/v1/auth/init-admin", null, null,
                json(new AccountDtos.InitRequest("another", "AdminPass123"))));
        assertThat(second.path("adminCreated").asBoolean()).isFalse();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN'", Integer.class)).isEqualTo(1);
        assertThat(login("demo-admin", "AdminPass123").account().path("role").asText()).isEqualTo("ADMIN");
    }

    @Test
    void wbs_1_4_1_2_reviewControlsLoginEligibility() throws Exception {
        long studentId = register("stu-review", "STUDENT", "StudentPass123");
        long teacherId = register("tea-review", "TEACHER", "StudentPass123");
        Actor root = admin();
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-review", "StudentPass123"))), 401, "UNAUTHENTICATED");

        ok(perform("POST", "/api/v1/admin/users/" + studentId + "/review", root.session(), root.csrf(),
                json(new AccountDtos.ReviewRequest(true))));
        ok(perform("POST", "/api/v1/admin/users/" + teacherId + "/review", root.session(), root.csrf(),
                json(new AccountDtos.ReviewRequest(false))));
        assertThat(login("stu-review", "StudentPass123").account().path("status").asText()).isEqualTo("ACTIVE");
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("tea-review", "StudentPass123"))), 401, "UNAUTHENTICATED");
    }

    @Test
    void wbs_1_4_1_3_statusMatchesLoginResult() throws Exception {
        long id = approve("stu-status", "STUDENT");
        Actor root = admin();
        JsonNode list = ok(perform("GET", "/api/v1/admin/users", root.session(), null, null));
        assertThat(list.path("items").size()).isGreaterThan(3);
        assertThat(db.queryForObject("SELECT status FROM users WHERE id = ?", String.class, id)).isEqualTo("ACTIVE");

        ok(perform("PATCH", "/api/v1/users/" + id + "/status", root.session(), root.csrf(),
                json(new AccountDtos.StatusRequest("DISABLED"))));
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-status", "StudentPass123"))), 401, "UNAUTHENTICATED");
    }

    @Test
    void wbs_1_4_1_4_disableBlocksSessionAndRelogin() throws Exception {
        long id = approve("stu-toggle", "STUDENT");
        Actor student = login("stu-toggle", "StudentPass123");
        Actor root = admin();
        ok(perform("PATCH", "/api/v1/users/" + id + "/status", root.session(), root.csrf(),
                json(new AccountDtos.StatusRequest("DISABLED"))));
        error(perform("GET", "/api/v1/me", student.session(), null, null), 401, "UNAUTHENTICATED");
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-toggle", "StudentPass123"))), 401, "UNAUTHENTICATED");

        ok(perform("PATCH", "/api/v1/users/" + id + "/status", root.session(), root.csrf(),
                json(new AccountDtos.StatusRequest("ACTIVE"))));
        assertThat(login("stu-toggle", "StudentPass123").account().path("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void wbs_1_4_1_5_resetStudentPasswordKeepsGradeHistory() throws Exception {
        long id = approve("stu-reset", "STUDENT");
        Actor root = admin();
        JsonNode result = ok(perform("POST", "/api/v1/admin/users/" + id + "/reset-password",
                root.session(), root.csrf(), json(new AccountDtos.ResetRequest("ResetPass123"))));
        assertThat(result.path("password").asText()).isEqualTo("ResetPass123");
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("stu-reset", "StudentPass123"))), 401, "UNAUTHENTICATED");
        Actor student = login("stu-reset", "ResetPass123");
        assertThat(student.account().path("role").asText()).isEqualTo("STUDENT");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM grade_publications", Integer.class)).isEqualTo(1);
    }

    @Test
    void wbs_1_4_1_6_resetTeacherPasswordKeepsCourses() throws Exception {
        long id = approve("tea-reset", "TEACHER");
        Actor root = admin();
        ok(perform("POST", "/api/v1/admin/users/" + id + "/reset-password",
                root.session(), root.csrf(), json(new AccountDtos.ResetRequest("ResetPass123"))));
        error(perform("POST", "/api/v1/auth/login", null, null,
                json(new AccountDtos.LoginRequest("tea-reset", "StudentPass123"))), 401, "UNAUTHENTICATED");
        Actor teacher = login("tea-reset", "ResetPass123");
        assertThat(teacher.account().path("role").asText()).isEqualTo("TEACHER");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM course_members", Integer.class)).isEqualTo(6);
    }
}
