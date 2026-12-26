package cn.spm.learning.assignments;

import cn.spm.learning.files.Responses;
import cn.spm.learning.files.StoredFileInfo;
import cn.spm.learning.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** 作业发布与查看接口（E · 作业与批改）。统一前缀 /api/v1，返回 ApiResponse。 */
@RestController
class AssignmentController {
    private final AssignmentService service;
    private final AssignmentAccess access;

    AssignmentController(AssignmentService service, AssignmentAccess access) {
        this.service = service;
        this.access = access;
    }

    /** 课程作业列表：教师看到全部（含草稿），学生只看到已发布作业。 */
    @GetMapping("/api/v1/courses/{courseId}/assignments")
    ApiResponse<List<AssignmentView>> list(@PathVariable long courseId) {
        return ApiResponse.ok(service.listForCourse(courseId, access.requireActor()));
    }

    /** 作业详情（含附件信息；学生视图附带本人提交摘要）。 */
    @GetMapping("/api/v1/assignments/{assignmentId}")
    ApiResponse<AssignmentView> get(@PathVariable long assignmentId) {
        return ApiResponse.ok(service.get(assignmentId, access.requireActor()));
    }

    /** 发布作业或保存草稿（仅本课程教师）。 */
    @PostMapping("/api/v1/courses/{courseId}/assignments")
    ResponseEntity<ApiResponse<AssignmentView>> create(@PathVariable long courseId,
                                                       @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                                       @RequestBody AssignmentService.CreateRequest request) {
        AssignmentView view = service.create(courseId, request, access.requireWriteActor(csrf));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view));
    }

    /** 修改作业信息或调整截止时间（仅本课程教师）。 */
    @PatchMapping("/api/v1/assignments/{assignmentId}")
    ApiResponse<AssignmentView> update(@PathVariable long assignmentId,
                                       @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                       @RequestBody AssignmentService.UpdateRequest request) {
        return ApiResponse.ok(service.update(assignmentId, request, access.requireWriteActor(csrf)));
    }

    /** 把草稿发布为正式作业。 */
    @PostMapping("/api/v1/assignments/{assignmentId}/publish")
    ApiResponse<AssignmentView> publish(@PathVariable long assignmentId,
                                        @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(service.publish(assignmentId, access.requireWriteActor(csrf)));
    }

    /** 上传作业附件（multipart/form-data，字段名 file），返回 fileId 供发布作业引用。 */
    @PostMapping(value = "/api/v1/courses/{courseId}/assignments/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<StoredFileInfo> uploadAttachment(@PathVariable long courseId,
                                                 @RequestHeader(value = "X-CSRF-Token", required = false) String csrf,
                                                 @RequestPart("file") MultipartFile file) {
        return ApiResponse.ok(service.uploadAttachment(courseId, file, access.requireWriteActor(csrf)));
    }

    @PostMapping(value = "/api/v1/files", params = "purpose=ASSIGNMENT", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<StoredFileInfo> attachment(@org.springframework.web.bind.annotation.RequestParam long courseId,
            @RequestHeader(value = "X-CSRF-Token", required = false) String csrf, @RequestPart("file") MultipartFile file) {
        return uploadAttachment(courseId, csrf, file);
    }

    /** 下载作业附件。 */
    @GetMapping("/api/v1/assignments/{assignmentId}/attachment")
    ResponseEntity<byte[]> downloadAttachment(@PathVariable long assignmentId) {
        return Responses.file(service.downloadAttachment(assignmentId, access.requireActor()));
    }
}
