package cn.spm.learning.announcements;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static cn.spm.learning.announcements.AnnouncementDtos.AnnouncementView;

/** 公告表的读写只在这里出现。课程、成员和账号只读，不复制其他模块的保存逻辑。 */
@Repository
class AnnouncementRepository {
    private final JdbcClient db;

    AnnouncementRepository(JdbcClient db) {
        this.db = db;
    }

    Optional<CourseRow> findCourse(long courseId) {
        return db.sql("SELECT id,title,status FROM courses WHERE id=?")
                .params(courseId)
                .query((rs, row) -> new CourseRow(rs.getLong("id"), rs.getString("title"), rs.getString("status")))
                .optional();
    }

    Optional<String> roleOf(long userId) {
        return db.sql("SELECT role FROM users WHERE id=? AND status='ACTIVE'")
                .params(userId).query(String.class).optional();
    }

    boolean teaches(long courseId, long userId) {
        return db.sql("""
                        SELECT COUNT(*) FROM course_members m JOIN users u ON u.id=m.user_id
                        WHERE m.course_id=? AND m.user_id=? AND u.role='TEACHER' AND u.status='ACTIVE'
                        """)
                .params(courseId, userId).query(Long.class).single() > 0;
    }

    List<AnnouncementView> listPublished(long courseId) {
        return db.sql("""
                        SELECT a.id,a.course_id,a.author_id,u.display_name AS author_name,
                               a.title,a.content,a.status,a.published_at
                        FROM announcements a
                        JOIN users u ON u.id=a.author_id
                        JOIN courses c ON c.id=a.course_id
                        WHERE a.course_id=? AND a.status='PUBLISHED' AND c.status='ACTIVE'
                        ORDER BY a.published_at DESC, a.id DESC
                        """)
                .params(courseId).query(AnnouncementRepository::mapView).list();
    }

    Optional<AnnouncementView> findPublished(long id) {
        return db.sql("""
                        SELECT a.id,a.course_id,a.author_id,u.display_name AS author_name,
                               a.title,a.content,a.status,a.published_at
                        FROM announcements a
                        JOIN users u ON u.id=a.author_id
                        JOIN courses c ON c.id=a.course_id
                        WHERE a.id=? AND a.status='PUBLISHED' AND c.status='ACTIVE'
                        """)
                .params(id).query(AnnouncementRepository::mapView).optional();
    }

    Optional<AnnouncementView> findViewById(long id) {
        return db.sql("""
                        SELECT a.id,a.course_id,a.author_id,u.display_name AS author_name,
                               a.title,a.content,a.status,a.published_at
                        FROM announcements a JOIN users u ON u.id=a.author_id
                        WHERE a.id=?
                        """)
                .params(id).query(AnnouncementRepository::mapView).optional();
    }

    List<AnnouncementView> listByCourse(long courseId) {
        return db.sql("""
                        SELECT a.id,a.course_id,a.author_id,u.display_name AS author_name,
                               a.title,a.content,a.status,a.published_at
                        FROM announcements a JOIN users u ON u.id=a.author_id
                        WHERE a.course_id=?
                        ORDER BY a.published_at DESC, a.id DESC
                        """)
                .params(courseId).query(AnnouncementRepository::mapView).list();
    }

    List<AnnouncementView> listAll(Long courseId, String status) {
        var args = new ArrayList<Object>();
        var sql = new StringBuilder("""
                SELECT a.id,a.course_id,a.author_id,u.display_name AS author_name,
                       a.title,a.content,a.status,a.published_at
                FROM announcements a JOIN users u ON u.id=a.author_id
                WHERE 1=1
                """);
        if (courseId != null) {
            sql.append(" AND a.course_id=?");
            args.add(courseId);
        }
        if (status != null) {
            sql.append(" AND a.status=?");
            args.add(status);
        }
        sql.append(" ORDER BY a.published_at DESC, a.id DESC");
        return db.sql(sql.toString()).params(args).query(AnnouncementRepository::mapView).list();
    }

    Optional<LockedAnnouncement> lock(long id) {
        return db.sql("""
                        SELECT id,course_id,author_id,title,content,status
                        FROM announcements WHERE id=? FOR UPDATE
                        """)
                .params(id)
                .query((rs, row) -> new LockedAnnouncement(rs.getLong("id"), rs.getLong("course_id"),
                        rs.getLong("author_id"), rs.getString("title"), rs.getString("content"),
                        rs.getString("status")))
                .optional();
    }

    long insert(long courseId, long authorId, String title, String content, Instant publishedAt) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                        INSERT INTO announcements(course_id,author_id,title,content,status,published_at)
                        VALUES(?,?,?,?, 'PUBLISHED', ?)
                        """)
                .params(courseId, authorId, title, content,
                        OffsetDateTime.ofInstant(publishedAt, ZoneOffset.UTC))
                .update(key, "id");
        return Objects.requireNonNull(key.getKey(), "announcement id").longValue();
    }

    boolean updatePublished(long id, String title, String content) {
        return db.sql("UPDATE announcements SET title=?,content=? WHERE id=? AND status='PUBLISHED'")
                .params(title, content, id).update() == 1;
    }

    boolean offline(long id) {
        return db.sql("UPDATE announcements SET status='OFFLINE' WHERE id=? AND status='PUBLISHED'")
                .params(id).update() == 1;
    }

    boolean deletePublished(long id) {
        return db.sql("DELETE FROM announcements WHERE id=? AND status='PUBLISHED'")
                .params(id).update() == 1;
    }

    private static AnnouncementView mapView(ResultSet rs, int row) throws SQLException {
        return new AnnouncementView(
                rs.getLong("id"), rs.getLong("course_id"), rs.getLong("author_id"),
                rs.getString("author_name"), rs.getString("title"), rs.getString("content"),
                rs.getString("status"), rs.getObject("published_at", OffsetDateTime.class).toInstant());
    }

    record CourseRow(long id, String title, String status) {
    }

    record LockedAnnouncement(long id, long courseId, long authorId, String title, String content, String status) {
    }
}
