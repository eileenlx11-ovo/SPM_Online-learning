package cn.spm.learning.announcements;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;

import static cn.spm.learning.announcements.AnnouncementDtos.*;

@RestController
class AnnouncementController {
    private final AnnouncementService service;

    AnnouncementController(AnnouncementService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/courses/{courseId}/announcements")
    ApiResponse<List<AnnouncementView>> published(@PathVariable long courseId) {
        return ApiResponse.ok(service.published(courseId));
    }

    @GetMapping("/api/v1/announcements/{id}")
    ApiResponse<AnnouncementView> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @GetMapping(value = "/api/v1/courses/{courseId}/announcements/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> events(@PathVariable long courseId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(service.stream(courseId));
    }

    @GetMapping("/api/v1/teaching/courses/{courseId}/announcements")
    ApiResponse<List<AnnouncementView>> teaching(@PathVariable long courseId) {
        return ApiResponse.ok(service.teachingList(courseId));
    }

    @GetMapping("/api/v1/admin/announcements")
    ApiResponse<List<AnnouncementView>> adminList(@RequestParam(required = false) Long courseId,
                                                  @RequestParam(required = false) String status) {
        return ApiResponse.ok(service.adminList(courseId, status));
    }

    @PostMapping("/api/v1/courses/{courseId}/announcements")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<AnnouncementView> create(@PathVariable long courseId,
                                         @RequestBody(required = false) AnnouncementInput input,
                                         @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(service.create(courseId, input, csrf));
    }

    @PatchMapping("/api/v1/announcements/{id}")
    ApiResponse<AnnouncementView> update(@PathVariable long id,
                                         @RequestBody(required = false) AnnouncementPatch input,
                                         @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(service.update(id, input, csrf));
    }

    @DeleteMapping("/api/v1/announcements/{id}")
    ApiResponse<DeleteResult> delete(@PathVariable long id,
                                     @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(service.delete(id, csrf));
    }

    @PostMapping("/api/v1/admin/announcements/{id}/offline")
    ApiResponse<AnnouncementView> offline(@PathVariable long id,
                                          @RequestHeader(value = "X-CSRF-Token", required = false) String csrf) {
        return ApiResponse.ok(service.offline(id, csrf));
    }

    /** 浏览器关闭实时连接属于正常生命周期，不再经过全局异常处理器记录为 500。 */
    @ExceptionHandler({AsyncRequestNotUsableException.class, IOException.class})
    void ignoreClosedRealtimeConnection() {
        // 响应流已断开，没有可写的业务响应。
    }
}
