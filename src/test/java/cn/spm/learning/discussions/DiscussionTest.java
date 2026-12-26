package cn.spm.learning.discussions;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class DiscussionTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private TestAccounts admin, teacher, a, b;
    private static final String API = "/api/v1";
    private static final String BOARD = API + "/courses/1001/discussions";
    private static final String OTHER = API + "/courses/1002/discussions";

    @BeforeEach
    void actors() throws Exception {
        admin = TestAccounts.admin(http);
        teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        a = admin.resetAndLogin(http, 101, "demo-a");
        b = admin.resetAndLogin(http, 102, "demo-b");
    }

    private JsonNode request(TestAccounts actor, MockHttpServletRequestBuilder action, int expected) throws Exception {
        if (actor != null) action.session(actor.session()).header("X-CSRF-Token", actor.csrf());
        var result = http.perform(action).andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(result.getContentAsByteArray()).path("data");
    }

    private MockHttpServletRequestBuilder create(String title, String text) throws Exception {
        return post(BOARD).contentType("application/json")
                .content(mapper.writeValueAsString(java.util.Map.of("title",title,"content",text)));
    }

    private MockHttpServletRequestBuilder reply(String path) {
        return post(path + "/replies").contentType("application/json").content("""
                {"content":"应在任务说明中补充验收依据。"}
                """);
    }

    @Test
    void topicAndReplyAreBoundToTheCourseAndNeverExposeCredentials() throws Exception {
        var topic = request(a, create(" 100% 范围核对 ", "请问 <b>任务</b> 怎样验收？"), 201);
        String thread = BOARD + "/" + topic.get("id").asLong();
        assertThat(topic.path("title").asText()).isEqualTo("100% 范围核对");
        assertThat(topic.path("mine").asBoolean()).isTrue();
        request(b, create("另外一个问题", "进度计划"), 201);
        var reply = request(teacher, reply(thread), 201);
        assertThat(reply.path("role").asText()).isEqualTo("TEACHER");
        var first = request(b, get(BOARD), 200).path("items").get(0);
        assertThat(first.path("replyCount").asInt()).isEqualTo(1);
        assertThat(first.path("mine").asBoolean()).isFalse();
        assertThat(request(a, get(BOARD).param("q","%"),200).path("items")).hasSize(1);
        assertThat(request(a, get(OTHER),200).path("items")).isEmpty();
        request(a,get(thread.replace(BOARD,OTHER)),404);
        request(teacher,reply(thread.replace(BOARD,OTHER)),404);
        var details = request(b, get(thread), 200);
        assertThat(details.path("topic").path("content").asText()).contains("<b>任务</b>");
        assertThat(details.path("replies")).hasSize(1);
        assertThat(details.toString()).doesNotContain("loginName","demo-a","csrf","password","userId");
        request(a,delete(thread+"/replies/"+reply.get("id").asLong()),403);
        request(b,delete(thread),403);
        request(teacher,delete(thread+"/replies/"+reply.get("id").asLong()),200);
        assertThat(request(a,get(thread),200).path("replies")).isEmpty();
        request(teacher,reply(thread),201);
        request(a,delete(thread),200);
        request(b,get(thread),404);
        request(teacher,reply(thread),404);
        assertThat(request(b,get(BOARD),200).path("items")).hasSize(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE target_type='DISCUSSION' AND action='OFFLINE'",Integer.class)).isEqualTo(1);
    }

    @Test
    void sameMillisecondUsesLastVisibleReplyThenNewestTopic() throws Exception {
        long earlier = request(a,create("较早的主题","说明"),201).get("id").asLong();
        long later = request(b,create("稍后的主题","说明"),201).get("id").asLong();
        String earlierPath = BOARD + "/" + earlier;
        request(teacher,reply(BOARD + "/" + later),201);
        long replyId=request(teacher,reply(earlierPath),201).get("id").asLong();
        db.update("UPDATE discussion_topics SET created_at='2026-01-01 08:00:00.500' WHERE id IN (?,?)",earlier,later);
        db.update("UPDATE discussion_replies SET created_at='2026-01-01 08:00:00.500' WHERE topic_id IN (?,?)",earlier,later);
        assertThat(request(b,get(BOARD),200).at("/items/0/id").asLong()).isEqualTo(earlier);
        request(teacher,delete(earlierPath+"/replies/"+replyId),200);
        assertThat(request(b,get(BOARD),200).at("/items/0/id").asLong()).isEqualTo(later);
    }

    @Test
    void pagingAndTeacherModerationKeepTheRightConversation() throws Exception {
        String first=BOARD+"/"+request(a,create("首条","学生问题"),201).get("id").asLong();
        for (int i=0;i<20;i++) request(b,create("讨论 "+i,"请教"),201);
        assertThat(request(teacher,get(BOARD),200).path("more").asBoolean()).isTrue();
        assertThat(request(teacher,get(BOARD).param("page","2"),200).path("items")).hasSize(1);
        assertThat(request(a,get(BOARD).param("mine","true"),200).path("items")).hasSize(1);
        for (int i=0;i<21;i++) request(b,reply(first),201);
        var last=request(a,get(first),200);
        assertThat(last.path("page").asInt()).isEqualTo(2);
        assertThat(last.path("replies")).hasSize(1);
        assertThat(request(a,get(first).param("page","1"),200).path("replies")).hasSize(20);
        long id=last.path("replies").get(0).path("id").asLong();
        request(teacher,delete(first+"/replies/"+id),200);
        assertThat(request(a,get(first).param("page","2"),200).path("page").asInt()).isEqualTo(1);
        request(teacher,delete(first),200);
        request(a,get(first),404);
    }

    @Test
    void rejectUnauthorisedEmptyOrArchivedActivity() throws Exception {
        request(null,get(BOARD),401);
        request(admin,get(BOARD),403);
        request(a,create("  ","一"),400);
        request(a,create("超长", "字".repeat(4001)),400);
        request(a,get(BOARD).param("page","-1"),400);
        http.perform(create("学生","内容").session(a.session())).andExpect(status().isForbidden());
        String thread=BOARD+"/"+request(teacher,create("议题","意见"),201).get("id").asLong();
        request(a,post(thread+"/replies").contentType("application/json").content("{\"content\":\" \"}"),400);
        db.update("DELETE FROM course_members WHERE user_id=102 AND course_id=1001");
        request(b,get(BOARD),403);
        request(b,get(thread),403);
        request(b,reply(thread),403);
        db.update("UPDATE courses SET status='ARCHIVED' WHERE id=1001");
        request(a,get(BOARD),409);
        request(a,reply(thread),409);
        request(teacher,delete(thread),409);
    }
}
