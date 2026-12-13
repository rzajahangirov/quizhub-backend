package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.CatalogReader;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ManualGradingService {
    private static final String SCOPE = """
            from attempt_answers x join attempts a on a.id = x.attempt_id
            join questions q on q.id = x.question_id join quiz_versions v on v.id = a.quiz_version_id
            join quizzes z on z.id = v.quiz_id
            where z.owner_id = :teacher and a.status in ('SUBMITTED','TIMED_OUT')
                and q.product_question->>'type' = 'ESSAY' and x.product_answer is not null
                and ((x.earned_points is not null) = :graded)
            """;

    private final JdbcClient jdbc;
    private final AttemptRepository attempts;
    private final AttemptAnswerRepository answers;
    private final AttemptFinalizer finalizer;
    private final Notifications notifications;

    public record GradeInput(@NotNull @Min(0) Integer revision,
                             @NotNull @DecimalMin("0") @Digits(integer = 3, fraction = 2) BigDecimal points,
                             @Size(max = 2000) String feedback, @Size(max = 500) String reason) {}

    public record GradeItem(UUID id, int revision, String quizTitle, String prompt, String rubric, String learnerAlias,
                            String answer, int maxPoints, BigDecimal points, String feedback, boolean finalized) {}

    @Transactional(readOnly = true)
    public PaginationPayload<GradeItem> list(UUID teacher, String status, int page, int size) {
        if (!status.equals("PENDING") && !status.equals("FINALIZED")) {
            throw new BusinessRuleException("Unsupported grading status");
        }
        boolean graded = status.equals("FINALIZED");
        var count = jdbc.sql("select count(*) " + SCOPE).param("teacher", teacher).param("graded", graded)
                .query(Long.class).single();
        var rows = jdbc.sql("""
                select x.id, x.grade_revision, v.title, q.text, q.product_question->>'rubric', a.player_name,
                       x.product_answer->>'text', (q.product_question->>'points')::int, x.earned_points, x.grade_feedback
                """ + SCOPE + " order by a.finished_at, x.id limit :size offset :offset")
                .param("teacher", teacher).param("graded", graded).param("size", size).param("offset", (long) page * size)
                .query((rs, index) -> new GradeItem(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getBigDecimal(9),
                        rs.getString(10), graded)).list();
        return CatalogReader.pagination(rows, page, size, count);
    }

    @Transactional
    public void apply(UUID teacher, UUID id, GradeInput input) {
        UUID attemptId = jdbc.sql("""
                select a.id from attempt_answers x join attempts a on a.id = x.attempt_id
                join quiz_versions v on v.id = a.quiz_version_id join quizzes q on q.id = v.quiz_id
                where x.id = :id and q.owner_id = :teacher
                """).param("id", id).param("teacher", teacher).query(UUID.class).optional()
                .orElseThrow(ManualGradingService::notFound);
        var attempt = attempts.lockById(attemptId).orElseThrow(ManualGradingService::notFound);
        if (attempt.getGradingStatus() == null) {
            throw new ConflictException("The attempt is not ready for grading");
        }
        var rows = answers.findByAttemptIdOrderByQuestionPositionAsc(attemptId);
        var answer = rows.stream().filter(row -> row.getId().equals(id)).findFirst().orElseThrow(ManualGradingService::notFound);
        var question = answer.getQuestion().getTyped();
        if (question == null || question.type() != TypedQuestion.Type.ESSAY || !answer.answered()) {
            throw notFound();
        }
        if (answer.getGradeRevision() != input.revision()) {
            throw new ConflictException("The grade revision has changed");
        }
        String reason = input.reason() == null ? null : input.reason().strip();
        var previous = answer.getEarnedPoints();
        if (previous != null && (reason == null || reason.isEmpty())) {
            throw new BusinessRuleException("A correction reason is required");
        }
        BigDecimal max = BigDecimal.valueOf(question.points());
        if (input.points().compareTo(max) > 0) {
            throw new BusinessRuleException("Points exceed the question maximum");
        }
        int revision = answer.getGradeRevision() + 1;
        String feedback = input.feedback() == null ? null : input.feedback().strip();
        jdbc.sql("""
                insert into manual_grade_history
                   (id, attempt_answer_id, grader_id, old_points, new_points, feedback, reason, revision)
                values (:id, :answer, :grader, :old, :new, :feedback, :reason, :revision)
                """).param("id", UUID.randomUUID()).param("answer", answer.getId()).param("grader", teacher)
                .param("old", previous, java.sql.Types.NUMERIC).param("new", input.points())
                .param("feedback", feedback, java.sql.Types.VARCHAR).param("reason", reason, java.sql.Types.VARCHAR)
                .param("revision", revision).update();
        answer.setEarnedPoints(input.points());
        answer.setCorrect(input.points().compareTo(max) == 0);
        answer.setGradeFeedback(feedback);
        answer.setGradeRevision(revision);
        boolean pending = attempt.getGradingStatus() == Attempt.GradingStatus.PENDING;
        finalizer.updateTotals(attempt, rows);
        if (pending && attempt.getGradingStatus() == Attempt.GradingStatus.FINALIZED && attempt.getStudentId() != null) {
            notifications.add(attempt.getStudentId(), Notifications.Type.GRADE_FINALIZED, attempt.getId(), attempt.getId().toString());
        }
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Gradable answer not found");
    }
}
