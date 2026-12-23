package cn.spm.learning.quizzes;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

final class QuizValidation {
    private QuizValidation() {
    }

    // MySQL TEXT 按存储字节计长。选项必须在 JSON 编码之后检查。
    static void checkText(String value, String field) {
        if (value.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw QuizException.invalid(field + "过长，请缩短后再保存（最多 65535 字节）");
        }
    }

    static String singleAnswer(List<String> options, String answer) {
        if (options == null || options.size() < 2) {
            throw QuizException.invalid("单选题至少需要两个选项");
        }
        if (options.size() > 26) {
            throw QuizException.invalid("单选题最多使用 A 到 Z 共 26 个选项");
        }
        if (options.stream().anyMatch(o -> o == null || o.isBlank())) {
            throw QuizException.invalid("选项内容不能为空");
        }
        if (answer == null || answer.isBlank()) {
            throw QuizException.invalid("单选题必须填写正确答案");
        }
        String letter = answer.toUpperCase(Locale.ROOT);
        int index = letter.length() == 1 ? letter.charAt(0) - 'A' : -1;
        if (index < 0 || index >= options.size()) {
            throw QuizException.invalid("单选题答案必须是选项字母，例如 A、B、C");
        }
        return letter;
    }
}
