package cn.spm.learning.attempts;

import cn.spm.learning.LearningApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;

/** 独立 H2 预览进程使用的新试卷，不修改 R__sample.sql 或同学的业务模块。 */
public class AttemptBrowserPreview {
    public static void main(String[] args) {
        var app = new SpringApplication(LearningApplication.class);
        var context = app.run("--spring.profiles.active=local", "--server.port=18082",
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
        System.out.println("G browser preview ready: http://127.0.0.1:18082/attempts/study.html");
    }
}
