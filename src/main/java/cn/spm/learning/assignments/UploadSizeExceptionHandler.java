package cn.spm.learning.assignments;

import cn.spm.learning.common.ApiResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * 上传文件超过 30 MB 或上传请求格式错误时，Tomcat/Spring 在进入 Controller 之前就会抛异常。
 * 此时还没有匹配到具体 Controller，带 basePackages 限定的异常处理器不会生效，
 * 请求会落到全局兜底变成 500 INTERNAL_ERROR，不符合“非法输入返回 400”的约定。
 * 本类不加路径限定，专门把这两类上传异常转为 400 INVALID_ARGUMENT；
 * 只处理上传异常，其余异常仍由公共 ApiErrors 处理（对其他模块的上传同样生效）。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class UploadSizeExceptionHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<Void>> handleTooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.badRequest().body(ApiResponse.error("INVALID_ARGUMENT", "文件不能超过 30 MB"));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ApiResponse<Void>> handleMultipart(MultipartException ex) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.error("INVALID_ARGUMENT", "上传请求格式不正确，请使用 multipart/form-data 并检查表单字段名"));
    }
}
