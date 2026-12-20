package cn.spm.learning.quizzes;

import cn.spm.learning.platform.AuditLog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 题库录入、修改和查询，只有该课程教师可以操作。 */
@Service
class QuestionService {
    private static final Set<String> TYPES = Set.of("SINGLE", "TRUE_FALSE", "SHORT");
    private static final Set<String> DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");
    private static final Set<String> JUDGE_ANSWERS = Set.of("TRUE", "FALSE");

    private final QuestionRepository questions;
    private final QuizIdentity identity;
    private final ObjectMapper json;
    private final AuditLog audit;

    QuestionService(QuestionRepository questions, QuizIdentity identity, ObjectMapper json, AuditLog audit) {
        this.questions = questions;
        this.identity = identity;
        this.json = json;
        this.audit = audit;
    }

    List<QuestionView> list(long courseId, Long chapterId, String type,
                            String knowledgePoint, String difficulty) {
        identity.requireTeacher(courseId);
        return questions.find(courseId, chapterId, type, knowledgePoint, difficulty)
                .stream().map(this::view).toList();
    }

    @Transactional
    QuestionView create(long courseId, QuestionRequest request, String csrfToken) {
        long teacherId = identity.requireTeacher(courseId);
        identity.requireCsrf(csrfToken);
        if (request == null) {
            throw QuizException.invalid("请求体不能为空");
        }
        Validated v = validate(courseId, request.chapterId(), request.type(), request.knowledgePoint(),
                request.difficulty(), request.content(), request.options(), request.correctAnswer());
        long id = questions.insert(courseId, v.chapterId(), teacherId, v.type(), v.knowledgePoint(),
                v.difficulty(), v.content(), v.optionsJson(), v.correctAnswer());
        audit.record(teacherId, AuditLog.Action.CREATE, AuditLog.Target.QUESTION, id, true);
        return view(new QuestionRepository.Row(id, courseId, v.chapterId(), teacherId, v.type(),
                v.knowledgePoint(), v.difficulty(), v.content(), v.optionsJson(), v.correctAnswer()));
    }

    @Transactional
    QuestionView update(long questionId, QuestionPatch patch, String csrfToken) {
        QuestionRepository.Row existing = questions.findById(questionId)
                .orElseThrow(() -> QuizException.notFound("题目不存在"));
        long teacherId = identity.requireTeacher(existing.courseId());
        identity.requireCsrf(csrfToken);
        if (patch == null) {
            throw QuizException.invalid("请求体不能为空");
        }

        String type = patch.type() != null ? patch.type() : existing.type();
        String knowledgePoint = patch.knowledgePoint() != null ? patch.knowledgePoint() : existing.knowledgePoint();
        String difficulty = patch.difficulty() != null ? patch.difficulty() : existing.difficulty();
        String content = patch.content() != null ? patch.content() : existing.content();
        Long chapterId = patch.chapterId() != null ? patch.chapterId() : existing.chapterId();
        List<String> options = patch.options() != null ? patch.options() : options(existing.optionsJson());
        String correctAnswer = patch.correctAnswer() != null ? patch.correctAnswer() : existing.correctAnswer();

        Validated v = validate(existing.courseId(), chapterId, type, knowledgePoint,
                difficulty, content, options, correctAnswer);
        questions.update(questionId, v.chapterId(), v.type(), v.knowledgePoint(), v.difficulty(),
                v.content(), v.optionsJson(), v.correctAnswer());
        audit.record(teacherId, AuditLog.Action.UPDATE, AuditLog.Target.QUESTION, questionId, true);
        return view(new QuestionRepository.Row(questionId, existing.courseId(), v.chapterId(),
                existing.teacherId(), v.type(), v.knowledgePoint(), v.difficulty(), v.content(),
                v.optionsJson(), v.correctAnswer()));
    }

    private record Validated(
            Long chapterId,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            String optionsJson,
            String correctAnswer) {
    }

    private Validated validate(long courseId, Long chapterId, String type, String knowledgePoint,
                               String difficulty, String content, List<String> options, String correctAnswer) {
        if (type == null || !TYPES.contains(type)) {
            throw QuizException.invalid("题型必须是 SINGLE、TRUE_FALSE 或 SHORT");
        }
        if (difficulty == null || !DIFFICULTIES.contains(difficulty)) {
            throw QuizException.invalid("难度必须是 EASY、MEDIUM 或 HARD");
        }
        if (knowledgePoint == null || knowledgePoint.isBlank()) {
            throw QuizException.invalid("知识点不能为空");
        }
        if (knowledgePoint.trim().length() > 160) {
            throw QuizException.invalid("知识点不能超过 160 个字符");
        }
        if (content == null || content.isBlank()) {
            throw QuizException.invalid("题干不能为空");
        }
        if (chapterId != null && !questions.chapterInCourse(chapterId, courseId)) {
            throw QuizException.invalid("章节不属于该课程");
        }

        String answer = correctAnswer == null ? null : correctAnswer.trim();
        String optionsJson = null;
        switch (type) {
            case "SINGLE" -> {
                if (options == null || options.size() < 2) {
                    throw QuizException.invalid("单选题至少需要两个选项");
                }
                if (options.stream().anyMatch(o -> o == null || o.isBlank())) {
                    throw QuizException.invalid("选项内容不能为空");
                }
                optionsJson = writeOptions(options);
                if (answer == null || answer.isBlank()) {
                    throw QuizException.invalid("单选题必须填写正确答案");
                }
                answer = answer.toUpperCase(Locale.ROOT);
                int index = answer.length() == 1 ? answer.charAt(0) - 'A' : -1;
                if (index < 0 || index >= options.size()) {
                    throw QuizException.invalid("单选题答案必须是选项字母，例如 A、B、C");
                }
            }
            case "TRUE_FALSE" -> {
                if (answer == null) {
                    throw QuizException.invalid("判断题必须填写正确答案");
                }
                answer = answer.toUpperCase(Locale.ROOT);
                if (!JUDGE_ANSWERS.contains(answer)) {
                    throw QuizException.invalid("判断题答案必须是 TRUE 或 FALSE");
                }
            }
            case "SHORT" -> answer = null;
            default -> throw QuizException.invalid("不支持的题型");
        }
        return new Validated(chapterId, type, knowledgePoint.trim(), difficulty,
                content.trim(), optionsJson, answer);
    }

    private QuestionView view(QuestionRepository.Row row) {
        return new QuestionView(row.id(), row.chapterId(), row.type(), row.knowledgePoint(),
                row.difficulty(), row.content(), options(row.optionsJson()), row.correctAnswer());
    }

    private List<String> options(String optionsJson) {
        if (optionsJson == null || optionsJson.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(optionsJson, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("题库选项数据格式错误", ex);
        }
    }

    private String writeOptions(List<String> options) {
        try {
            return json.writeValueAsString(options);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("题库选项序列化失败", ex);
        }
    }
}
