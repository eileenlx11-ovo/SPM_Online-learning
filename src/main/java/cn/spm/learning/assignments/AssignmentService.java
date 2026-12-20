package cn.spm.learning.assignments;

import cn.spm.learning.platform.AuditLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 作业的发布、维护与查看（WBS 1.3.3.1 发布作业、1.3.3.2 设置截止时间、1.2.2.1 查看作业）。 */
@Service
class AssignmentService {
    private static final BigDecimal MAX_SCORE_LIMIT = new BigDecimal("99999.99");
    private static final int MAX_TITLE_LENGTH = 160;
    private static final int MAX_DESCRIPTION_LENGTH = 5000;

    private final AssignmentRepository repo;
    private final AssignmentAccess access;
    private final StoredFileGateway files;
    private final AuditLog audit;

    AssignmentService(AssignmentRepository repo, AssignmentAccess access, StoredFileGateway files, AuditLog audit) {
        this.repo = repo;
        this.access = access;
        this.files = files;
        this.audit = audit;
    }

    /** 发布作业的请求体；status 可省略，默认直接发布（PUBLISHED），传 DRAFT 则先存草稿。 */
    record CreateRequest(String title, String description, Instant dueAt, BigDecimal maxScore,
                         Long attachmentFileId, String status) {}

    /** 修改作业的请求体，字段为空表示不修改。 */
    record UpdateRequest(String title, String description, Instant dueAt, BigDecimal maxScore,
                         Long attachmentFileId) {}

    /** 课程作业列表：教师看到全部（含草稿），学生只看到已发布作业。 */
    @Transactional(readOnly = true)
    List<AssignmentView> listForCourse(long courseId, AssignmentAccess.Actor actor) {
        access.requireCourseMember(courseId, actor);
        boolean teacher = "TEACHER".equals(actor.role());
        List<AssignmentView> views = new ArrayList<>();
        for (AssignmentRepository.AssignmentRow row : repo.listAssignments(courseId, teacher)) {
            views.add(toView(row, actor, teacher));
        }
        return views;
    }

    /** 作业详情：学生看不到草稿；非课程成员被拒绝。 */
    @Transactional(readOnly = true)
    AssignmentView get(long assignmentId, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow row = requireAssignment(assignmentId);
        access.requireCourseMember(row.courseId(), actor);
        boolean teacher = "TEACHER".equals(actor.role());
        if (!teacher && !"PUBLISHED".equals(row.status())) {
            throw ApiException.notFound("作业不存在或尚未发布");
        }
        return toView(row, actor, teacher);
    }

    /** 发布作业（或保存草稿）：仅该课程教师可操作，必填项缺失时拒绝且不写入。 */
    @Transactional
    AssignmentView create(long courseId, CreateRequest request, AssignmentAccess.Actor actor) {
        AssignmentRepository.CourseRow course = access.requireTeacherOfCourse(courseId, actor);
        if ("ARCHIVED".equals(course.status())) {
            throw ApiException.conflict("课程已归档，不能发布新作业");
        }
        if (request == null) {
            throw ApiException.invalid("请填写作业信息");
        }
        String title = requireTitle(request.title());
        String description = requireDescription(request.description());
        Instant dueAt = requireDueAt(request.dueAt());
        BigDecimal maxScore = requireMaxScore(request.maxScore());
        String status = normalizeStatus(request.status());
        Long attachmentFileId = validateAttachment(request.attachmentFileId(), actor, courseId);

        long id = repo.insertAssignment(courseId, actor.id(), title, description, attachmentFileId,
                maxScore, dueAt, status);
        // 内容操作日志（WBS 1.4.3.5）：直接发布记 PUBLISH，先存草稿记 CREATE
        audit.record(actor.id(), "DRAFT".equals(status) ? AuditLog.Action.CREATE : AuditLog.Action.PUBLISH,
                AuditLog.Target.ASSIGNMENT, id, true);
        return toView(requireAssignment(id), actor, true);
    }

    /** 修改作业信息（含调整截止时间）；已有学生提交后不允许修改满分。 */
    @Transactional
    AssignmentView update(long assignmentId, UpdateRequest request, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow row = requireAssignment(assignmentId);
        AssignmentRepository.CourseRow course = access.requireTeacherOfCourse(row.courseId(), actor);
        if ("ARCHIVED".equals(course.status())) {
            throw ApiException.conflict("课程已归档，不能修改作业");
        }
        if (request == null || (request.title() == null && request.description() == null && request.dueAt() == null
                && request.maxScore() == null && request.attachmentFileId() == null)) {
            throw ApiException.invalid("没有需要修改的内容");
        }
        String title = request.title() == null ? row.title() : requireTitle(request.title());
        String description = request.description() == null ? row.description() : requireDescription(request.description());
        Instant dueAt = request.dueAt() == null ? row.dueAt() : requireDueAt(request.dueAt());
        BigDecimal maxScore = request.maxScore() == null ? row.maxScore() : requireMaxScore(request.maxScore());
        if (maxScore.compareTo(row.maxScore()) != 0 && repo.countSubmissions(assignmentId) > 0) {
            throw ApiException.conflict("已有学生提交作业，不能修改满分");
        }
        Long attachmentFileId = request.attachmentFileId() == null
                ? row.attachmentFileId()
                : validateAttachment(request.attachmentFileId(), actor, row.courseId());

        repo.updateAssignment(assignmentId, title, description, dueAt, maxScore);
        if (request.attachmentFileId() != null && !request.attachmentFileId().equals(row.attachmentFileId())) {
            StoredFileMeta oldMeta = row.attachmentFileId() == null
                    ? null : repo.findFile(row.attachmentFileId()).orElse(null);
            repo.updateAttachment(assignmentId, attachmentFileId);
            // 被替换的旧附件如果已无任何引用，随事务提交后清理文件内容
            if (oldMeta != null) {
                int removed = repo.deleteFileIfUnused(oldMeta.id());
                if (removed > 0) {
                    String oldStorageKey = oldMeta.storageKey();
                    AfterCommit.run(() -> files.deleteContent(oldStorageKey));
                }
            }
        }
        audit.record(actor.id(), AuditLog.Action.UPDATE, AuditLog.Target.ASSIGNMENT, assignmentId, true);
        return toView(requireAssignment(assignmentId), actor, true);
    }

    /** 把草稿发布出去；重复调用保持已发布状态（幂等）。 */
    @Transactional
    AssignmentView publish(long assignmentId, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow row = requireAssignment(assignmentId);
        AssignmentRepository.CourseRow course = access.requireTeacherOfCourse(row.courseId(), actor);
        if ("ARCHIVED".equals(course.status())) {
            throw ApiException.conflict("课程已归档，不能发布作业");
        }
        if ("DRAFT".equals(row.status())) {
            repo.publishAssignment(assignmentId);
            audit.record(actor.id(), AuditLog.Action.PUBLISH, AuditLog.Target.ASSIGNMENT, assignmentId, true);
        }
        return toView(requireAssignment(assignmentId), actor, true);
    }

    /** 教师上传作业附件，返回 fileId 供发布作业时引用。文件不超过 30 MB。 */
    StoredFileInfo uploadAttachment(long courseId, MultipartFile file, AssignmentAccess.Actor actor) {
        AssignmentRepository.CourseRow course = access.requireTeacherOfCourse(courseId, actor);
        if ("ARCHIVED".equals(course.status())) {
            throw ApiException.conflict("课程已归档，不能上传附件");
        }
        if (file == null) {
            throw ApiException.invalid("请选择要上传的附件");
        }
        String originalName = UploadRules.safeOriginalName(file.getOriginalFilename());
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("读取上传文件失败", ex);
        }
        if (content.length == 0) {
            throw ApiException.invalid("附件内容为空，请重新选择文件");
        }
        if (content.length > UploadRules.MAX_SIZE) {
            throw ApiException.invalid("文件不能超过 30 MB");
        }
        return files.store(actor.id(), originalName, UploadRules.contentType(file.getContentType()), content,
                StoredFileGateway.Purpose.ASSIGNMENT, courseId);
    }

    /** 下载作业附件：仅课程成员，学生看不到草稿附件。 */
    @Transactional(readOnly = true)
    FileDownload downloadAttachment(long assignmentId, AssignmentAccess.Actor actor) {
        AssignmentRepository.AssignmentRow row = requireAssignment(assignmentId);
        access.requireCourseMember(row.courseId(), actor);
        boolean teacher = "TEACHER".equals(actor.role());
        if (!teacher && !"PUBLISHED".equals(row.status())) {
            throw ApiException.notFound("作业不存在或尚未发布");
        }
        if (row.attachmentFileId() == null) {
            throw ApiException.notFound("该作业没有附件");
        }
        StoredFileMeta meta = repo.findFile(row.attachmentFileId())
                .orElseThrow(() -> ApiException.notFound("附件不存在"));
        return new FileDownload(meta.originalName(), meta.contentType(), files.load(meta));
    }

    // ---------- 内部方法 ----------

    AssignmentRepository.AssignmentRow requireAssignment(long assignmentId) {
        return repo.findAssignment(assignmentId)
                .orElseThrow(() -> ApiException.notFound("作业不存在"));
    }

    private AssignmentView toView(AssignmentRepository.AssignmentRow row, AssignmentAccess.Actor actor, boolean teacher) {
        AssignmentView.AttachmentView attachment = null;
        if (row.attachmentFileId() != null) {
            attachment = repo.findFile(row.attachmentFileId())
                    .map(f -> new AssignmentView.AttachmentView(f.id(), f.originalName(), f.sizeBytes(), f.contentType()))
                    .orElse(null);
        }
        boolean overdue = Instant.now().isAfter(row.dueAt());
        if (teacher) {
            return new AssignmentView(row.id(), row.courseId(), row.teacherId(), row.title(), row.description(),
                    row.maxScore(), row.dueAt(), row.status(), overdue, attachment, null,
                    repo.countSubmissions(row.id()), repo.countGraded(row.id()));
        }
        AssignmentView.SubmissionSummary mine = repo.findSubmissionByStudent(row.id(), actor.id())
                .map(this::toSummary)
                .orElse(null);
        return new AssignmentView(row.id(), row.courseId(), row.teacherId(), row.title(), row.description(),
                row.maxScore(), row.dueAt(), row.status(), overdue, attachment, mine, null, null);
    }

    private AssignmentView.SubmissionSummary toSummary(AssignmentRepository.SubmissionRow row) {
        StoredFileMeta meta = repo.findFile(row.fileId()).orElse(null);
        return new AssignmentView.SubmissionSummary(
                row.id(),
                row.score() == null ? "SUBMITTED" : "GRADED",
                row.score(),
                row.maxScore(),
                row.feedback(),
                row.submittedAt(),
                row.fileId(),
                meta == null ? "" : meta.originalName());
    }

    private static String requireTitle(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.invalid("请填写作业标题");
        }
        String title = value.strip();
        if (title.length() > MAX_TITLE_LENGTH) {
            throw ApiException.invalid("作业标题不能超过 " + MAX_TITLE_LENGTH + " 个字符");
        }
        return title;
    }

    private static String requireDescription(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.invalid("请填写作业要求");
        }
        String description = value.strip();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw ApiException.invalid("作业要求不能超过 " + MAX_DESCRIPTION_LENGTH + " 个字符");
        }
        return description;
    }

    private static Instant requireDueAt(Instant dueAt) {
        if (dueAt == null) {
            throw ApiException.invalid("请设置截止时间");
        }
        // 取 MySQL TIMESTAMP(3) 可写范围，避免超界或精度舍入后写入失败。
        if (dueAt.isBefore(Instant.ofEpochSecond(1)) || dueAt.isAfter(Instant.ofEpochSecond(Integer.MAX_VALUE, 499_000_000))) {
            throw ApiException.invalid("截止时间须在 1970-01-01 00:00:01 至 2038-01-19 03:14:07.499 之间（UTC）");
        }
        return dueAt;
    }

    private static BigDecimal requireMaxScore(BigDecimal value) {
        if (value == null) {
            throw ApiException.invalid("请填写作业满分");
        }
        if (value.signum() <= 0) {
            throw ApiException.invalid("满分必须大于 0");
        }
        if (value.compareTo(MAX_SCORE_LIMIT) > 0) {
            throw ApiException.invalid("满分不能超过 " + MAX_SCORE_LIMIT.toPlainString());
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw ApiException.invalid("满分最多保留两位小数");
        }
        return value.stripTrailingZeros().scale() < 0 ? value.setScale(0) : value;
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) {
            return "PUBLISHED";
        }
        String status = value.strip().toUpperCase();
        if (!"DRAFT".equals(status) && !"PUBLISHED".equals(status)) {
            throw ApiException.invalid("作业状态只能是 DRAFT 或 PUBLISHED");
        }
        return status;
    }

    private Long validateAttachment(Long fileId, AssignmentAccess.Actor actor, long courseId) {
        if (fileId == null) {
            return null;
        }
        if (fileId <= 0) {
            throw ApiException.invalid("附件编号不合法");
        }
        StoredFileMeta meta = repo.findFile(fileId)
                .orElseThrow(() -> ApiException.invalid("附件文件不存在，请重新上传"));
        if (meta.uploadedBy() != actor.id()) {
            throw ApiException.invalid("只能使用本人上传的文件作为附件");
        }
        if (!files.belongsTo(meta, StoredFileGateway.Purpose.ASSIGNMENT, courseId)) {
            throw ApiException.invalid("请为当前课程重新上传作业附件");
        }
        return fileId;
    }
}
