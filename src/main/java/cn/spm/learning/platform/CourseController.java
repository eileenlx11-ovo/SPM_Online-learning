package cn.spm.learning.platform;

import cn.spm.learning.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.spm.learning.platform.Courses.*;

@RestController
@RequestMapping("/api/v1")
class CourseController {
    private final CourseService service;

    CourseController(CourseService service) {
        this.service = service;
    }

    @GetMapping("/courses")
    ApiResponse<List<Summary>> list() {
        return ApiResponse.ok(service.activeCourses());
    }

    @GetMapping("/me/courses")
    ApiResponse<List<Summary>> mine() {
        return ApiResponse.ok(service.mine());
    }

    @GetMapping("/courses/{courseId}")
    ApiResponse<Detail> get(@PathVariable long courseId) {
        return ApiResponse.ok(service.detail(courseId));
    }

    @GetMapping("/admin/courses")
    ApiResponse<List<Summary>> adminList(@RequestParam(defaultValue = "ARCHIVED") Status status) {
        return ApiResponse.ok(service.adminList(status));
    }

    @GetMapping("/admin/courses/{courseId}")
    ApiResponse<Roster> roster(@PathVariable long courseId) {
        return ApiResponse.ok(service.roster(courseId));
    }

    @GetMapping("/courses/{courseId}/chapters")
    ApiResponse<List<Chapter>> chapters(@PathVariable long courseId) {
        return ApiResponse.ok(service.chapters(courseId));
    }

    @PostMapping("/courses/{courseId}/chapters")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Chapter> append(@PathVariable long courseId, @Valid @RequestBody NewChapter chapter,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.append(courseId, chapter, token));
    }

    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Detail> create(@Valid @RequestBody Input input,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.create(input, token));
    }

    @PatchMapping("/courses/{courseId}")
    ApiResponse<Detail> update(@PathVariable long courseId, @Valid @RequestBody Input input,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.update(courseId, input, token));
    }
}
