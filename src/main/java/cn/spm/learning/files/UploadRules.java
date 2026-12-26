package cn.spm.learning.files;

import cn.spm.learning.common.ApiException;
import org.springframework.http.MediaType;

/** 上传文件的公共校验规则：文件名、类型与大小上限（30 MB，与 application.yml 一致）。 */
public final class UploadRules {
    public static final long MAX_SIZE = 30L * 1024 * 1024;
    private static final int MAX_NAME_LENGTH = 200;

    private UploadRules() {
    }

    /** 只保留文件名本身，去掉客户端可能携带的路径，避免目录穿越。 */
    public static String safeOriginalName(String name) {
        if (name == null) {
            throw ApiException.invalid("文件名不能为空");
        }
        String base = name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        base = base.trim();
        if (base.isEmpty()) {
            throw ApiException.invalid("文件名不能为空");
        }
        if (base.equals(".") || base.equals("..") || base.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("文件名不合法");
        }
        if (base.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalid("文件名不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        return base;
    }

    /** 统一为可解析的 MIME 类型，无法识别时按二进制流处理。 */
    public static String contentType(String declared) {
        if (declared == null || declared.isBlank() || declared.length() > 128 || declared.chars().anyMatch(Character::isISOControl)) {
            return MediaType.APPLICATION_OCTET_STREAM_VALUE;
        }
        try {
            MediaType.parseMediaType(declared);
            return declared;
        } catch (RuntimeException ex) {
            return MediaType.APPLICATION_OCTET_STREAM_VALUE;
        }
    }
}
