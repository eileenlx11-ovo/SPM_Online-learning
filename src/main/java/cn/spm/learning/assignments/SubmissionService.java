package cn.spm.learning.assignments;

import cn.spm.learning.platform.AuditLog;
import cn.spm.learning.platform.SubmissionGuard;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 学生提交与教师批改：
 * WBS 1.2.2.2 文件提交、1.2.2.3 提交记录、1.2.2.4 查看教师评语、1.3.3.2 截止校验、
 * 1.3.3.3 批量下载提交文件、1.3.3.4 作业评分与评语。
 */
@Service
class SubmissionService implements AssignmentGradeReader {
    private static final int MAX_FEEDBACK_LENGTH = 2000;

    private final AssignmentRepository repo;
    private final AssignmentAccess access;
    private final StoredFileGateway files;
    private final SubmissionGuard submissionGuard;
    private final AuditLog audit;

    SubmissionService(AssignmentRepository repo, AssignmentAccess access, StoredFileGateway files,
                      SubmissionGuard submissionGuard, AuditLog audit) {
        this.repo = repo;
        this.access = access;
        this.files = files;
        this.submissionGuard = submissionGuard;
        this.audit = audit;
    }

    /** 评分请求体：fileId 为教师打开的文件，score 必填且不超过满分，feedback 为教师评语原文。 */
    record GradeRequest(BigDecimal score, String feedback, Long fileId) {}

    /**
     * 提交（或截止前覆盖提交）作业文件。
     * content 不为空时来自 multipart 直接上传；否则按 fileId 关联已上传的文件。
     */
    @Transactional
    SubmissionView submit(long assignmentId, Long fileId, byte[] content, String originalName, String contentType,
                          AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow assignment = requireAssignment(assignmentId);
        AssignmentRepository.CourseRow course = access.requireStudentInCourse(assignment.courseId(), actor);
        if (!"PUBLISHED".equals(assignment.status())) {
            throw ApiException.notFound("作业不存在或尚未发布");
        }
        if ("ARCHIVED".equals(course.status())) {
            throw ApiException.conflict("课程已归档，不能提交作业");
        }
        Instant now = Instant.now();
        if (now.isAfter(assignment.dueAt())) {
            throw ApiException.conflict("作业已截止，不能提交或覆盖");
        }
        // 与 A 的归档操作互斥：课程已归档时返回 409，事务提交前一直持有课程锁
        submissionGuard.assignment(assignmentId);

        StoredFileMeta newFile;
        boolean createdNewFile = false;
        if (content != null) {
            String name = UploadRules.safeOriginalName(originalName);
            if (content.length == 0) {
                throw ApiException.invalid("文件内容为空，无法提交");
            }
            if (content.length > UploadRules.MAX_SIZE) {
                throw ApiException.invalid("文件不能超过 30 MB");
            }
            StoredFileInfo info = files.store(actor.id(), name, UploadRules.contentType(contentType), content,
                    StoredFileGateway.Purpose.SUBMISSION, assignment.courseId());
            newFile = requireFile(info.fileId());
            createdNewFile = true;
        } else {
            if (fileId == null || fileId <= 0) {
                throw ApiException.invalid("请上传要提交的文件");
            }
            newFile = repo.findFile(fileId)
                    .orElseThrow(() -> ApiException.invalid("提交的文件不存在，请重新上传"));
            if (newFile.uploadedBy() != actor.id()) {
                throw ApiException.invalid("只能提交本人上传的文件");
            }
            if (!files.belongsTo(newFile, StoredFileGateway.Purpose.SUBMISSION, assignment.courseId())) {
                throw ApiException.invalid("请为当前课程重新上传提交文件");
            }
            if (newFile.sizeBytes() <= 0) {
                throw ApiException.invalid("文件内容为空，无法提交");
            }
        }

        try {
            return saveSubmission(assignment, actor, newFile, now);
        } catch (RuntimeException ex) {
            // 本次事务会回滚，刚写入的新文件内容也一并清理，避免留下无主文件
            if (createdNewFile) {
                files.deleteContent(newFile.storageKey());
            }
            throw ex;
        }
    }

    private SubmissionView saveSubmission(AssignmentRepository.AssignmentRow assignment, AssignmentAccess.Actor actor,
                                          StoredFileMeta newFile, Instant now) {
        AssignmentRepository.SubmissionRow existing =
                repo.findSubmissionByStudent(assignment.id(), actor.id()).orElse(null);
        long submissionId;
        if (existing == null) {
            try {
                submissionId = repo.insertSubmission(assignment.id(), actor.id(), newFile.id(), now, assignment.maxScore());
            } catch (DuplicateKeyException ex) {
                throw ApiException.conflict("请勿重复提交，请刷新后查看提交记录");
            }
        } else {
            long oldFileId = existing.fileId();
            String oldStorageKey = oldFileId == newFile.id()
                    ? null
                    : repo.findFile(oldFileId).map(StoredFileMeta::storageKey).orElse(null);
            // 截止前重新提交：替换为新文件并清空旧评分，截止时间已在上面校验
            repo.updateSubmissionFile(existing.id(), newFile.id(), now, assignment.maxScore());
            submissionId = existing.id();
            if (oldStorageKey != null) {
                int removed = repo.deleteFileIfUnused(oldFileId);
                if (removed > 0) {
                    AfterCommit.run(() -> files.deleteContent(oldStorageKey));
                }
            }
        }
        return toView(repo.findSubmission(submissionId)
                .orElseThrow(() -> new IllegalStateException("提交记录保存失败")));
    }

    /** 学生本人的全部提交记录，只能按当前登录身份查询，不接受前端指定学生编号。 */
    @Transactional(readOnly = true)
    List<SubmissionView> mySubmissions(Long courseId, AssignmentAccess.Actor actor) {
        if (!"STUDENT".equals(actor.role())) {
            throw ApiException.forbidden("只有学生可以查看本人的提交记录");
        }
        if (courseId != null) {
            access.requireStudentInCourse(courseId, actor);
        }
        return repo.listSubmissionsByStudent(actor.id(), courseId).stream().map(this::toView).toList();
    }

    /** 查看单条提交：学生只能看本人的，教师只能看本课程的，其他人一律拒绝。 */
    @Transactional(readOnly = true)
    SubmissionView getSubmission(long submissionId, AssignmentAccess.Actor actor) {
        AssignmentRepository.SubmissionRow row = requireSubmission(submissionId);
        requireCanRead(row, actor);
        return toView(row);
    }

    /** 下载某次提交的原件：权限与查看提交相同。 */
    @Transactional(readOnly = true)
    FileDownload downloadSubmissionFile(long submissionId, AssignmentAccess.Actor actor) {
        AssignmentRepository.SubmissionRow row = requireSubmission(submissionId);
        requireCanRead(row, actor);
        StoredFileMeta meta = requireFile(row.fileId());
        return new FileDownload(meta.originalName(), meta.contentType(), files.load(meta));
    }

    /** 教师端提交列表；includeMissing=true 时补充未提交的本课程学生。 */
    @Transactional(readOnly = true)
    List<TeacherSubmissionRow> listForTeacher(long assignmentId, boolean includeMissing, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow assignment = requireAssignment(assignmentId);
        access.requireTeacherOfCourse(assignment.courseId(), actor);
        List<TeacherSubmissionRow> rows = new ArrayList<>();
        Set<Long> submitted = new HashSet<>();
        for (AssignmentRepository.SubmissionRow row : repo.listSubmissionsByAssignment(assignmentId)) {
            submitted.add(row.studentId());
            StoredFileMeta meta = repo.findFile(row.fileId()).orElse(null);
            rows.add(new TeacherSubmissionRow(row.id(), row.assignmentId(), row.studentId(), row.studentLoginName(),
                    row.studentName(), true, row.submittedAt(), row.fileId(),
                    meta == null ? null : meta.originalName(),
                    meta == null ? null : meta.sizeBytes(),
                    meta == null ? null : meta.contentType(),
                    statusOf(row.score()), row.maxScore(), row.score(), row.feedback()));
        }
        if (includeMissing) {
            for (AssignmentRepository.CourseStudentRow student : repo.listCourseStudents(assignment.courseId())) {
                if (submitted.contains(student.id())) {
                    continue;
                }
                rows.add(new TeacherSubmissionRow(null, assignmentId, student.id(), student.loginName(),
                        student.displayName(), false, null, null, null, null, null,
                        "NOT_SUBMITTED", assignment.maxScore(), null, null));
            }
        }
        return rows;
    }

    /** 批量下载某次作业的全部提交原件，打包为 ZIP；同名文件用“提交编号_学生编号_原文件名”区分。 */
    @Transactional(readOnly = true)
    FileDownload archive(long assignmentId, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow assignment = requireAssignment(assignmentId);
        access.requireTeacherOfCourse(assignment.courseId(), actor);
        List<AssignmentRepository.SubmissionRow> rows = repo.listSubmissionsByAssignment(assignmentId);
        if (rows.isEmpty()) {
            throw ApiException.conflict("该作业暂无学生提交，无法批量下载");
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            Set<String> usedNames = new HashSet<>();
            for (AssignmentRepository.SubmissionRow row : rows) {
                StoredFileMeta meta = repo.findFile(row.fileId())
                        .orElseThrow(() -> ApiException.notFound("提交文件不存在：提交编号 " + row.id()));
                byte[] content = files.load(meta);
                zip.putNextEntry(new ZipEntry(uniqueEntryName(row, meta.originalName(), usedNames)));
                zip.write(content);
                zip.closeEntry();
            }
            zip.finish();
            return new FileDownload("assignment-" + assignmentId + "-submissions.zip", "application/zip", out.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("打包提交文件失败", ex);
        }
    }

    /** 保存评分与评语：超出满分、负分和超过两位小数的分数一律拒绝；重复保存覆盖原值。 */
    @Transactional
    SubmissionGrade grade(long submissionId, GradeRequest request, AssignmentAccess.Actor actor) {
        AssignmentRepository.SubmissionRow row = requireSubmission(submissionId);
        access.requireTeacherOfCourse(row.courseId(), actor);
        if (request == null || request.score() == null) {
            throw ApiException.invalid("请填写分数");
        }
        BigDecimal score = request.score();
        if (score.stripTrailingZeros().scale() > 2) {
            throw ApiException.invalid("分数最多保留两位小数");
        }
        if (score.signum() < 0) {
            throw ApiException.invalid("分数不能为负数");
        }
        if (score.compareTo(row.maxScore()) > 0) {
            throw ApiException.invalid("分数不能超过满分 " + row.maxScore().stripTrailingZeros().toPlainString());
        }
        String feedback = request.feedback();
        if (feedback != null) {
            feedback = feedback.strip();
            if (feedback.length() > MAX_FEEDBACK_LENGTH) {
                throw ApiException.invalid("评语不能超过 " + MAX_FEEDBACK_LENGTH + " 字");
            }
            if (feedback.isEmpty()) {
                feedback = null;
            }
        }
        if (request.fileId() == null || request.fileId() <= 0) {
            throw ApiException.invalid("请指定批改时查看的文件编号");
        }
        if (repo.updateGrade(submissionId, request.fileId(), score, feedback) != 1) {
            throw ApiException.conflict("学生已重新提交，请刷新列表，下载最新文件后重新批改");
        }
        // 内容操作日志（WBS 1.4.3.5）：评分与评语的修改记录到对应提交
        audit.record(actor.id(), AuditLog.Action.UPDATE, AuditLog.Target.ASSIGNMENT_GRADE, submissionId, true);
        return toGrade(repo.findSubmission(submissionId)
                .orElseThrow(() -> new IllegalStateException("评分保存失败")));
    }

    /** 读取单条提交的评分结果（学生看本人、教师看本课程）。 */
    @Transactional(readOnly = true)
    SubmissionGrade getGrade(long submissionId, AssignmentAccess.Actor actor) {
        AssignmentRepository.SubmissionRow row = requireSubmission(submissionId);
        requireCanRead(row, actor);
        return toGrade(row);
    }

    // ---------- 交给 H 的读取接口 ----------

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentGradeRecord> listByCourse(long courseId) {
        return repo.listGradeRecordsByCourse(courseId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AssignmentGradeRecord> findBySubmissionId(long submissionId) {
        return repo.findSubmission(submissionId).map(SubmissionService::toRecord);
    }

    // ---------- 内部方法 ----------

    private AssignmentRepository.AssignmentRow requireAssignment(long assignmentId) {
        return repo.findAssignment(assignmentId)
                .orElseThrow(() -> ApiException.notFound("作业不存在"));
    }

    private AssignmentRepository.SubmissionRow requireSubmission(long submissionId) {
        return repo.findSubmission(submissionId)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
    }

    private StoredFileMeta requireFile(long fileId) {
        return repo.findFile(fileId).orElseThrow(() -> ApiException.notFound("文件不存在"));
    }

    private void requireCanRead(AssignmentRepository.SubmissionRow row, AssignmentAccess.Actor actor) {
        if ("STUDENT".equals(actor.role())) {
            // 不属于本人的记录按不存在处理，不暴露他人提交是否存在
            if (row.studentId() != actor.id()) {
                throw ApiException.notFound("提交记录不存在");
            }
            access.requireStudentInCourse(row.courseId(), actor);
            return;
        }
        if ("TEACHER".equals(actor.role())) {
            access.requireTeacherOfCourse(row.courseId(), actor);
            return;
        }
        throw ApiException.forbidden("无权查看该提交记录");
    }

    private SubmissionView toView(AssignmentRepository.SubmissionRow row) {
        StoredFileMeta meta = repo.findFile(row.fileId()).orElse(null);
        return new SubmissionView(row.id(), row.assignmentId(), row.courseId(), row.assignmentTitle(),
                row.studentId(), row.studentName(), row.studentLoginName(),
                row.fileId(),
                meta == null ? "" : meta.originalName(),
                meta == null ? 0 : meta.sizeBytes(),
                meta == null ? "application/octet-stream" : meta.contentType(),
                row.submittedAt(), statusOf(row.score()), row.maxScore(), row.score(), row.feedback());
    }

    private SubmissionGrade toGrade(AssignmentRepository.SubmissionRow row) {
        return new SubmissionGrade(row.id(), row.assignmentId(), row.studentId(), row.maxScore(),
                row.score(), row.feedback(), statusOf(row.score()));
    }

    private static AssignmentGradeRecord toRecord(AssignmentRepository.SubmissionRow row) {
        return new AssignmentGradeRecord(row.id(), row.assignmentId(), row.assignmentTitle(), row.courseId(),
                row.studentId(), row.studentLoginName(), row.studentName(), row.maxScore(), row.score(),
                row.feedback(), row.submittedAt(), statusOf(row.score()));
    }

    private static String statusOf(BigDecimal score) {
        return score == null ? "SUBMITTED" : "GRADED";
    }

    private static String uniqueEntryName(AssignmentRepository.SubmissionRow row, String originalName, Set<String> used) {
        String base = row.id() + "_" + row.studentId() + "_" + entryFileName(originalName);
        String candidate = base;
        int index = 2;
        while (!used.add(candidate)) {
            candidate = base + "(" + index++ + ")";
        }
        return candidate;
    }

    private static String entryFileName(String originalName) {
        String name = originalName == null ? "file" : originalName.replace('/', '_').replace('\\', '_');
        name = name.replaceAll("[\\x00-\\x1f]", "_").strip();
        return name.isEmpty() ? "file" : name;
    }
}
