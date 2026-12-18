package cn.spm.learning.attempts;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** 为两个环境提供相同的答卷页面地址和资源类型。 */
@RestController
class AttemptPageController {
    // 旧版帮助页和已收藏的链接仍可能使用 index.html。
    @GetMapping(value = {"/attempts/study.html", "/attempts/index.html"}, produces = "text/html;charset=UTF-8")
    Resource page() { return new ClassPathResource("static/attempts/study.html"); }

    @GetMapping("/attempts/home")
    ResponseEntity<Void> courseHome(@RequestParam long courseId) {
        String home = new ClassPathResource("static/announcements/index.html").exists()
                ? "/announcements/index.html?courseId=" + courseId : "/";
        return ResponseEntity.status(302).location(URI.create(home)).build();
    }

    @GetMapping(value = "/attempts/study.css", produces = "text/css;charset=UTF-8")
    Resource styles() { return new ClassPathResource("static/attempts/study.css"); }

    @GetMapping(value = "/attempts/study.js", produces = "text/javascript;charset=UTF-8")
    Resource script() { return new ClassPathResource("static/attempts/study.js"); }

    @GetMapping(value = "/attempts/course-url.mjs", produces = "text/javascript;charset=UTF-8")
    Resource courseUrl() { return new ClassPathResource("static/attempts/course-url.mjs"); }
}
