package cn.spm.learning.materials;

import cn.spm.learning.common.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Repository
class MaterialRepository {
    record Chapter(long id, String title, int positionNo) {}
    record Material(long id, long chapterId, long fileId, String title, String originalName,
                    String contentType, long sizeBytes, Integer pageCount) {}
    record Progress(long chapterId, boolean completed, long studySeconds, Long lastMaterialId,
                    Integer lastPage, long revision, Instant updatedAt) {
        static Progress empty(long chapter) { return new Progress(chapter,false,0,null,null,0,null); }
    }

    private static final String FILES = """
            SELECT m.id,m.chapter_id,m.file_id,m.title,f.original_name,f.content_type,f.size_bytes,m.page_count
            FROM materials m JOIN stored_files f ON f.id=m.file_id JOIN chapters ch ON ch.id=m.chapter_id
            """;
    private final JdbcClient db;

    MaterialRepository(JdbcClient db) { this.db = db; }

    long courseId(long chapter) {
        return db.sql("SELECT course_id FROM chapters WHERE id=?").param(chapter).query(Long.class).single();
    }

    long chapterId(long material) {
        return db.sql("SELECT chapter_id FROM materials WHERE id=?").param(material).query(Long.class).single();
    }

    String memberRole(long user, long course, boolean write) {
        String state = db.sql("SELECT status FROM courses WHERE id=?" + (write ? " FOR UPDATE" : ""))
                .param(course).query(String.class).single();
        String role = db.sql("""
                SELECT u.role FROM users u JOIN course_members m ON m.user_id=u.id
                WHERE u.id=? AND m.course_id=? AND u.status='ACTIVE' AND u.role IN ('STUDENT','TEACHER')
                """).params(user,course).query(String.class).optional()
                .orElseThrow(() -> ApiException.forbidden("只有本课程的师生可以访问课件"));
        if (!state.equals("ACTIVE")) throw ApiException.conflict("课程已归档");
        return role;
    }

    List<Chapter> chapters(long course) {
        return db.sql("SELECT id,title,position_no FROM chapters WHERE course_id=? ORDER BY position_no")
                .param(course).query(Chapter.class).list();
    }

    List<Material> materials(long course) {
        return db.sql(FILES + " WHERE ch.course_id=? ORDER BY ch.position_no,m.position_no")
                .param(course).query(Material.class).list();
    }

    List<Material> list(long chapter) {
        return db.sql(FILES + " WHERE m.chapter_id=? ORDER BY m.position_no")
                .param(chapter).query(Material.class).list();
    }

    Material material(long id) {
        return db.sql(FILES + " WHERE m.id=?").param(id).query(Material.class).single();
    }

    long insert(long chapter, long file, String title, Integer pages) {
        int position = db.sql("SELECT COALESCE(MAX(position_no),0)+1 FROM materials WHERE chapter_id=?")
                .param(chapter).query(Integer.class).single();
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO materials(chapter_id,file_id,title,position_no,page_count) VALUES(?,?,?,?,?)")
                .params(chapter,file,title,position,pages).update(key,"id");
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    void update(long id, long file, String title, Integer pages) {
        db.sql("UPDATE materials SET file_id=?,title=?,page_count=? WHERE id=?")
                .params(file,title,pages,id).update();
    }

    void clearPositions(long id) {
        db.sql("""
            UPDATE learning_progress SET last_material_id=NULL,last_page=NULL,revision=revision+1
            WHERE last_material_id=?
            """).param(id).update();
    }

    void delete(long id) {
        db.sql("DELETE FROM materials WHERE id=?").param(id).update();
    }

    List<Progress> progressForCourse(long student, long course) {
        return db.sql("""
                SELECT p.chapter_id,p.completed,p.study_seconds,p.last_material_id,p.last_page,p.revision,p.updated_at
                FROM learning_progress p JOIN chapters c ON c.id=p.chapter_id
                WHERE p.student_id=? AND c.course_id=?
                """).params(student,course).query(Progress.class).list();
    }

    Progress progress(long student, long chapter) {
        return db.sql("""
                SELECT chapter_id,completed,study_seconds,last_material_id,last_page,revision,updated_at
                FROM learning_progress WHERE student_id=? AND chapter_id=?
                """).params(student,chapter).query(Progress.class).optional().orElseGet(() -> Progress.empty(chapter));
    }

    void save(long student, Progress p) {
        int updated = db.sql("""
                UPDATE learning_progress SET completed=?,study_seconds=?,last_material_id=?,last_page=?,
                    revision=revision+1,updated_at=CURRENT_TIMESTAMP(3)
                WHERE student_id=? AND chapter_id=?
                """).params(p.completed(),p.studySeconds(),p.lastMaterialId(),p.lastPage(),student,p.chapterId()).update();
        if (updated == 0) db.sql("""
                INSERT INTO learning_progress(student_id,chapter_id,completed,study_seconds,last_material_id,last_page,revision,updated_at)
                VALUES(?,?,?,?,?,?,1,CURRENT_TIMESTAMP(3))
                """).params(student,p.chapterId(),p.completed(),p.studySeconds(),p.lastMaterialId(),p.lastPage()).update();
    }
}
