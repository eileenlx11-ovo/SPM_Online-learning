package cn.spm.learning.quizzes;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static cn.spm.learning.quizzes.QuizDtos.*;

/** 教师批改简答题；分数覆盖保存，全部题目有分后答卷才变为 GRADED。 */
@Service
class GradingService {
    private final GradingRepository grading;
    private final QuizRepository quizzes;
    private final QuizIdentity identity;

    GradingService(GradingRepository grading, QuizRepository quizzes, QuizIdentity identity) {
        this.grading = grading;
        this.quizzes = quizzes;
        this.identity = identity;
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
        if (attempt.quizId() != quizId) {
            throw QuizException.notFound("答卷不存在");
        }
        List<AnswerView> answers = grading.findAnswers(attemptId).stream()
                .map(a -> new AnswerView(a.questionId(), a.type(), a.content(), a.answerText(),
                        a.points(), a.score(), a.feedback(), a.correctAnswer()))
                .toList();
        return new AttemptDetail(attempt.id(), attempt.quizId(), quiz.title(), attempt.studentId(),
                attempt.studentName(), attempt.status(), attempt.submittedAt(), attempt.gradedAt(), answers);
    }

    @Transactional
    GradeResult grade(long attemptId, long questionId, GradeRequest request) {
        GradingRepository.AttemptRow attempt = grading.findAttempt(attemptId)
                .orElseThrow(() -> QuizException.notFound("答卷不存在"));
        identity.requireTeacher(attempt.courseId());
        if ("DRAFT".equals(attempt.status())) {
            throw QuizException.conflict("答卷尚未提交，不能批改");
        }
        GradingRepository.AnswerRow answer = grading.findAnswer(attemptId, questionId)
                .orElseThrow(() -> QuizException.notFound("该答卷中没有这道题"));
        if (!"SHORT".equals(answer.type())) {
            throw QuizException.invalid("只有简答题需要人工批改");
        }
        if (request == null || request.score() == null) {
            throw QuizException.invalid("必须填写得分");
        }
        BigDecimal score = request.score();
        if (score.signum() < 0) {
            throw QuizException.invalid("得分不能为负数");
        }
        if (score.compareTo(answer.points()) > 0) {
            throw QuizException.invalid("得分不能超过该题满分 " + answer.points());
        }
        if (score.stripTrailingZeros().scale() > 2) {
            throw QuizException.invalid("得分最多保留两位小数");
        }
        String feedback = request.feedback() == null ? null : request.feedback().trim();

        grading.updateGrade(attemptId, questionId, score, feedback);
        boolean allGraded = grading.countUngraded(attemptId) == 0;
        String status = attempt.status();
        if (allGraded) {
            grading.markGraded(attemptId, Instant.now());
            status = "GRADED";
        }
        return new GradeResult(attemptId, questionId, status, score, allGraded);
    }
}
