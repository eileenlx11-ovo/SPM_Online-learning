package cn.spm.learning.quizzes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** F 模块的请求和响应对象，字段名与 docs/api.md 保持一致。 */
final class QuizDtos {
    private QuizDtos() {
    }

    record QuestionRequest(
            Long chapterId,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            List<String> options,
            String correctAnswer) {
    }

    /** 局部修改，null 表示不修改该字段。 */
    record QuestionPatch(
            Long chapterId,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            List<String> options,
            String correctAnswer) {
    }

    record QuestionView(
            long id,
            Long chapterId,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            List<String> options,
            String correctAnswer) {
    }

    record QuizQuestionRequest(long questionId, BigDecimal points) {
    }

    record QuizCreateRequest(
            String title,
            String requirements,
            Long chapterId,
            Integer maxAttempts,
            List<QuizQuestionRequest> questions) {
    }

    record QuizView(
            long id,
            long courseId,
            Long chapterId,
            String title,
            String requirements,
            String status,
            int maxAttempts,
            Instant publishedAt,
            BigDecimal totalPoints,
            int questionCount,
            long revision) {
    }

    record QuizQuestionView(
            long questionId,
            int positionNo,
            String type,
            String knowledgePoint,
            String difficulty,
            String content,
            List<String> options,
            BigDecimal points,
            String correctAnswer) {
    }

    record GradeRequest(BigDecimal score, String feedback) {
    }

    record GradeResult(
            long attemptId,
            long questionId,
            String status,
            BigDecimal score,
            boolean allGraded) {
    }

    record AttemptSummary(
            long id,
            long studentId,
            String studentName,
            String status,
            Instant submittedAt,
            BigDecimal totalScore,
            long pendingCount) {
    }

    record AnswerView(
            long questionId,
            String type,
            String content,
            String answerText,
            BigDecimal points,
            BigDecimal score,
            String feedback,
            String correctAnswer) {
    }

    record AttemptDetail(
            long id,
            long quizId,
            String quizTitle,
            long studentId,
            String studentName,
            String status,
            Instant submittedAt,
            Instant gradedAt,
            List<AnswerView> answers) {
    }
}
