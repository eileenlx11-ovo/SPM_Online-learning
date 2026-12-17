package cn.spm.learning.attempts;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** MySQL 环境关闭了通用静态资源映射；仅公开 G 自己的三个业务页面资源。 */
@RestController
class AttemptPageController {
    @GetMapping(value = "/attempts/study.html", produces = "text/html;charset=UTF-8")
    Resource page() { return new ClassPathResource("static/attempts/study.html"); }

    @GetMapping(value = "/attempts/study.css", produces = "text/css;charset=UTF-8")
    Resource styles() { return new ClassPathResource("static/attempts/study.css"); }

    @GetMapping(value = "/attempts/study.js", produces = "text/javascript;charset=UTF-8")
    Resource script() { return new ClassPathResource("static/attempts/study.js"); }
}
