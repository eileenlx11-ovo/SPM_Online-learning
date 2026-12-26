package cn.spm.learning.discussions;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import static cn.spm.learning.discussions.DiscussionService.*;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/discussions")
class DiscussionController {
    private final DiscussionService service;

    DiscussionController(DiscussionService service) {
        this.service = service;
    }

    @GetMapping
    ApiResponse<Board> list(@PathVariable long courseId, @RequestParam(defaultValue = "") String q,
                            @RequestParam(defaultValue = "false") boolean mine,
                            @RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(service.list(courseId,q,mine,page));
    }

    @GetMapping("/{topicId}")
    ApiResponse<ThreadView> details(@PathVariable long courseId, @PathVariable long topicId,
                                    @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(service.thread(courseId,topicId,page));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Topic> post(@PathVariable long courseId, @RequestBody Post post,
                            @RequestHeader(name = "X-CSRF-Token",required = false) String csrf) {
        return ApiResponse.ok(service.create(courseId,post,csrf));
    }

    @PostMapping("/{topicId}/replies")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Reply> reply(@PathVariable long courseId, @PathVariable long topicId, @RequestBody Message message,
                            @RequestHeader(name = "X-CSRF-Token",required = false) String csrf) {
        return ApiResponse.ok(service.respond(courseId,topicId,message,csrf));
    }

    @DeleteMapping({"/{topicId}", "/{topicId}/replies/{replyId}"})
    ApiResponse<Void> withdraw(@PathVariable long courseId, @PathVariable long topicId,
                               @PathVariable(required = false) Long replyId,
                               @RequestHeader(name = "X-CSRF-Token",required = false) String csrf) {
        service.withdraw(courseId,topicId,replyId,csrf);
        return ApiResponse.ok(null);
    }
}
