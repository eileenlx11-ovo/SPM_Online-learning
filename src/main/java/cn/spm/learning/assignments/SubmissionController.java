package cn.spm.learning.assignments;

import cn.spm.learning.files.Responses;
import cn.spm.learning.files.StoredFileInfo;
import cn.spm.learning.common.ApiResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** 提交、记录与批改接口（E · 作业与批改）。 */
@RestController
class SubmissionController {
    private final SubmissionService submissions;
    private final AssignmentAccess access;

    SubmissionController(SubmissionService submissions, AssignmentAccess access) {
        this.submissions = submissions;
        this.access = access;
    }

    @PostMapping(value = "/api/v1/files", params = "purpose=SUBMISSION", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<StoredFileInfo> upload(@RequestParam long courseId, @RequestPart("file") MultipartFile file,
            @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(submissions.upload(courseId, file, access.requireWriteActor(csrf)));
    }

    /** 按本人在当前课程上传的 fileId 提交。 */
    record SubmitByFileId(Long fileId) {}

    /** 学生提交作业文件（multipart/form-data，字段名 file）。截止前重复提交会覆盖原记录。 */
    @PutMapping(value = "/api/v1/assignments/{assignmentId}/submission", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<SubmissionView> submitFile(@PathVariable long assignmentId,
                                           @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                           @RequestPart("file") MultipartFile file) {
        AssignmentAccess.Actor actor = access.requireWriteActor(csrf);
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("读取上传文件失败", ex);
        }
        return ApiResponse.ok(submissions.submit(assignmentId, null, content,
                file.getOriginalFilename(), file.getContentType(), actor));
    }

    /** 学生按 fileId 提交作业（JSON 方式）。 */
    @PutMapping(value = "/api/v1/assignments/{assignmentId}/submission", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<SubmissionView> submitByFileId(@PathVariable long assignmentId,
                                               @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                               @RequestBody SubmitByFileId body) {
        AssignmentAccess.Actor actor = access.requireWriteActor(csrf);
        return ApiResponse.ok(submissions.submit(assignmentId, body == null ? null : body.fileId(),
                null, null, null, actor));
    }

    /** 当前学生本人的提交记录，可按课程过滤。 */
    @GetMapping("/api/v1/me/submissions")
    ApiResponse<List<SubmissionView>> mySubmissions(@RequestParam(required = false) Long courseId) {
        return ApiResponse.ok(submissions.mySubmissions(courseId, access.requireActor()));
    }

    /** 查看单条提交（学生仅本人，教师仅本课程）。 */
    @GetMapping("/api/v1/submissions/{submissionId}")
    ApiResponse<SubmissionView> getSubmission(@PathVariable long submissionId) {
        return ApiResponse.ok(submissions.getSubmission(submissionId, access.requireActor()));
    }

    /** 下载某次提交的原件。 */
    @GetMapping("/api/v1/submissions/{submissionId}/file")
    ResponseEntity<byte[]> downloadSubmissionFile(@PathVariable long submissionId) {
        return Responses.file(submissions.downloadSubmissionFile(submissionId, access.requireActor()));
    }

    /** 教师端提交列表；includeMissing=true 时同时列出未提交的本课程学生。 */
    @GetMapping("/api/v1/assignments/{assignmentId}/submissions")
    ApiResponse<List<TeacherSubmissionRow>> listSubmissions(
            @PathVariable long assignmentId,
            @RequestParam(defaultValue = "false") boolean includeMissing) {
        return ApiResponse.ok(submissions.listForTeacher(assignmentId, includeMissing, access.requireActor()));
    }

    /** 批量下载某次作业的全部提交原件（ZIP）。 */
    @GetMapping("/api/v1/assignments/{assignmentId}/submissions/archive")
    ResponseEntity<byte[]> archive(@PathVariable long assignmentId) {
        return Responses.file(submissions.archive(assignmentId, access.requireActor()));
    }

    /** 教师保存评分与评语（重复保存覆盖原值）。 */
    @PutMapping("/api/v1/submissions/{submissionId}/grade")
    ApiResponse<SubmissionGrade> grade(@PathVariable long submissionId,
                                       @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                       @RequestBody SubmissionService.GradeRequest request) {
        return ApiResponse.ok(submissions.grade(submissionId, request, access.requireWriteActor(csrf)));
    }

    /** 读取单条提交的评分结果。 */
    @GetMapping("/api/v1/submissions/{submissionId}/grade")
    ApiResponse<SubmissionGrade> getGrade(@PathVariable long submissionId) {
        return ApiResponse.ok(submissions.getGrade(submissionId, access.requireActor()));
    }
}
