package cn.spm.learning.assignments;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 教师端提交列表的一行。includeMissing=true 时会补充未提交的学生：
 * 此时 id、fileId 等为空，submitted=false，status 为 NOT_SUBMITTED，分数为空（用于区分缺交与零分）。
 */
public record TeacherSubmissionRow(
        Long id,
        long assignmentId,
        long studentId,
        String studentLoginName,
        String studentName,
        boolean submitted,
        Instant submittedAt,
        Long fileId,
        String originalName,
        Long sizeBytes,
        String contentType,
        String status,
        BigDecimal maxScore,
        BigDecimal score,
        String feedback) {}
