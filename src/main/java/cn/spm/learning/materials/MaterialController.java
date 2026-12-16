package cn.spm.learning.materials;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Profile("local")
@RestController
class MaterialController {
    private final JdbcClient db;
    private final CurrentUser currentUser;

    MaterialController(JdbcClient db, CurrentUser currentUser) {
        this.db = db;
        this.currentUser = currentUser;
    }

    record Material(long id, String title, long fileId, String originalName, long sizeBytes) {}

    @GetMapping("/api/v1/chapters/{chapterId}/materials")
    ApiResponse<List<Material>> list(@PathVariable long chapterId) {
        var result = db.sql("""
                SELECT m.id, m.title, m.file_id, f.original_name, f.size_bytes
                FROM materials m JOIN stored_files f ON f.id = m.file_id
                JOIN chapters c ON c.id = m.chapter_id
                JOIN course_members cm ON cm.course_id = c.course_id
                WHERE m.chapter_id = ? AND cm.user_id = ?
                ORDER BY m.position_no
                """)
                .params(chapterId, currentUser.requireId())
                .query(Material.class)
                .list();
        return ApiResponse.ok(result);
    }
}
