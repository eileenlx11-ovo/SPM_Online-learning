package cn.spm.learning.attempts;

import cn.spm.learning.LearningApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Arrays;

/** 独立 H2 预览进程使用的新试卷，不修改 R__sample.sql 或同学的业务模块。 */
public class AttemptBrowserPreview {
    private static final int DEFAULT_PORT = 18082;

    public static void main(String[] args) throws IOException {
        // 只接收端口参数，始终使用独立的 local 内存库。
        String port = Arrays.stream(args)
                .filter(arg -> arg.startsWith("--server.port="))
                .findFirst().orElse(null);
        if (port == null) port = "--server.port=" + availablePort();
        var app = new SpringApplication(LearningApplication.class);
        // 浏览器按主机共享 Cookie。给每次独立演练分配专用会话，避免与联调页互相覆盖。
        var context = app.run("--spring.profiles.active=local", port,
                "--server.servlet.session.cookie.name=G_PREVIEW_" + ProcessHandle.current().pid(),
                "--spring.datasource.url=jdbc:h2:mem:g_browser;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE");
        var db = context.getBean(JdbcTemplate.class);
        db.update("""
                INSERT INTO quizzes (id, course_id, chapter_id, teacher_id, title, requirements, status, max_attempts, published_at)
                VALUES (6301, 1001, 1101, 2, 'G 模块作答演练', '单选 30 分、判断 20 分、简答 50 分，每人限交一次。',
                        'PUBLISHED', 1, CURRENT_TIMESTAMP)
                """);
        db.update("""
                INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type,
                    knowledge_point, difficulty, content, options_json, correct_answer)
                SELECT 6301, question_id, course_id, position_no, points, type, knowledge_point, difficulty,
                    content, options_json, correct_answer FROM quiz_questions WHERE quiz_id = 3001
                """);
        int actualPort = ((WebServerApplicationContext) context).getWebServer().getPort();
        System.out.printf("G browser preview ready: http://127.0.0.1:%d/attempts/study.html%n", actualPort);
    }

    private static int availablePort() throws IOException {
        try (var probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress("127.0.0.1", DEFAULT_PORT));
            return DEFAULT_PORT;
        } catch (BindException occupied) {
            // 端口 0 由系统在服务启动时分配，已运行的演练可继续使用。
            return 0;
        }
    }
}
