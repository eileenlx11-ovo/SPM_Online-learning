package cn.spm.learning.announcements;

import cn.spm.learning.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class HelpController {
    private final HelpCatalog.Catalog catalog = HelpCatalog.load();

    @GetMapping("/api/v1/help")
    ApiResponse<HelpCatalog.Catalog> all() {
        return ApiResponse.ok(catalog);
    }

    /** 保留原型的分栏入口，便于帮助页或联调工具单独读取。 */
    @GetMapping("/api/v1/help/{section}")
    ApiResponse<List<?>> section(@PathVariable String section) {
        return ApiResponse.ok(switch (section) {
            case "guides" -> catalog.guides();
            case "faq" -> catalog.faq();
            case "about" -> catalog.about();
            default -> throw AnnouncementException.notFound("帮助栏目不存在");
        });
    }
}
