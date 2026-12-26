package cn.spm.learning.files;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

/** 文件下载响应的公共构造，统一处理中文文件名与安全响应头。 */
public final class Responses {
    private Responses() {
    }

    public static ResponseEntity<byte[]> file(FileDownload download) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(UploadRules.contentType(download.contentType())));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(download.originalName(), StandardCharsets.UTF_8)
                .build());
        headers.setContentLength(download.content().length);
        headers.setCacheControl("no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(download.content(), headers, HttpStatus.OK);
    }
}
