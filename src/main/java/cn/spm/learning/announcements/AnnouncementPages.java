package cn.spm.learning.announcements;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class AnnouncementPages {
    @GetMapping({"/announcements", "/announcements/"})
    String home() {
        return "redirect:/announcements/index.html";
    }

    @GetMapping("/help")
    String help() {
        return "redirect:/announcements/help.html";
    }
}
