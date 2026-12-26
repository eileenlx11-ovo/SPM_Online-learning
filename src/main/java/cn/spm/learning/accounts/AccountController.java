package cn.spm.learning.accounts;

import cn.spm.learning.common.ApiResponse;
import cn.spm.learning.files.StoredFileInfo;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

import static cn.spm.learning.accounts.AccountDtos.*;

/** 个人中心：本人身份、密码、资料和头像。当前身份从会话取得，不接收前端传入的编号。 */
@RestController
class AccountController {
    private final AccountService service;
    private final SessionAuth auth;
    private final CurrentUser currentUser;

    AccountController(AccountService service, SessionAuth auth, CurrentUser currentUser) {
        this.service = service;
        this.auth = auth;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/v1/me")
    ApiResponse<AccountView> me() {
        return ApiResponse.ok(service.me());
    }

    @PatchMapping("/api/v1/me/password")
    ApiResponse<AccountView> changePassword(@RequestBody PasswordRequest request,
                                            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.changePassword(currentUser.requireId(), request));
    }

    @PatchMapping("/api/v1/me/profile")
    ApiResponse<AccountView> updateProfile(@RequestBody ProfileRequest request,
                                           @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.updateProfile(currentUser.requireId(), request));
    }

    /** 头像以图片文件提交，服务端校验内容后只保存存储键。 */
    @PostMapping("/api/v1/me/avatar")
    ApiResponse<AccountView> uploadAvatar(@RequestParam("file") MultipartFile file,
                                          @RequestHeader(value = "X-CSRF-Token", required = false) String token)
            throws IOException {
        auth.requireCsrf(token);
        service.updateAvatar(currentUser.requireId(), file);
        return ApiResponse.ok(service.me());
    }

    @PostMapping(value = "/api/v1/files", params = "purpose=AVATAR", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<StoredFileInfo> avatarFile(@RequestParam("file") MultipartFile file,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) throws IOException {
        auth.requireCsrf(token);
        return ApiResponse.ok(service.updateAvatar(currentUser.requireId(), file));
    }

    @GetMapping("/api/v1/me/avatar")
    ResponseEntity<byte[]> avatar() {
        AccountService.AvatarBlob blob = service.avatar(currentUser.requireId());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(blob.contentType()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(blob.content());
    }
}
