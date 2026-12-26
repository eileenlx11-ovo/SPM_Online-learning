package cn.spm.learning.attempts;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** G 模块的公开交接对象。学生对象始终不包含试卷标准答案。 */
public final class AttemptModels {
    private AttemptModels() {}

    public record Course(long id, String title, String status) {}
    public record QuizSummary(long id, String title, String requirements, int maxAttempts,
                              int usedAttempts, Long currentAttemptId, String status,
                              BigDecimal totalPoints, int questionCount, Instant publishedAt, boolean gradesPublished) {}
    public record Question(long questionId, String type, String content, List<String> options,
                           BigDecimal points, String answerText) {}
    public record Requirements(long id, long courseId, String title, String requirements,
                               int maxAttempts, int usedAttempts, boolean courseArchived, boolean gradesPublished,
                               List<Question> questions, BigDecimal totalPoints) {}
    public record Receipt(long id, long quizId, String status, int attemptNo,
                          Instant submittedAt, @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal objectiveScore,
                          boolean pendingManualGrading, long revision) {}
    public record Detail(long id, long quizId, long courseId, String title, String status, int attemptNo,
                         Instant submittedAt, @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal objectiveScore,
                         boolean pendingManualGrading,
                         boolean courseArchived, boolean gradesPublished, long revision, List<Question> questions) {}
    public record AnswerInput(@Positive long questionId, @Size(max = 20000) String answerText) {}
    public record SaveAnswers(@NotEmpty List<@NotNull @Valid AnswerInput> answers) {}
    public record PracticeInput(@NotBlank @Size(max = 20000) String answerText) {}
    public record WrongQuestion(long questionId, long attemptId, long quizId, long courseId, String quizTitle,
                                String type, String content, List<String> options,
                                BigDecimal points, String answerText, int practiceCount,
                                Instant lastPracticedAt) {}
    public record PracticeResult(long questionId, boolean correct, String feedback, int practiceCount) {}
    public record GradeResult(long attemptId, String status) {}
    public record Review(long attemptId, long studentId, int attemptNo, String status,
                         Instant submittedAt, List<Question> questions) {}
}
