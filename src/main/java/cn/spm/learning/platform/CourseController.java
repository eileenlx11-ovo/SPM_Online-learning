package cn.spm.learning.platform;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
class CourseController {
    private final JdbcClient db;

    CourseController(JdbcClient db) {
        this.db = db;
    }

    record Course(long id, String title, String description, String status) {}

    @GetMapping("/api/v1/courses/{courseId}")
    ApiResponse<Course> get(@PathVariable long courseId) {
        var result = db.sql("""
                SELECT id, title, description, status FROM courses
                WHERE id = ? AND status = 'ACTIVE'
                """)
                .params(courseId)
                .query(Course.class)
                .single();
        return ApiResponse.ok(result);
    }
}
