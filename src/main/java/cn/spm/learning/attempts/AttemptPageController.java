package cn.spm.learning.attempts;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 为两个环境提供相同的答卷页面地址和资源类型。 */
@RestController
class AttemptPageController {
    @GetMapping(value = "/attempts/study.html", produces = "text/html;charset=UTF-8")
    Resource page() { return new ClassPathResource("static/attempts/study.html"); }

    @GetMapping(value = "/attempts/study.css", produces = "text/css;charset=UTF-8")
    Resource styles() { return new ClassPathResource("static/attempts/study.css"); }

    @GetMapping(value = "/attempts/study.js", produces = "text/javascript;charset=UTF-8")
    Resource script() { return new ClassPathResource("static/attempts/study.js"); }

    @GetMapping(value = "/attempts/course-url.mjs", produces = "text/javascript;charset=UTF-8")
    Resource courseUrl() { return new ClassPathResource("static/attempts/course-url.mjs"); }
}
