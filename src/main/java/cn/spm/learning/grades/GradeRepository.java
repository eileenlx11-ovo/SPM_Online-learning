package cn.spm.learning.grades;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Repository
class GradeRepository {
    private final JdbcClient db;
    private final ObjectMapper json;
    GradeRepository(JdbcClient db, ObjectMapper json) { this.db = db; this.json = json; }

    record User(long id, String displayName, String role) {}
    record Course(long id, String title, String status) {}
    record Mistake(int positionNo, String type, String answerText, String correctAnswer, List<String> options) {}
    record Quiz(long id, String title, long courseId, String courseTitle, Instant publishedAt, long submittedCount, long pendingCount) {}
    record Item(int positionNo, String type, String content, BigDecimal points, BigDecimal score, String feedback) {}
    record Grade(long attemptId, long quizId, String title, long courseId, String courseTitle, long studentId,
                 String displayName, int attemptNo, Instant submittedAt, Instant publishedAt,
                 List<Item> items, BigDecimal totalScore) {}
    record Homework(long studentId, long assignmentId, String title, Long submissionId,
                    BigDecimal score, BigDecimal maxScore, String feedback) {}
    record Chapter(String title, long completed) {}

    Optional<User> user(long id) {
        return db.sql("SELECT id, display_name, role FROM users WHERE id=? AND status='ACTIVE'")
                .param(id).query(User.class).optional();
    }

    List<Course> courses(long user) {
        return db.sql("""
                SELECT c.id,c.title,c.status FROM courses c JOIN course_members m ON m.course_id=c.id
                WHERE m.user_id=? ORDER BY c.status,c.id DESC
                """).param(user).query(Course.class).list();
    }

    private static final String QUIZZES = """
            SELECT q.id,q.title,q.course_id,c.title AS course_title,p.published_at,
              (SELECT COUNT(*) FROM attempts a WHERE a.quiz_id=q.id AND a.status<>'DRAFT') AS submitted_count,
              (SELECT COUNT(*) FROM attempts a WHERE a.quiz_id=q.id AND a.status='SUBMITTED') AS pending_count
            FROM quizzes q JOIN courses c ON c.id=q.course_id
            JOIN course_members m ON m.course_id=c.id
            LEFT JOIN grade_publications p ON p.quiz_id=q.id
            WHERE m.user_id=? AND q.status='PUBLISHED'
            """;

    List<Quiz> quizzes(long teacher) {
        return db.sql(QUIZZES + " ORDER BY q.id DESC").param(teacher).query(Quiz.class).list();
    }

    Quiz quiz(long teacher, long id) {
        return db.sql(QUIZZES + " AND q.id=?").params(teacher,id).query(Quiz.class).single();
    }

    void lock(long id) {
        db.sql("SELECT id FROM quizzes WHERE id=? FOR UPDATE").param(id).query(Long.class).single();
        db.sql("SELECT id FROM attempts WHERE quiz_id=? FOR UPDATE").param(id).query(Long.class).list();
        db.sql("SELECT attempt_id FROM answers WHERE quiz_id=? FOR UPDATE").param(id).query(Long.class).list();
    }

    // 发布会锁定整份测验。名单决定展示范围，但不能排除退课前已经提交的答卷。
    boolean hasUnfinishedAttempt(long quiz) {
        return db.sql("""
                SELECT 1 FROM attempts a
                LEFT JOIN quiz_questions t ON t.quiz_id=a.quiz_id
                LEFT JOIN answers s ON s.attempt_id=a.id AND s.question_id=t.question_id
                WHERE a.quiz_id=? AND a.status<>'DRAFT'
                  AND (a.status<>'GRADED' OR s.score IS NULL)
                LIMIT 1
                """).param(quiz).query(Integer.class).optional().isPresent();
    }

    void publish(long id, long teacher) {
        db.sql("INSERT INTO grade_publications(quiz_id,published_by) VALUES (?,?)").params(id,teacher).update();
    }

    List<User> students(long course) {
        return db.sql("""
                SELECT u.id,u.display_name,u.role FROM course_members m JOIN users u ON u.id=m.user_id
                WHERE m.course_id=? AND u.role='STUDENT' ORDER BY u.id
                """).param(course).query(User.class).list();
    }

    List<Homework> homework(long course) {
        return db.sql("""
                SELECT m.user_id AS student_id,a.id AS assignment_id,a.title,s.id AS submission_id,
                       s.score,a.max_score,s.feedback
                FROM assignments a JOIN course_members m ON m.course_id=a.course_id
                JOIN users u ON u.id=m.user_id AND u.role='STUDENT'
                LEFT JOIN submissions s ON s.assignment_id=a.id AND s.student_id=m.user_id
                WHERE a.course_id=? AND a.status='PUBLISHED' ORDER BY a.id,m.user_id
                """).param(course).query(Homework.class).list();
    }

    List<Chapter> chapters(long course) {
        return db.sql("""
                SELECT c.title,COUNT(u.id) AS completed FROM chapters c
                LEFT JOIN learning_progress l ON l.chapter_id=c.id AND l.completed=TRUE
                LEFT JOIN course_members m ON m.user_id=l.student_id AND m.course_id=c.course_id
                LEFT JOIN users u ON u.id=m.user_id AND u.role='STUDENT'
                WHERE c.course_id=? GROUP BY c.id,c.title,c.position_no ORDER BY c.position_no
                """).param(course).query(Chapter.class).list();
    }

    // 仅在确认本人这次成绩可见后读取试卷快照。错题本按题号合并，不能用来还原某一次作答。
    List<Mistake> mistakes(long student, long attempt) {
        return db.sql("""
                SELECT t.position_no,t.type,s.answer_text,t.correct_answer,t.options_json
                FROM attempts a JOIN answers s ON s.attempt_id=a.id
                JOIN quiz_questions t ON t.quiz_id=a.quiz_id AND t.question_id=s.question_id
                JOIN grade_publications p ON p.quiz_id=a.quiz_id AND a.graded_at<=p.published_at
                WHERE a.student_id=? AND a.id=? AND a.status='GRADED' AND s.score<t.points
                    AND t.type <> 'SHORT'
                ORDER BY t.position_no
                """).params(student,attempt).query((rs,row) -> new Mistake(rs.getInt("position_no"),rs.getString("type"),
                rs.getString("answer_text"),rs.getString("correct_answer"),options(rs.getString("options_json")))).list();
    }

    private List<String> options(String text) {
        if (text == null) return List.of();
        try {
            return json.readValue(text, new TypeReference<List<String>>() {});
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("试卷选项格式错误",invalid);
        }
    }

    // 从试卷快照出发左连接每题，缺答与未批都保留 null。按答卷编号分组，避免多次作答串分。
    List<Grade> grades(long user, Long quiz, Long attempt) {
        String filter = quiz == null
                ? " AND a.student_id=:user AND p.quiz_id IS NOT NULL AND a.graded_at<=p.published_at"
                : " AND q.id=:quiz";
        if (attempt != null) filter += " AND a.id=:attempt";
        var sql = db.sql("""
                SELECT a.id,a.quiz_id,q.title,q.course_id,c.title AS course_title,a.student_id,u.display_name,
                       a.attempt_no,a.submitted_at,p.published_at,a.status,
                       t.position_no,t.type,t.content,t.points,s.score,s.feedback
                FROM attempts a JOIN users u ON u.id=a.student_id AND u.role='STUDENT'
                JOIN quizzes q ON q.id=a.quiz_id JOIN courses c ON c.id=q.course_id
                JOIN course_members m ON m.course_id=c.id AND m.user_id=:user
                JOIN course_members roster ON roster.course_id=c.id AND roster.user_id=a.student_id
                LEFT JOIN grade_publications p ON p.quiz_id=q.id
                LEFT JOIN quiz_questions t ON t.quiz_id=q.id
                LEFT JOIN answers s ON s.attempt_id=a.id AND s.question_id=t.question_id
                WHERE a.status<>'DRAFT' AND q.status='PUBLISHED'
                """ + filter + " ORDER BY p.published_at DESC,a.id,t.position_no").param("user",user);
        if (quiz != null) sql.param("quiz",quiz);
        if (attempt != null) sql.param("attempt",attempt);
        return sql.query(rs -> {
            var result = new ArrayList<Grade>();
            boolean more = rs.next();
            while (more) {
                long id = rs.getLong("id");
                var items = new ArrayList<Item>();
                var grade = new Grade(id,rs.getLong("quiz_id"),rs.getString("title"),
                        rs.getLong("course_id"),rs.getString("course_title"),rs.getLong("student_id"),rs.getString("display_name"),
                        rs.getInt("attempt_no"),rs.getTimestamp("submitted_at").toInstant(),
                        rs.getTimestamp("published_at")==null ? null : rs.getTimestamp("published_at").toInstant(),
                        items,null);
                boolean complete = "GRADED".equals(rs.getString("status"));
                do {
                    if (rs.getObject("position_no") != null) {
                        items.add(new Item(rs.getInt("position_no"),rs.getString("type"),rs.getString("content"),
                                rs.getBigDecimal("points"),rs.getBigDecimal("score"),rs.getString("feedback")));
                    }
                    more = rs.next();
                } while (more && rs.getLong("id")==id);
                if (complete && !items.isEmpty() && items.stream().allMatch(i -> i.score()!=null)) {
                    grade = new Grade(id,grade.quizId(),grade.title(),grade.courseId(),grade.courseTitle(),grade.studentId(),
                            grade.displayName(),grade.attemptNo(),grade.submittedAt(),grade.publishedAt(),items,
                            items.stream().map(Item::score).reduce(BigDecimal.ZERO,BigDecimal::add));
                }
                if (quiz != null || grade.totalScore()!=null) result.add(grade);
            }
            return result;
        });
    }
}
