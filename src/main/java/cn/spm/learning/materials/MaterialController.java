package cn.spm.learning.materials;

import cn.spm.learning.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static cn.spm.learning.materials.MaterialRepository.*;

@RestController
@RequestMapping("/api/v1")
class MaterialController {
    private final MaterialService service;

    MaterialController(MaterialService service) { this.service = service; }

    @GetMapping("/courses/{courseId}/materials")
    ApiResponse<MaterialService.Library> library(@PathVariable long courseId) {
        return ApiResponse.ok(service.library(courseId));
    }

    @GetMapping("/chapters/{chapterId}/materials")
    ApiResponse<List<Material>> list(@PathVariable long chapterId, @RequestParam(defaultValue = "") String q) {
        return ApiResponse.ok(service.list(chapterId,q));
    }

    @PostMapping(value = "/chapters/{chapterId}/materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Material> create(@PathVariable long chapterId, @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String title,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.create(chapterId,file,title,token));
    }

    @PostMapping(value = "/files", params = "purpose=MATERIAL", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Material> upload(@RequestParam long chapterId, @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String title,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return create(chapterId,file,title,token);
    }

    @PutMapping(value = "/materials/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<Material> update(@PathVariable long id, @RequestParam long fileId,
            @RequestPart(value = "file", required = false) MultipartFile file, @RequestParam(required = false) String title,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.update(id,fileId,file,title,token));
    }

    @DeleteMapping("/materials/{id}")
    ApiResponse<Void> delete(@PathVariable long id, @RequestParam long fileId,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        service.delete(id,fileId,token);
        return ApiResponse.ok(null);
    }

    @GetMapping("/me/chapters/{chapterId}/progress")
    ApiResponse<Progress> progress(@PathVariable long chapterId) {
        return ApiResponse.ok(service.progress(chapterId));
    }

    @PutMapping("/me/chapters/{chapterId}/progress")
    ApiResponse<Progress> save(@PathVariable long chapterId, @RequestBody MaterialService.Save input,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        return ApiResponse.ok(service.save(chapterId,input,token));
    }
}
