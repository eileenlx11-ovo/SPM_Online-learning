package cn.spm.learning.files;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
class FileController {
    private final CurrentUser current;
    private final StoredFiles files;

    FileController(CurrentUser current, StoredFiles files) {
        this.current = current;
        this.files = files;
    }

    @GetMapping("/api/v1/files/{fileId}")
    ResponseEntity<byte[]> download(@PathVariable long fileId) {
        return Responses.file(files.download(current.requireId(), fileId));
    }

    // 四种合法用途分别由对应业务控制器处理，沿用其权限、大小和内容校验。
    @PostMapping("/api/v1/files")
    void unknownUpload() {
        current.requireId();
        throw ApiException.invalid("请选择文件用途并用表单上传文件");
    }
}
