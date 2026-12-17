package cn.spm.learning.announcements;

import cn.spm.learning.TestAccounts;
import cn.spm.learning.announcements.AnnouncementDtos.RealtimeEvent;
import cn.spm.learning.announcements.AnnouncementEventHubTest.CapturingEmitter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 用独立内存库走真实提交，验证教师发布、修改、删除和管理员下线都会广播 SSE 事件。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:realtime;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AnnouncementRealtimeTest {
    @Autowired MockMvc http;
    @Autowired AnnouncementEventHub hub;
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode ok(MvcResult result, int status) throws Exception {
        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getStatus()).as(raw).isEqualTo(status);
        JsonNode root = json.readTree(raw);
        assertThat(root.path("code").asText()).isEqualTo("OK");
        return root.path("data");
    }

    @Test
    void wbs_1_3_1_4_committedWritesBroadcastToOpenCourseHome() throws Exception {
        var admin = TestAccounts.admin(http);
        var teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        var emitter = new CapturingEmitter();
        hub.attach(1002L, emitter);
        assertThat(hub.subscriberCount(1002L)).isOne();

        var created = ok(http.perform(post("/api/v1/courses/1002/announcements")
                .session(teacher.session()).header("X-CSRF-Token", teacher.csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("title", "实时公告", "content", "实时正文")))).andReturn(), 201);
        long id = created.path("id").asLong();
        assertThat(lastEvent(emitter).type()).isEqualTo("CREATED");
        assertThat(lastEvent(emitter).announcementId()).isEqualTo(id);
        assertThat(lastEvent(emitter).courseId()).isEqualTo(1002L);

        ok(http.perform(patch("/api/v1/announcements/" + id)
                .session(teacher.session()).header("X-CSRF-Token", teacher.csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"实时修改后的正文\"}")).andReturn(), 200);
        assertThat(lastEvent(emitter).type()).isEqualTo("UPDATED");
        assertThat(lastEvent(emitter).announcementId()).isEqualTo(id);

        ok(http.perform(post("/api/v1/admin/announcements/" + id + "/offline")
                .session(admin.session()).header("X-CSRF-Token", admin.csrf())).andReturn(), 200);
        assertThat(lastEvent(emitter).type()).isEqualTo("OFFLINE");
        assertThat(lastEvent(emitter).announcementId()).isEqualTo(id);
        assertThat(http.perform(get("/api/v1/announcements/" + id)).andReturn().getResponse().getStatus()).isEqualTo(404);

        var second = ok(http.perform(post("/api/v1/courses/1002/announcements")
                .session(teacher.session()).header("X-CSRF-Token", teacher.csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"待删除实时公告\",\"content\":\"删除正文\"}")).andReturn(), 201);
        long secondId = second.path("id").asLong();
        ok(http.perform(delete("/api/v1/announcements/" + secondId)
                .session(teacher.session()).header("X-CSRF-Token", teacher.csrf())).andReturn(), 200);
        assertThat(lastEvent(emitter).type()).isEqualTo("DELETED");
        assertThat(lastEvent(emitter).announcementId()).isEqualTo(secondId);
        assertThat(http.perform(get("/api/v1/announcements/" + secondId)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    private static RealtimeEvent lastEvent(CapturingEmitter emitter) {
        var events = emitter.realtimeEvents();
        assertThat(events).isNotEmpty();
        return events.get(events.size() - 1);
    }
}
