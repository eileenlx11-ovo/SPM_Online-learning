package cn.spm.learning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 走真实登录和重置接口，避免把模拟身份带进访客请求。 */
public record TestAccounts(MockHttpSession session, String csrf) {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static TestAccounts login(MockMvc http, String name) throws Exception {
        var session = new MockHttpSession();
        var response = http.perform(post("/api/v1/auth/login").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsBytes(java.util.Map.of("loginName", name, "password", "FixtureOnly123"))))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode data = JSON.readTree(response.getContentAsByteArray()).path("data");
        return new TestAccounts(session, data.path("csrfToken").textValue());
    }

    public static TestAccounts admin(MockMvc http) throws Exception {
        http.perform(post("/api/v1/auth/init-admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adminPassword\":\"FixtureOnly123\"}"))
                .andExpect(status().isOk());
        return login(http, "demo-admin");
    }

    public TestAccounts resetAndLogin(MockMvc http, long userId, String name) throws Exception {
        http.perform(post("/api/v1/admin/users/{id}/reset-password", userId).session(session)
                        .header("X-CSRF-Token", csrf).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"FixtureOnly123\"}"))
                .andExpect(status().isOk());
        return login(http, name);
    }
}
