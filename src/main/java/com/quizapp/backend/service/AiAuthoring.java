package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.product.TypedQuestion.Type;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@Service
public class AiAuthoring {
    private static final Logger log = LoggerFactory.getLogger(AiAuthoring.class);
    private final JdbcClient jdbc;
    private final QuizAiProvider provider;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private final Executor executor;

    public AiAuthoring(JdbcClient jdbc, QuizAiProvider provider, ObjectMapper json, TransactionTemplate transactions,
                       @Qualifier("aiAuthoringExecutor") Executor executor) {
        this.jdbc = jdbc;
        this.provider = provider;
        this.json = json;
        this.transactions = transactions;
        this.executor = executor;
    }

    public enum Status { PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED }

    public record Request(@Size(max = 300) String topic, @NotNull @Min(1) @Max(20) Integer count,
                          @NotNull @Pattern(regexp = "AZ|EN") String language, @NotNull QuizPolicy.Difficulty difficulty,
                          @NotNull @Size(min = 1, max = 7) List<@NotNull Type> types,
                          @Size(max = 1000) String instructions) {}
    public record Capabilities(boolean configured, List<String> purposes) {}
    public record Job(UUID id, Status status, List<TypedQuestion> suggestions, String errorCode) {}

    public static final class Unavailable extends RuntimeException {}

    public Capabilities capabilities() {
        if (!provider.configured()) return new Capabilities(false, List.of());
        return new Capabilities(true, provider.supportsAdvice()
                ? List.of("TOPIC", "DOCUMENT", "ANALYTICS_ADVICE", "GRADING_ADVICE") : List.of("TOPIC", "DOCUMENT"));
    }

    public Job document(UUID owner, Request input, MultipartFile file) {
        requireProvider();
        return generate(owner, input, AiDocumentText.read(file));
    }

    public Job generate(UUID owner, Request input, String source) {
        requireProvider();
        if (source == null && (input.topic() == null || input.topic().isBlank())) {
            throw new BusinessRuleException("A topic is required");
        }
        UUID id = transactions.execute(transaction -> {
            jdbc.sql("select id from users where id = :owner for update").param("owner", owner).query(UUID.class).single();
            long active = jdbc.sql("""
                    select count(*) from ai_jobs where owner_id = :owner and status in ('PENDING','RUNNING')
                    """).param("owner", owner).query(Long.class).single();
            if (active != 0) {
                throw new ConflictException("Another authoring job is already running");
            }
            return jdbc.sql("insert into ai_jobs (owner_id, status, purpose) values (:owner, 'PENDING', :purpose) returning id")
                    .param("owner", owner).param("purpose", source == null ? "TOPIC" : "DOCUMENT").query(UUID.class).single();
        });
        try {
            executor.execute(() -> run(id, input, source));
        } catch (RejectedExecutionException busy) {
            jdbc.sql("update ai_jobs set status = 'FAILED', error_code = 'AI_QUEUE_FULL' where id = :id and status = 'PENDING'")
                    .param("id", id).update();
        }
        return job(owner, id);
    }

    private void run(UUID id, Request input, String source) {
        if (jdbc.sql("update ai_jobs set status = 'RUNNING' where id = :id and status = 'PENDING'").param("id", id).update() == 0) {
            return;
        }
        try {
            var suggestions = provider.suggest(input, source);
            if (suggestions == null || suggestions.size() != input.count()
                    || suggestions.stream().anyMatch(q -> q == null || !input.types().contains(q.type()) || q.mediaId() != null)) {
                throw new BusinessRuleException("Invalid question suggestions");
            }
            var clean = suggestions.stream().map(TypedScoring::validate).toList();
            jdbc.sql("update ai_jobs set status = 'SUCCEEDED', suggestions = cast(:content as jsonb) where id = :id and status = 'RUNNING'")
                    .param("id", id).param("content", json.writeValueAsString(clean)).update();
        } catch (RuntimeException failure) {
            String code = failure instanceof BusinessRuleException ? "AI_INVALID_OUTPUT" : "AI_PROVIDER_FAILED";
            log.warn("AI authoring job {} failed with {} ({})", id, code, failure.getClass().getSimpleName());
            jdbc.sql("update ai_jobs set status = 'FAILED', error_code = :code where id = :id and status = 'RUNNING'")
                    .param("id", id).param("code", code).update();
        }
    }

    public Job job(UUID owner, UUID id) {
        return jdbc.sql("""
                select id, status, suggestions, error_code from ai_jobs where owner_id = :owner and id = :id
                """).param("owner", owner).param("id", id).query((rs, i) -> new Job(rs.getObject("id", UUID.class),
                Status.valueOf(rs.getString("status")), List.of(json.readValue(rs.getString("suggestions"), TypedQuestion[].class)),
                rs.getString("error_code"))).optional().orElseThrow(() -> new ResourceNotFoundException("Authoring job not found"));
    }

    public Job cancel(UUID owner, UUID id) {
        jdbc.sql("update ai_jobs set status = 'CANCELLED' where owner_id = :owner and id = :id and status in ('PENDING','RUNNING')")
                .param("owner", owner).param("id", id).update();
        return job(owner, id);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void recover() {
        jdbc.sql("""
                update ai_jobs set status = 'FAILED', error_code = 'AI_JOB_EXPIRED'
                where status in ('PENDING','RUNNING') and created_at < now() - interval '5 minutes'
                """).update();
    }

    private void requireProvider() {
        if (!provider.configured()) {
            throw new Unavailable();
        }
    }
}
