package cn.spm.learning.platform;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.spm.learning.platform.Courses.*;

@Repository
class CourseRepository {
    private final JdbcClient db;

    CourseRepository(JdbcClient db) {
        this.db = db;
    }

    List<Summary> list(Status status) {
        return db.sql("SELECT id,title,description,status FROM courses WHERE status=? ORDER BY id DESC")
                .param(status.name()).query(Summary.class).list();
    }

    List<Summary> mine(long userId) {
        return db.sql("""
                SELECT c.id,c.title,c.description,c.status FROM courses c
                JOIN course_members cm ON cm.course_id=c.id
                WHERE cm.user_id=? AND c.status='ACTIVE' ORDER BY c.id DESC
                """).param(userId).query(Summary.class).list();
    }

    Summary find(long id, boolean activeOnly) {
        return db.sql("SELECT id,title,description,status FROM courses WHERE id=?" +
                        (activeOnly ? " AND status='ACTIVE'" : ""))
                .param(id).query(Summary.class).single();
    }

    Summary lock(long id) {
        return db.sql("SELECT id,title,description,status FROM courses WHERE id=? FOR UPDATE")
                .param(id).query(Summary.class).single();
    }

    List<Instructor> team(long id, boolean activeOnly) {
        return db.sql("""
                SELECT u.id AS user_id, u.display_name, m.responsibility
                FROM course_members m JOIN users u ON u.id=m.user_id
                WHERE m.course_id=? AND u.role='TEACHER'
                """ + (activeOnly ? " AND u.status='ACTIVE'" : "") + " ORDER BY u.id")
                .param(id).query(Instructor.class).list();
    }

    List<Long> members(long id, String role) {
        return db.sql("""
                SELECT m.user_id FROM course_members m JOIN users u ON u.id=m.user_id
                WHERE m.course_id=? AND u.role=? ORDER BY m.user_id
                """).params(id, role).query(Long.class).list();
    }

    List<Chapter> chapters(long id) {
        return db.sql("SELECT id,title,position_no FROM chapters WHERE course_id=? ORDER BY position_no")
                .param(id).query(Chapter.class).list();
    }

    long insert(String title, String description) {
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO courses(title,description) VALUES(?,?)")
                .params(title, description).update(key, "id");
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    void update(Summary row) {
        db.sql("UPDATE courses SET title=?,description=?,status=? WHERE id=?")
                .params(row.title(), row.description(), row.status().name(), row.id()).update();
    }

    Chapter append(long courseId, String title) {
        int position = db.sql("SELECT COALESCE(MAX(position_no),0)+1 FROM chapters WHERE course_id=?")
                .param(courseId).query(Integer.class).single();
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO chapters(course_id,title,position_no) VALUES(?,?,?)")
                .params(courseId, title, position).update(key, "id");
        return new Chapter(Objects.requireNonNull(key.getKey()).longValue(), title, position);
    }

    void replaceMembers(long courseId, String role, Map<Long, String> wanted) {
        var existing = new java.util.HashSet<>(members(courseId, role));
        var added = wanted.keySet().stream().filter(id -> !existing.contains(id)).toList();
        if (!added.isEmpty()) {
            long eligible = db.sql("SELECT COUNT(*) FROM users WHERE role=:role AND status='ACTIVE' AND id IN (:ids)")
                    .param("role",role).param("ids",added).query(Long.class).single();
            if (eligible != added.size()) throw PlatformException.invalid("请选择已启用且角色匹配的账号");
        }
        for (long id : existing) {
            if (!wanted.containsKey(id)) {
                try {
                    db.sql("DELETE FROM course_members WHERE course_id=? AND user_id=?").params(courseId,id).update();
                } catch (DataIntegrityViolationException ex) {
                    throw PlatformException.conflict("这位教师已有教学记录，请保留其课程成员身份");
                }
            } else if (role.equals("TEACHER")) {
                db.sql("UPDATE course_members SET responsibility=? WHERE course_id=? AND user_id=?")
                        .params(wanted.get(id), courseId, id).update();
            }
        }
        for (long id : added) {
            db.sql("INSERT INTO course_members(course_id,user_id,responsibility) VALUES(?,?,?)")
                    .params(courseId, id, wanted.get(id)).update();
        }
    }
}
