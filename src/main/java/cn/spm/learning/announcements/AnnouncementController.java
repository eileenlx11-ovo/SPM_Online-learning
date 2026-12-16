package cn.spm.learning.announcements;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Profile("local")
@RestController
class AnnouncementController {
    private final JdbcClient db;

    AnnouncementController(JdbcClient db) {
        this.db = db;
    }

    record Announcement(long id, String title, String content, Instant publishedAt) {}

    @GetMapping("/api/v1/courses/{courseId}/announcements")
    ApiResponse<List<Announcement>> list(@PathVariable long courseId) {
        var result = db.sql("""
                SELECT id, title, content, published_at FROM announcements
                WHERE course_id = ? AND status = 'PUBLISHED'
                ORDER BY published_at DESC, id DESC
                """)
                .params(courseId)
                .query((rs, row) -> new Announcement(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("content"),
                        rs.getObject("published_at", OffsetDateTime.class).toInstant()))
                .list();
        return ApiResponse.ok(result);
    }
}
