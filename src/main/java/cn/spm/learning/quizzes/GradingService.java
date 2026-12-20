package cn.spm.learning.quizzes;

import cn.spm.learning.attempts.AttemptService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 教师批改简答题；评语、得分和答卷状态统一委托 G 的 AttemptService 在同一事务里保存。 */
@Service
class GradingService {
    private final GradingRepository grading;
    private final QuizRepository quizzes;
    private final QuizIdentity identity;
    private final AttemptService attemptService;

    GradingService(GradingRepository grading, QuizRepository quizzes, QuizIdentity identity,
                   AttemptService attemptService) {
        this.grading = grading;
        this.quizzes = quizzes;
        this.identity = identity;
        this.attemptService = attemptService;
    }

    List<AttemptSummary> attempts(long quizId) {
        QuizRepository.Row quiz = quizzes.findById(quizId)
                .orElseThrow(() -> QuizException.notFound("测验不存在"));
        identity.requireTeacher(quiz.courseId());
        return grading.findSummaries(quizId).stream()
                .map(row -> new AttemptSummary(row.id(), row.studentId(), row.studentName(),
                        row.status(), row.submittedAt(), row.totalScore(), row.pendingCount()))
                .toList();
    }

    AttemptDetail detail(long quizId, long attemptId) {
        QuizRepository.Row quiz = quizzes.findById(quizId)
                .orElseThrow(() -> QuizException.notFound("测验不存在"));
        identity.requireTeacher(quiz.courseId());
        GradingRepository.AttemptRow attempt = grading.findAttempt(attemptId)
                .orElseThrow(() -> QuizException.notFound("答卷不存在"));
        if (attempt.quizId() != quizId || "DRAFT".equals(attempt.status())) {
            throw QuizException.notFound("答卷不存在");
        }
        List<AnswerView> answers = grading.findAnswers(attemptId).stream()
                .map(a -> new AnswerView(a.questionId(), a.type(), a.content(), a.answerText(),
                        a.points(), a.score(), a.feedback(), a.correctAnswer()))
                .toList();
        return new AttemptDetail(attempt.id(), attempt.quizId(), quiz.title(), attempt.studentId(),
                attempt.studentName(), attempt.status(), attempt.submittedAt(), attempt.gradedAt(), answers);
    }

    /** 身份与 CSRF 在 F 侧先校验；评分覆盖、发布后锁定、行锁和审计日志由 G 的同一事务负责。 */
    GradeResult grade(long attemptId, long questionId, GradeRequest request, String csrfToken) {
        identity.requireId();
        identity.requireCsrf(csrfToken);
        BigDecimal score = request == null ? null : request.score();
        String feedback = request == null || request.feedback() == null ? null : request.feedback().trim();
        var result = attemptService.gradeShortAnswer(attemptId, questionId, score, feedback);
        return new GradeResult(attemptId, questionId, result.status(), score, "GRADED".equals(result.status()));
    }
}
