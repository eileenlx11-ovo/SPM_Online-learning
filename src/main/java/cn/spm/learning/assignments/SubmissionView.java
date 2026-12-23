package cn.spm.learning.assignments;

import java.math.BigDecimal;
import java.time.Instant;

/** 学生本人的一次提交（含评分与教师评语）。status 取值 SUBMITTED（已提交待批）或 GRADED（已批改）。 */
public record SubmissionView(
        long id,
        long assignmentId,
        long courseId,
        String assignmentTitle,
        long studentId,
        String studentName,
        String loginName,
        long fileId,
        String originalName,
        long sizeBytes,
        String contentType,
        Instant submittedAt,
        String status,
        BigDecimal maxScore,
        BigDecimal score,
        String feedback) {}
