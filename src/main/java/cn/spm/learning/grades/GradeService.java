package cn.spm.learning.grades;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.platform.AuditLog;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

import static cn.spm.learning.grades.GradeRepository.*;

@Service
@Transactional(readOnly = true)
class GradeService {
    private final GradeRepository repo;
    private final CurrentUser identity;
    private final AuditLog audit;

    GradeService(GradeRepository repo, CurrentUser identity, AuditLog audit) {
        this.repo = repo;
        this.identity = identity;
        this.audit = audit;
    }

    static class Failure extends RuntimeException {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }

    record Context(User user, List<Course> courses, List<Quiz> quizzes) {}
    record Learning(List<User> students, List<Homework> homework, List<Chapter> chapters) {}
    record Report(Quiz quiz, List<User> students, List<Grade> grades, List<Homework> homework,
                  List<Chapter> chapters, long submitted, long pending, BigDecimal average,
                  boolean gradingComplete) {}
    record Publication(long quizId, Instant publishedAt) {}

    private User require(String role) {
        long id = identity.requireId();
        var user = repo.user(id).orElseThrow(() -> new Failure(403,"账号不可用"));
        if (role != null && !role.equals(user.role())) throw new Failure(403,"当前身份无权操作");
        return user;
    }

    Context context() {
        var user = require(null);
        return new Context(user,repo.courses(user.id()),"TEACHER".equals(user.role()) ? repo.quizzes(user.id()) : List.of());
    }

    List<Grade> mine(Long attempt) {
        return repo.grades(require("STUDENT").id(),null,attempt);
    }

    Grade mineById(long attempt) {
        var grades = mine(attempt);
        if (grades.isEmpty()) throw new Failure(404,"找不到对应的资源");
        return grades.getFirst();
    }

    List<Mistake> mistakes(long attempt) {
        var grade = mineById(attempt);
        return repo.mistakes(grade.studentId(),grade.attemptId());
    }

    Learning learning(long course) {
        long teacher = require("TEACHER").id();
        if (repo.courses(teacher).stream().noneMatch(c -> c.id()==course))
            throw new Failure(404,"找不到对应的资源");
        return new Learning(repo.students(course),repo.homework(course),repo.chapters(course));
    }

    Report report(long id) {
        long teacher = require("TEACHER").id();
        var quiz = repo.quiz(teacher,id);
        var grades = repo.grades(teacher,id,null);
        long pending = grades.stream().filter(g -> g.totalScore()==null).count();
        long submitted = grades.stream().map(Grade::studentId).distinct().count();
        // 多次提交按答卷计算均分，人数去重。待批期间不显示最终均分。
        boolean complete = pending==0 && !grades.isEmpty() && !repo.hasUnfinishedAttempt(id);
        var average = !complete ? null :
                grades.stream().map(Grade::totalScore).reduce(BigDecimal.ZERO,BigDecimal::add)
                        .divide(BigDecimal.valueOf(grades.size()),2,RoundingMode.HALF_UP);
        return new Report(quiz,repo.students(quiz.courseId()),grades,repo.homework(quiz.courseId()),
                repo.chapters(quiz.courseId()),submitted,pending,average,complete);
    }

    // MySQL 等待行锁后需要读取刚提交的评分及发布记录。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Publication publish(long id, String token) {
        long teacher = require("TEACHER").id();
        identity.requireCsrf(token);
        repo.quiz(teacher,id);
        repo.lock(id);
        var quiz = repo.quiz(teacher,id);
        if (quiz.publishedAt()!=null) return new Publication(id,quiz.publishedAt());

        var grades = repo.grades(teacher,id,null);
        if (grades.isEmpty()) throw new Failure(409,"还没有提交的答卷");
        if (repo.hasUnfinishedAttempt(id))
            throw new Failure(409,"仍有待批或缺少评分的题目，无法发布");
        repo.publish(id,teacher);
        audit.record(teacher, AuditLog.Action.PUBLISH, AuditLog.Target.GRADE, id, true);
        return new Publication(id,repo.quiz(teacher,id).publishedAt());
    }

    String csv(long id) {
        long teacher = require("TEACHER").id();
        var quiz = repo.quiz(teacher,id);
        var grades = repo.grades(teacher,id,null);
        if (grades.isEmpty() || grades.stream().anyMatch(g -> g.totalScore()==null) || repo.hasUnfinishedAttempt(id))
            throw new Failure(409,"请在全部答卷批改完成后导出");
        var out = new StringBuilder("\uFEFF测验,学生编号,姓名,答卷编号,提交时间");
        for (var item : grades.getFirst().items()) out.append(",第").append(item.positionNo()).append("题");
        out.append(",总分\r\n");
        for (var g : grades) {
            out.append(cell(quiz.title())).append(',').append(g.studentId()).append(',')
                    .append(cell(g.displayName())).append(',').append(g.attemptId()).append(',').append(g.submittedAt());
            for (var item : g.items()) out.append(',').append(item.score().toPlainString());
            out.append(',').append(g.totalScore().toPlainString()).append("\r\n");
        }
        return out.toString();
    }

    private static String cell(String value) {
        String trimmed = value.stripLeading();
        if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0))>=0) value = "'" + value;
        return "\"" + value.replace("\"","\"\"") + "\"";
    }
}
