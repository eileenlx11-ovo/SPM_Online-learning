package cn.spm.learning.assignments;

import java.math.BigDecimal;

/** 一次提交的评分结果。未批改时 score、feedback 为空，status 为 SUBMITTED；批改后 status 为 GRADED。 */
public record SubmissionGrade(
        long submissionId,
        long assignmentId,
        long studentId,
        BigDecimal maxScore,
        BigDecimal score,
        String feedback,
        String status) {}
