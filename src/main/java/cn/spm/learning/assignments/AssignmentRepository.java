package cn.spm.learning.assignments;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 作业模块的数据访问：只操作 assignments、submissions、stored_files（只读账户信息与课程信息）。全部使用参数化 SQL。 */
@Repository
class AssignmentRepository {
    private final JdbcClient db;

    AssignmentRepository(JdbcClient db) {
        this.db = db;
    }

    record UserRow(long id, String loginName, String displayName, String role, String status) {}

    record CourseRow(long id, String title, String status) {}

    record AssignmentRow(long id, long courseId, long teacherId, String title, String description,
                         Long attachmentFileId, BigDecimal maxScore, Instant dueAt, String status) {}

    record SubmissionRow(long id, long assignmentId, long courseId, String assignmentTitle, long studentId,
                         String studentLoginName, String studentName, long fileId, Instant submittedAt,
                         BigDecimal maxScore, BigDecimal score, String feedback) {}

    record CourseStudentRow(long id, String loginName, String displayName) {}

    // ---------- 用户与课程（只读） ----------

    Optional<UserRow> findUser(long userId) {
        return db.sql("SELECT id, login_name, display_name, role, status FROM users WHERE id = ?")
                .param(userId)
                .query((rs, row) -> new UserRow(
                        rs.getLong("id"),
                        rs.getString("login_name"),
                        rs.getString("display_name"),
                        rs.getString("role"),
                        rs.getString("status")))
                .optional();
    }

    Optional<CourseRow> findCourse(long courseId) {
        return db.sql("SELECT id, title, status FROM courses WHERE id = ?")
                .param(courseId)
                .query((rs, row) -> new CourseRow(rs.getLong("id"), rs.getString("title"), rs.getString("status")))
                .optional();
    }

    boolean isCourseMember(long courseId, long userId) {
        return db.sql("SELECT COUNT(*) FROM course_members WHERE course_id = ? AND user_id = ?")
                .params(courseId, userId)
                .query(Integer.class)
                .single() > 0;
    }

    List<CourseStudentRow> listCourseStudents(long courseId) {
        return db.sql("""
                SELECT u.id, u.login_name, u.display_name
                FROM course_members cm JOIN users u ON u.id = cm.user_id
                WHERE cm.course_id = ? AND u.role = 'STUDENT'
                ORDER BY u.id
                """)
                .param(courseId)
                .query((rs, row) -> new CourseStudentRow(rs.getLong("id"), rs.getString("login_name"), rs.getString("display_name")))
                .list();
    }

    // ---------- 作业 ----------

    Optional<AssignmentRow> findAssignment(long assignmentId) {
        return db.sql("""
                SELECT id, course_id, teacher_id, title, description, attachment_file_id, max_score, due_at, status
                FROM assignments WHERE id = ?
                """)
                .param(assignmentId)
                .query((rs, row) -> mapAssignment(rs))
                .optional();
    }

    List<AssignmentRow> listAssignments(long courseId, boolean includeDrafts) {
        String sql = """
                SELECT id, course_id, teacher_id, title, description, attachment_file_id, max_score, due_at, status
                FROM assignments WHERE course_id = ?
                """ + (includeDrafts ? "" : " AND status = 'PUBLISHED'") + " ORDER BY id";
        return db.sql(sql).param(courseId).query((rs, row) -> mapAssignment(rs)).list();
    }

    long insertAssignment(long courseId, long teacherId, String title, String description, Long attachmentFileId,
                          BigDecimal maxScore, Instant dueAt, String status) {
        KeyHolder keys = new GeneratedKeyHolder();
        if (attachmentFileId == null) {
            db.sql("""
                    INSERT INTO assignments (course_id, teacher_id, title, description, max_score, due_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(courseId, teacherId, title, description, maxScore, Timestamp.from(dueAt), status)
                    .update(keys);
        } else {
            db.sql("""
                    INSERT INTO assignments (course_id, teacher_id, title, description, attachment_file_id, max_score, due_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(courseId, teacherId, title, description, attachmentFileId, maxScore, Timestamp.from(dueAt), status)
                    .update(keys);
        }
        return generatedKey(keys);
    }

    int updateAssignment(long id, String title, String description, Instant dueAt, BigDecimal maxScore) {
        return db.sql("UPDATE assignments SET title = ?, description = ?, due_at = ?, max_score = ? WHERE id = ?")
                .params(title, description, Timestamp.from(dueAt), maxScore, id)
                .update();
    }

    int updateAttachment(long id, long attachmentFileId) {
        return db.sql("UPDATE assignments SET attachment_file_id = ? WHERE id = ?")
                .params(attachmentFileId, id)
                .update();
    }

    int publishAssignment(long id) {
        return db.sql("UPDATE assignments SET status = 'PUBLISHED' WHERE id = ? AND status = 'DRAFT'")
                .param(id)
                .update();
    }

    long countSubmissions(long assignmentId) {
        return db.sql("SELECT COUNT(*) FROM submissions WHERE assignment_id = ?")
                .param(assignmentId)
                .query(Long.class)
                .single();
    }

    long countGraded(long assignmentId) {
        return db.sql("SELECT COUNT(*) FROM submissions WHERE assignment_id = ? AND score IS NOT NULL")
                .param(assignmentId)
                .query(Long.class)
                .single();
    }

    // ---------- 文件元数据（stored_files，表归 D 负责，此处只按已约定结构读元数据） ----------

    Optional<StoredFileMeta> findFile(long fileId) {
        return db.sql("""
                SELECT id, uploaded_by, original_name, storage_key, content_type, size_bytes
                FROM stored_files WHERE id = ?
                """)
                .param(fileId)
                .query((rs, row) -> new StoredFileMeta(
                        rs.getLong("id"),
                        rs.getLong("uploaded_by"),
                        rs.getString("original_name"),
                        rs.getString("storage_key"),
                        rs.getString("content_type"),
                        rs.getLong("size_bytes")))
                .optional();
    }

    long insertFile(long uploadedBy, String originalName, String storageKey, String contentType, long sizeBytes) {
        KeyHolder keys = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO stored_files (uploaded_by, original_name, storage_key, content_type, size_bytes)
                VALUES (?, ?, ?, ?, ?)
                """)
                .params(uploadedBy, originalName, storageKey, contentType, sizeBytes)
                .update(keys);
        return generatedKey(keys);
    }

    /** 删除不再被任何业务引用的文件元数据；仍被引用时不删除。 */
    int deleteFileIfUnused(long fileId) {
        return db.sql("""
                DELETE FROM stored_files
                WHERE id = ?
                  AND NOT EXISTS (SELECT 1 FROM submissions WHERE file_id = ?)
                  AND NOT EXISTS (SELECT 1 FROM assignments WHERE attachment_file_id = ?)
                  AND NOT EXISTS (SELECT 1 FROM materials WHERE file_id = ?)
                  AND NOT EXISTS (SELECT 1 FROM users WHERE avatar_file_id = ?)
                """)
                .params(fileId, fileId, fileId, fileId, fileId)
                .update();
    }

    // ---------- 提交与评分 ----------

    Optional<SubmissionRow> findSubmission(long submissionId) {
        return db.sql(SUBMISSION_SELECT + " WHERE s.id = ?")
                .param(submissionId)
                .query((rs, row) -> mapSubmission(rs))
                .optional();
    }

    Optional<SubmissionRow> findSubmissionByStudent(long assignmentId, long studentId) {
        return db.sql(SUBMISSION_SELECT + " WHERE s.assignment_id = ? AND s.student_id = ?")
                .params(assignmentId, studentId)
                .query((rs, row) -> mapSubmission(rs))
                .optional();
    }

    List<SubmissionRow> listSubmissionsByAssignment(long assignmentId) {
        return db.sql(SUBMISSION_SELECT + " WHERE s.assignment_id = ? ORDER BY s.submitted_at, s.id")
                .param(assignmentId)
                .query((rs, row) -> mapSubmission(rs))
                .list();
    }

    List<SubmissionRow> listSubmissionsByStudent(long studentId, Long courseId) {
        String sql = SUBMISSION_SELECT + " WHERE s.student_id = ?"
                + " AND EXISTS (SELECT 1 FROM course_members m WHERE m.course_id = a.course_id AND m.user_id = s.student_id)"
                + (courseId == null ? "" : " AND a.course_id = ?")
                + " ORDER BY s.submitted_at DESC, s.id DESC";
        if (courseId == null) {
            return db.sql(sql).param(studentId).query((rs, row) -> mapSubmission(rs)).list();
        }
        return db.sql(sql).params(studentId, courseId).query((rs, row) -> mapSubmission(rs)).list();
    }

    long insertSubmission(long assignmentId, long studentId, long fileId, Instant submittedAt, BigDecimal maxScore) {
        KeyHolder keys = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO submissions (assignment_id, student_id, file_id, submitted_at, max_score)
                VALUES (?, ?, ?, ?, ?)
                """)
                .params(assignmentId, studentId, fileId, Timestamp.from(submittedAt), maxScore)
                .update(keys);
        return generatedKey(keys);
    }

    /** 截止前覆盖提交：替换文件与时间，并清空原有评分，等待教师重新批改。 */
    int updateSubmissionFile(long submissionId, long fileId, Instant submittedAt, BigDecimal maxScore) {
        return db.sql("""
                UPDATE submissions
                SET file_id = ?, submitted_at = ?, max_score = ?, score = NULL, feedback = NULL
                WHERE id = ?
                """)
                .params(fileId, Timestamp.from(submittedAt), maxScore, submissionId)
                .update();
    }

    /** 保存评分与评语，重复保存时覆盖原值，不累加。 */
    int updateGrade(long submissionId, long fileId, BigDecimal score, String feedback) {
        if (feedback == null) {
            return db.sql("UPDATE submissions SET score = ?, feedback = NULL WHERE id = ? AND file_id = ?")
                    .params(score, submissionId, fileId)
                    .update();
        }
        return db.sql("UPDATE submissions SET score = ?, feedback = ? WHERE id = ? AND file_id = ?")
                .params(score, feedback, submissionId, fileId)
                .update();
    }

    List<AssignmentGradeRecord> listGradeRecordsByCourse(long courseId) {
        return db.sql("""
                SELECT s.id AS submission_id, s.assignment_id, a.title AS assignment_title, a.course_id,
                       s.student_id, u.login_name, u.display_name AS student_name,
                       s.max_score, s.score, s.feedback, s.submitted_at
                FROM submissions s
                JOIN assignments a ON a.id = s.assignment_id
                JOIN users u ON u.id = s.student_id
                WHERE a.course_id = ?
                ORDER BY a.id, s.id
                """)
                .param(courseId)
                .query((rs, row) -> new AssignmentGradeRecord(
                        rs.getLong("submission_id"),
                        rs.getLong("assignment_id"),
                        rs.getString("assignment_title"),
                        rs.getLong("course_id"),
                        rs.getLong("student_id"),
                        rs.getString("login_name"),
                        rs.getString("student_name"),
                        rs.getBigDecimal("max_score"),
                        rs.getBigDecimal("score"),
                        rs.getString("feedback"),
                        rs.getTimestamp("submitted_at").toInstant(),
                        rs.getBigDecimal("score") == null ? "SUBMITTED" : "GRADED"))
                .list();
    }

    // ---------- 内部工具 ----------

    private static final String SUBMISSION_SELECT = """
            SELECT s.id, s.assignment_id, a.course_id, a.title AS assignment_title, s.student_id,
                   u.login_name AS student_login_name, u.display_name AS student_name,
                   s.file_id, s.submitted_at, s.max_score, s.score, s.feedback
            FROM submissions s
            JOIN assignments a ON a.id = s.assignment_id
            JOIN users u ON u.id = s.student_id
            """;

    private static AssignmentRow mapAssignment(ResultSet rs) throws SQLException {
        long attachment = rs.getLong("attachment_file_id");
        Long attachmentFileId = rs.wasNull() ? null : attachment;
        return new AssignmentRow(
                rs.getLong("id"),
                rs.getLong("course_id"),
                rs.getLong("teacher_id"),
                rs.getString("title"),
                rs.getString("description"),
                attachmentFileId,
                rs.getBigDecimal("max_score"),
                rs.getTimestamp("due_at").toInstant(),
                rs.getString("status"));
    }

    private static SubmissionRow mapSubmission(ResultSet rs) throws SQLException {
        return new SubmissionRow(
                rs.getLong("id"),
                rs.getLong("assignment_id"),
                rs.getLong("course_id"),
                rs.getString("assignment_title"),
                rs.getLong("student_id"),
                rs.getString("student_login_name"),
                rs.getString("student_name"),
                rs.getLong("file_id"),
                rs.getTimestamp("submitted_at").toInstant(),
                rs.getBigDecimal("max_score"),
                rs.getBigDecimal("score"),
                rs.getString("feedback"));
    }

    private static long generatedKey(KeyHolder keys) {
        Map<String, Object> map = keys.getKeys();
        if (map != null) {
            for (String name : new String[]{"id", "ID", "GENERATED_KEY"}) {
                Object value = map.get(name);
                if (value instanceof Number number) {
                    return number.longValue();
                }
            }
            if (map.size() == 1) {
                Object value = map.values().iterator().next();
                if (value instanceof Number number) {
                    return number.longValue();
                }
            }
        }
        Number key = keys.getKey();
        if (key == null) {
            throw new IllegalStateException("未能取得新记录的主键");
        }
        return key.longValue();
    }
}
