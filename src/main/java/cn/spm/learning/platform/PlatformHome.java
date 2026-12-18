package cn.spm.learning.platform;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class PlatformHome {
    @GetMapping({"/platform", "/platform/"})
    String platform() {
        return "redirect:/platform/index.html";
    }

    @Controller
    @Profile("mysql")
    static class Site {
        @GetMapping("/")
        String home() {
            return "redirect:/announcements/index.html";
        }
    }
}
