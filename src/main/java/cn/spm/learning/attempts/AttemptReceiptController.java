package cn.spm.learning.attempts;

import cn.spm.learning.common.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** local 沿用原始示例；其他环境由真实业务服务提供同一路径。 */
@Profile("!local")
@RestController
class AttemptReceiptController {
    private final AttemptService service;
    AttemptReceiptController(AttemptService service) { this.service = service; }

    @GetMapping("/api/v1/me/attempts/{attemptId}")
    ApiResponse<AttemptModels.Receipt> get(@PathVariable long attemptId) {
        return ApiResponse.ok(service.receipt(attemptId));
    }
}
