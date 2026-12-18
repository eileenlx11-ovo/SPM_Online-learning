package cn.spm.learning.assignments;

import java.math.BigDecimal;
import java.time.Instant;

/** 交给 H（成绩与学情）按课程汇总的作业成绩记录，一条对应一次提交；缺交由 H 对照课程学生名单自行判断。 */
public record AssignmentGradeRecord(
        long submissionId,
        long assignmentId,
        String assignmentTitle,
        long courseId,
        long studentId,
        String studentLoginName,
        String studentName,
        BigDecimal maxScore,
        BigDecimal score,
        String feedback,
        Instant submittedAt,
        String status) {}
