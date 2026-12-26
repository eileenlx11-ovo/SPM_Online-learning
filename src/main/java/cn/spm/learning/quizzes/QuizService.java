package cn.spm.learning.quizzes;

import cn.spm.learning.platform.AuditLog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 组卷、发布和学生查看题目。发布后试卷只读快照。 */
@Service
class QuizService {
    private static final BigDecimal MIN_POINTS = new BigDecimal("0.01");
    private static final BigDecimal MAX_POINTS = new BigDecimal("99999.99");

    private final QuizRepository quizzes;
    private final QuestionRepository questions;
    private final QuizIdentity identity;
    private final ObjectMapper json;
    private final AuditLog audit;

    QuizService(QuizRepository quizzes, QuestionRepository questions,
                QuizIdentity identity, ObjectMapper json, AuditLog audit) {
        this.quizzes = quizzes;
        this.questions = questions;
        this.identity = identity;
        this.json = json;
        this.audit = audit;
    }

    @Transactional
    QuizView create(long courseId, QuizCreateRequest request, String csrfToken) {
        return save(courseId, null, 0, request, csrfToken);
    }

    @Transactional
    QuizView update(long quizId, long revision, QuizCreateRequest request, String csrfToken) {
        var row = quizzes.findById(quizId).orElseThrow(() -> QuizException.notFound("测验不存在"));
        return save(row.courseId(), quizId, revision, request, csrfToken);
    }

    private QuizView save(long courseId, Long draftId, long revision, QuizCreateRequest request, String csrfToken) {
        long teacherId = identity.requireTeacher(courseId);
        identity.requireCsrf(csrfToken);
        if (request == null) {
            throw QuizException.invalid("请求体不能为空");
        }
        String title = request.title() == null ? null : request.title().trim();
        if (title == null || title.isEmpty()) {
            throw QuizException.invalid("测验标题不能为空");
        }
        if (title.length() > 160) {
            throw QuizException.invalid("测验标题不能超过 160 个字符");
        }
        String requirements = request.requirements() == null ? "" : request.requirements().trim();
        QuizValidation.checkText(requirements, "作答说明");
        int maxAttempts = request.maxAttempts() == null ? 1 : request.maxAttempts();
        if (maxAttempts <= 0) {
            throw QuizException.invalid("限交次数必须大于 0");
        }
        if (request.chapterId() != null && !questions.chapterInCourse(request.chapterId(), courseId)) {
            throw QuizException.invalid("章节不属于该课程");
        }
        if (request.questions() == null || request.questions().isEmpty()) {
            throw QuizException.invalid("试卷至少需要一道题");
        }

        Set<Long> seen = new HashSet<>();
        List<QuizRepository.QuestionRow> snapshot = new ArrayList<>();
        for (int i = 0; i < request.questions().size(); i++) {
            QuizQuestionRequest item = request.questions().get(i);
            if (item == null) {
                throw QuizException.invalid("题目不能为空");
            }
            if (!seen.add(item.questionId())) {
                throw QuizException.invalid("同一道题不能重复加入试卷");
            }
            BigDecimal points = item.points();
            if (points == null || points.compareTo(MIN_POINTS) < 0) {
                throw QuizException.invalid("每题分值必须大于等于 0.01");
            }
            if (points.stripTrailingZeros().scale() > 2) {
                throw QuizException.invalid("分值最多保留两位小数");
            }
            if (points.compareTo(MAX_POINTS) > 0) {
                throw QuizException.invalid("每题分值不能超过 99999.99");
            }
            QuestionRepository.Row question = questions.findById(item.questionId())
                    .orElseThrow(() -> QuizException.notFound("题目不存在：" + item.questionId()));
            if (question.courseId() != courseId) {
                throw QuizException.invalid("题目不属于该课程：" + item.questionId());
            }
            if ("SINGLE".equals(question.type())) {
                QuizValidation.singleAnswer(options(question.optionsJson()), question.correctAnswer());
            }
            snapshot.add(new QuizRepository.QuestionRow(question.id(), i + 1, question.type(),
                    question.knowledgePoint(), question.difficulty(), question.content(),
                    question.optionsJson(), question.correctAnswer(), points));
        }

        long quizId;
        if (draftId == null) {
            quizId = quizzes.insert(courseId, request.chapterId(), teacherId, title, requirements, maxAttempts);
        } else {
            quizId = draftId;
            quizzes.replaceDraft(quizId, revision, request.chapterId(), title, requirements, maxAttempts);
        }
        for (QuizRepository.QuestionRow row : snapshot) {
            quizzes.insertQuestion(quizId, row.questionId(), courseId, row.positionNo(), row.points(),
                    row.type(), row.knowledgePoint(), row.difficulty(), row.content(),
                    row.optionsJson(), row.correctAnswer());
        }
        audit.record(teacherId, draftId == null ? AuditLog.Action.CREATE : AuditLog.Action.UPDATE,
                AuditLog.Target.QUIZ, quizId, true);
        return view(quizzes.findById(quizId).orElseThrow());
    }

    List<QuizView> listForCourse(long courseId) {
        identity.requireTeacher(courseId);
        return quizzes.findByCourse(courseId).stream().map(this::view).toList();
    }

    QuizView get(long quizId) {
        QuizRepository.Row row = quizzes.findById(quizId)
                .orElseThrow(() -> QuizException.notFound("测验不存在"));
        long userId = identity.requireMember(row.courseId());
        requireVisible(row, identity.role(userId));
        return view(row);
    }

    @Transactional
    QuizView publish(long quizId, long revision, String csrfToken) {
        QuizRepository.Row row = quizzes.findById(quizId)
                .orElseThrow(() -> QuizException.notFound("测验不存在"));
        long teacherId = identity.requireTeacher(row.courseId());
        identity.requireCsrf(csrfToken);
        if (!"DRAFT".equals(row.status()) || revision != row.revision()) {
            throw QuizException.conflict("草稿已修改或已发布，请刷新后重新预览");
        }
        var snapshot = quizzes.findQuestions(quizId);
        if (snapshot.isEmpty()) {
            throw QuizException.invalid("试卷至少需要一道题");
        }
        // 旧草稿保存的是组卷时的快照，修改题库不会修正其中的选项。
        for (var question : snapshot) {
            if ("SINGLE".equals(question.type())) {
                QuizValidation.singleAnswer(options(question.optionsJson()), question.correctAnswer());
            }
        }
        if (quizzes.publish(quizId, revision, Instant.now()) == 0) {
            throw QuizException.conflict("草稿已修改或已发布，请刷新后重新预览");
        }
        audit.record(teacherId, AuditLog.Action.PUBLISH, AuditLog.Target.QUIZ, quizId, true);
        return view(quizzes.findById(quizId).orElseThrow());
    }

    List<QuizQuestionView> questions(long quizId) {
        QuizRepository.Row row = quizzes.findById(quizId)
                .orElseThrow(() -> QuizException.notFound("测验不存在"));
        long userId = identity.requireMember(row.courseId());
        String role = identity.role(userId);
        boolean teacher = "TEACHER".equals(role);
        requireVisible(row, role);
        return quizzes.findQuestions(quizId).stream()
                .map(q -> new QuizQuestionView(q.questionId(), q.positionNo(), q.type(),
                        q.knowledgePoint(), q.difficulty(), q.content(), options(q.optionsJson()),
                        q.points(), teacher ? q.correctAnswer() : null))
                .toList();
    }

    /** 草稿只有教师可见，学生访问草稿按不存在处理。 */
    private void requireVisible(QuizRepository.Row row, String role) {
        if (!"TEACHER".equals(role) && !"PUBLISHED".equals(row.status())) {
            throw QuizException.notFound("测验不存在");
        }
    }

    private QuizView view(QuizRepository.Row row) {
        return new QuizView(row.id(), row.courseId(), row.chapterId(), row.title(), row.requirements(),
                row.status(), row.maxAttempts(), row.publishedAt(),
                row.totalPoints(), row.questionCount(), row.revision());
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
}
