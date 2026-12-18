package cn.spm.learning.assignments;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 作业详情/列表项。教师视图返回 submissionCount、gradedCount；学生视图返回 mySubmission。
 * 接口字段使用小驼峰，时间使用 UTC 的 ISO 8601 字符串。
 */
public record AssignmentView(
        long id,
        long courseId,
        long teacherId,
        String title,
        String description,
        BigDecimal maxScore,
        Instant dueAt,
        String status,
        boolean overdue,
        AttachmentView attachment,
        SubmissionSummary mySubmission,
        Long submissionCount,
        Long gradedCount) {

    public record AttachmentView(long fileId, String originalName, long sizeBytes, String contentType) {}

    public record SubmissionSummary(long id, String status, BigDecimal score, BigDecimal maxScore,
                                    String feedback, Instant submittedAt, long fileId, String originalName) {}
}
