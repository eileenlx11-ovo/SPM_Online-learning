package cn.spm.learning.quizzes;

import cn.spm.learning.common.QuestionRules;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class QuizValidation {
    private QuizValidation() {
    }

    // MySQL TEXT 按存储字节计长。选项必须在 JSON 编码之后检查。
    static void checkText(String value, String field) {
        if (value.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw QuizException.invalid(field + "过长，请缩短后再保存（最多 65535 字节）");
        }
    }

    static String answerKey(String type, List<String> options, String answer) {
        try {
            return QuestionRules.answerKey(type,options,answer);
        } catch (IllegalArgumentException invalid) {
            throw QuizException.invalid(invalid.getMessage());
        }
    }
}
