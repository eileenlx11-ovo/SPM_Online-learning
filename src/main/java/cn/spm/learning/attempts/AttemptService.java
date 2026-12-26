package cn.spm.learning.attempts;

import cn.spm.learning.platform.AuditLog;
import cn.spm.learning.platform.SubmissionGuard;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

import static cn.spm.learning.attempts.AttemptModels.*;

/** F 通过 gradeShortAnswer 保存简答分；H 发布成绩后，错题查询自动归集。 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AttemptService {
    private final AttemptRepository repo;
    private final AttemptAccess access;
    private final ObjectMapper json;
    private final SubmissionGuard guard;
    private final AuditLog audit;

    AttemptService(AttemptRepository repo, AttemptAccess access, ObjectMapper json,
                   SubmissionGuard guard, AuditLog audit) {
        this.repo = repo;
        this.access = access;
        this.json = json;
        this.guard = guard;
        this.audit = audit;
    }

    public List<Course> courses() { return repo.courses(access.student()); }

    public List<QuizSummary> quizzes(long courseId) {
        long studentId = access.student();
        access.member(courseId, studentId);
        return repo.summaries(courseId, studentId);
    }

    public Requirements requirements(long quizId) {
        long studentId = access.student();
        var quiz = publishedQuiz(quizId, studentId);
        var items = repo.items(quizId, null);
        return new Requirements(quiz.id(), quiz.courseId(), quiz.title(), quiz.requirements(), quiz.maxAttempts(),
                (int) repo.attempts(quizId, studentId).stream().filter(a -> !"DRAFT".equals(a.status())).count(),
                "ARCHIVED".equals(quiz.courseStatus()), repo.published(quizId),
                items.stream().map(this::question).toList(), total(items));
    }

    public Receipt start(long quizId) {
        long studentId = access.student();
        publishedQuiz(quizId, studentId);
        repo.lockQuiz(quizId);
        var quiz = publishedQuiz(quizId, studentId);
        guard.quiz(quizId);
        requireUnpublished(quizId);
        var previous = repo.attempts(quizId, studentId);
        var draft = previous.stream().filter(a -> "DRAFT".equals(a.status())).findFirst();
        if (draft.isPresent()) return receipt(draft.get());
        if (previous.size() >= quiz.maxAttempts()) throw AttemptException.conflict("已达到该测验的提交次数限制");
        var items = repo.items(quizId, null);
        if (items.isEmpty()) throw AttemptException.conflict("试卷尚未配置题目，请联系教师");
        items.forEach(this::validateSnapshot);
        int next = previous.stream().mapToInt(AttemptRepository.Attempt::attemptNo).max().orElse(0) + 1;
        return receipt(repo.attempt(repo.create(quizId, studentId, next)));
    }

    public Detail detail(long attemptId) {
        long studentId = access.student();
        ownAttempt(attemptId, studentId);
        // 保持题目和版本来自同一次保存，避免读到版本号与答案不一致的答卷。
        repo.lockAttempt(attemptId);
        var attempt = ownAttempt(attemptId, studentId);
        var quiz = repo.quiz(attempt.quizId());
        var receipt = receipt(attempt);
        return new Detail(attempt.id(), attempt.quizId(), quiz.courseId(), quiz.title(), attempt.status(),
                attempt.attemptNo(), attempt.submittedAt(), receipt.objectiveScore(), receipt.pendingManualGrading(),
                "ARCHIVED".equals(quiz.courseStatus()), repo.published(quiz.id()), attempt.revision(),
                repo.items(attempt.quizId(), attempt.id()).stream().map(this::question).toList());
    }

    public Receipt receipt(long attemptId) { return receipt(ownAttempt(attemptId, access.student())); }

    public Receipt save(long attemptId, SaveAnswers request, Long revision) {
        long studentId = access.student();
        var attempt = ownAttempt(attemptId, studentId);
        repo.lockQuiz(attempt.quizId());
        repo.lockAttempt(attemptId);
        attempt = ownAttempt(attemptId, studentId);
        editable(attempt, revision);
        var items = repo.items(attempt.quizId(), attempt.id());
        Map<Long, AttemptRepository.Item> byId = new HashMap<>();
        items.forEach(item -> byId.put(item.questionId(), item));
        Set<Long> seen = new HashSet<>();
        if (request == null || request.answers() == null || request.answers().isEmpty() || request.answers().size() > items.size())
            throw AttemptException.invalid("请提供要暂存的答案");
        for (var input : request.answers()) {
            if (input == null || !seen.add(input.questionId()) || !byId.containsKey(input.questionId()))
                throw AttemptException.invalid("题号重复或不属于本试卷");
            validateAnswer(byId.get(input.questionId()).type(), options(byId.get(input.questionId()).optionsJson()),
                    input.answerText(), true);
        }
        for (var input : request.answers()) repo.saveAnswer(attemptId, input.questionId(), input.answerText());
        repo.advanceRevision(attemptId);
        return receipt(repo.attempt(attemptId));
    }

    public Receipt submit(long attemptId, Long revision) {
        long studentId = access.student();
        var attempt = ownAttempt(attemptId, studentId);
        repo.lockQuiz(attempt.quizId());
        repo.lockAttempt(attemptId);
        attempt = ownAttempt(attemptId, studentId);
        // 已提交回执优先返回：网络重试、重复点击、课程后续归档均不生成第二次交卷。
        if (!"DRAFT".equals(attempt.status())) return receipt(attempt);
        editable(attempt, revision);
        var items = repo.items(attempt.quizId(), attempt.id());
        if (items.isEmpty()) throw AttemptException.conflict("试卷没有题目");
        for (var item : items) {
            validateSnapshot(item);
            validateAnswer(item.type(), options(item.optionsJson()), item.answerText(), true);
            if (!"SHORT".equals(item.type())) {
                boolean correct = normalize(item.answerText()).equals(normalize(item.correctAnswer()));
                repo.score(attemptId, item.questionId(), correct ? item.points() : BigDecimal.ZERO, null);
            }
        }
        repo.submit(attemptId, items.stream().noneMatch(item -> "SHORT".equals(item.type())));
        return receipt(repo.attempt(attemptId));
    }

    /** F 模块在自己的 Controller 中调用；鉴权、评分覆盖与状态转换由 G 同一事务负责。 */
    public GradeResult gradeShortAnswer(long attemptId, long questionId, BigDecimal score, String feedback) {
        var attempt = repo.attempt(attemptId);
        var quiz = repo.quiz(attempt.quizId());
        long teacherId = access.teacher(quiz.courseId());
        repo.lockQuiz(quiz.id());
        repo.lockAttempt(attemptId);
        attempt = repo.attempt(attemptId);
        if ("DRAFT".equals(attempt.status())) throw AttemptException.conflict("草稿答卷不能批改");
        if (repo.published(quiz.id())) throw AttemptException.conflict("成绩已发布，不能再修改评分");
        var item = repo.items(quiz.id(), attemptId).stream().filter(q -> q.questionId() == questionId)
                .findFirst().orElseThrow(AttemptException::missing);
        if (!"SHORT".equals(item.type())) throw AttemptException.invalid("此接口只用于简答题评分");
        if (score == null || score.scale() > 2 || score.signum() < 0 || score.compareTo(item.points()) > 0)
            throw AttemptException.invalid("分数应在零分至本题满分之间，最多两位小数");
        if (feedback != null && feedback.length() > 20000) throw AttemptException.invalid("评语过长");
        repo.score(attemptId, questionId, score, feedback);
        boolean graded = repo.items(quiz.id(), attemptId).stream().allMatch(q -> q.score() != null);
        repo.finishGrading(attemptId, graded);
        audit.record(teacherId, AuditLog.Action.UPDATE, AuditLog.Target.GRADE, attemptId, true);
        return new GradeResult(attemptId, graded ? "GRADED" : "SUBMITTED");
    }

    /** F 的待批页面可读取已提交答卷，不需要直接读写 G 的表。 */
    public List<Review> submittedForReview(long quizId) {
        var quiz = repo.quiz(quizId);
        access.teacher(quiz.courseId());
        return repo.submitted(quizId).stream().map(a -> new Review(a.id(), a.studentId(), a.attemptNo(),
                a.status(), a.submittedAt(), repo.items(quizId, a.id()).stream().map(this::question).toList())).toList();
    }

    public List<WrongQuestion> wrongQuestions() {
        long studentId = access.student();
        collect(studentId);
        return repo.wrongBook(studentId).stream().map(w -> new WrongQuestion(w.questionId(), w.attemptId(),
                w.quizId(), w.courseId(), w.quizTitle(), w.type(), w.content(), options(w.optionsJson()), w.points(),
                w.answerText(), w.practiceCount(), w.lastPracticedAt())).toList();
    }

    public PracticeResult practice(long questionId, String answerText) {
        long studentId = access.student();
        collect(studentId);
        var item = repo.wrongBook(studentId).stream().filter(w -> w.questionId() == questionId)
                .findFirst().orElseThrow(AttemptException::missing);
        validateAnswer(item.type(), options(item.optionsJson()), answerText, false);
        boolean correct = normalize(answerText).equals(normalize(item.correctAnswer()));
        repo.practiced(studentId, questionId);
        return new PracticeResult(questionId, correct,
                correct ? "回答正确。" : "回答有误，请再试一次。", item.practiceCount() + 1);
    }

    private void collect(long studentId) {
        repo.lockStudentWrongBook(studentId);
        Set<Long> collected = new HashSet<>();
        for (var wrong : repo.wrongCandidates(studentId)) {
            if (collected.add(wrong.questionId())) repo.collect(studentId, wrong.questionId(), wrong.attemptId());
        }
    }

    private AttemptRepository.Quiz publishedQuiz(long quizId, long studentId) {
        var quiz = repo.quiz(quizId);
        access.member(quiz.courseId(), studentId);
        if (!"PUBLISHED".equals(quiz.status())) throw AttemptException.missing();
        return quiz;
    }

    private AttemptRepository.Attempt ownAttempt(long id, long studentId) {
        var attempt = repo.attempt(id);
        if (attempt.studentId() != studentId) throw AttemptException.missing();
        publishedQuiz(attempt.quizId(), studentId);
        return attempt;
    }

    private void requireUnpublished(long quizId) {
        if (repo.published(quizId)) throw AttemptException.conflict("成绩已发布，不能再作答或交卷");
    }

    private void editable(AttemptRepository.Attempt attempt, Long revision) {
        if (!"DRAFT".equals(attempt.status())) throw AttemptException.conflict("已交答卷不能修改");
        guard.attempt(attempt.id());
        requireUnpublished(attempt.quizId());
        if (revision == null || revision < 0) throw AttemptException.invalid("请重新打开答卷获取草稿版本");
        if (revision != attempt.revision()) {
            throw AttemptException.conflict("其他页面已更新答卷，本次操作未生效。请先复制要保留的答案，再刷新核对");
        }
    }

    private Receipt receipt(AttemptRepository.Attempt attempt) {
        BigDecimal objective = null;
        if ("GRADED".equals(attempt.status()) && repo.published(attempt.quizId())) {
            var items = repo.items(attempt.quizId(), attempt.id());
            if (!items.isEmpty() && items.stream().allMatch(i -> i.score() != null)) {
                objective = items.stream().filter(i -> !"SHORT".equals(i.type()))
                        .map(AttemptRepository.Item::score).reduce(BigDecimal.ZERO, BigDecimal::add);
            }
        }
        return new Receipt(attempt.id(), attempt.quizId(), attempt.status(), attempt.attemptNo(), attempt.submittedAt(),
                objective, "SUBMITTED".equals(attempt.status()), attempt.revision());
    }

    private Question question(AttemptRepository.Item item) {
        return new Question(item.questionId(), item.type(), item.content(), options(item.optionsJson()), item.points(), item.answerText());
    }

    private List<String> options(String raw) {
        if (raw == null) return List.of();
        try { return List.copyOf(json.readValue(raw, new TypeReference<List<String>>() {})); }
        catch (Exception ex) { throw AttemptException.conflict("试卷选项格式有误，请联系教师"); }
    }

    private void validateSnapshot(AttemptRepository.Item item) {
        if (!Set.of("SINGLE", "TRUE_FALSE", "SHORT").contains(item.type()) || item.points().signum() <= 0)
            throw AttemptException.conflict("试卷题目配置不完整，请联系教师");
        if (!"SHORT".equals(item.type())) {
            try { validateAnswer(item.type(), options(item.optionsJson()), item.correctAnswer(), false); }
            catch (AttemptException ex) { throw AttemptException.conflict("试卷标准答案配置不完整，请联系教师"); }
        }
    }

    private void validateAnswer(String type, List<String> options, String text, boolean allowBlank) {
        if (text != null && text.length() > 20000) throw AttemptException.invalid("单题答案最多 20000 字符");
        if (text == null || text.isBlank()) {
            if (allowBlank) return;
            throw AttemptException.invalid("请先选择答案");
        }
        if ("TRUE_FALSE".equals(type) && !Set.of("TRUE", "FALSE").contains(text))
            throw AttemptException.invalid("判断题答案应为 TRUE 或 FALSE");
        if ("SINGLE".equals(type) && (text.length() != 1 || text.charAt(0) < 'A'
                || text.charAt(0) > 'Z' || text.charAt(0) - 'A' >= options.size()))
            throw AttemptException.invalid("请选择本题提供的单选选项");
    }

    private static BigDecimal total(List<AttemptRepository.Item> items) {
        return items.stream().map(AttemptRepository.Item::points).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String normalize(String value) { return value == null ? "" : value.trim(); }
}
