package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.UserRole;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.service.*;
import org.apache.pdfbox.Loader;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "AI_PROVIDER=")
@AutoConfigureMockMvc
class ProductOperationsTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired QuestionCsvImport imports;
    @Autowired QuestionBanks banks;
    @Autowired com.quizapp.backend.security.RateLimits limits;
    @Autowired MediaAssets media;
    @Autowired IntegrityEvents signals;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired QuizReportFiles files;
    @Autowired QuizReportData analytics;
    @Autowired LearnerRepository learners;
    @Autowired Notifications notifications;
    @Autowired JdbcClient jdbc;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired tools.jackson.databind.ObjectMapper json;

    @Test
    void protectsMediaAndImportsAndExportsRealFiles() throws Exception {
        UUID owner = account("Teacher", UserRole.TEACHER);
        UUID outsider = account("Teacher", UserRole.TEACHER);
        var quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Operations", null, "CSV"));
        var settings = new QuizDtos.PatchDraft();
        settings.setRevision(0);
        settings.setIntegrityEnabled(true);
        settings.setVisibility(QuizPolicy.Visibility.PUBLIC);
        int revision = quizzes.patch(owner, quiz.id(), settings).revision();
        var invalid = imports.preview(owner, quiz.id(), csv(QuestionCsvImport.TEMPLATE.replace(",7,1", ",7,9")));
        assertThat(invalid.valid()).isFalse();
        var imported = imports.preview(owner, quiz.id(), csv(QuestionCsvImport.TEMPLATE));
        assertThat(imported.valid()).isTrue();
        assertThatThrownBy(() -> imports.apply(outsider, quiz.id(), new QuestionCsvImport.Apply(imported.importId(), revision)))
                .isInstanceOf(ResourceNotFoundException.class);
        var draft = imports.apply(owner, quiz.id(), new QuestionCsvImport.Apply(imported.importId(), revision));
        assertThat(draft.questions()).hasSize(2);
        assertThatThrownBy(() -> imports.apply(owner, quiz.id(), new QuestionCsvImport.Apply(imported.importId(), draft.revision())))
                .isInstanceOf(ResourceNotFoundException.class);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        var upload = media.upload(owner, new MockMultipartFile("file", "pic.png", "image/png", bytes.toByteArray()));
        assertThatThrownBy(() -> media.upload(owner, new MockMultipartFile("file", "fake.png", "image/png", new byte[]{1, 2})))
                .isInstanceOf(BusinessRuleException.class);
        var assetQuestion = new TypedQuestion(TypedQuestion.Type.NUMERIC, "Size", 1, null, null,
                null, null, null, java.math.BigDecimal.valueOf(2), java.math.BigDecimal.ZERO, null, null, null, null, upload.id());
        var added = questions.create(owner, quiz.id(), QuizDtos.QuestionInput.from(assetQuestion, draft.revision()));
        assertThatThrownBy(() -> media.delete(owner, upload.id())).isInstanceOf(ConflictException.class);
        var published = versions.publish(owner, quiz.id(), added.revision());
        var started = play.start(published.code(), "=FORMULA");
        var id = started.attemptId();
        assertThatThrownBy(() -> media.get(outsider, null, upload.id())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(media.get(null, started.attemptToken(), upload.id()).type()).isEqualTo("image/png");
        var event = new IntegrityEvents.Input(IntegrityEvents.ClientType.VISIBILITY_HIDDEN);
        signals.record(id, id, event);
        signals.record(id, id, event);
        assertThat(signals.timeline(owner, quiz.id(), id)).hasSize(1);
        attempts.submit(id, id);
        var filter = new QuizReportData.Filter(published.versionId(), QuizPolicy.Mode.ASSESSMENT, null, null, null, null);
        assertThat(analytics.summary(owner, quiz.id(), filter).blank()).isEqualTo(3);
        assertThat(analytics.optionDistribution(owner, quiz.id(), filter)).hasSize(3)
                .allSatisfy(row -> {
                    assertThat(row.presented()).isEqualTo(1);
                    assertThat(row.blank()).isEqualTo(1);
                });
        assertThatThrownBy(() -> analytics.optionDistribution(outsider, quiz.id(), filter)).isInstanceOf(ResourceNotFoundException.class);
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(files.spreadsheet(owner, quiz.id(), filter)))) {
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(1).getStringCellValue()).isEqualTo("=FORMULA");
        }
        try (var document = Loader.loadPDF(files.pdf(owner, quiz.id(), filter))) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
        }
        assertThat(analytics.summary(owner, quiz.id(), new QuizReportData.Filter(published.versionId(),
                QuizPolicy.Mode.PRACTICE, null, null, Instant.now().minusSeconds(60), null)).completed()).isZero();
    }

    @Test
    void bankImportAndCopyAreOwnedAtomicAndSingleUse() {
        UUID owner = account("Owner", UserRole.TEACHER);
        UUID other = account("Other", UserRole.TEACHER);
        var source = banks.create(owner, new QuestionBanks.Input("Source", null, null));
        var target = banks.create(owner, new QuestionBanks.Input("Target", null, null));
        var preview = imports.previewBank(owner, source.id(), csv(QuestionCsvImport.TEMPLATE));
        assertThat(preview.valid()).isTrue();
        var apply = new QuestionCsvImport.BankApply(preview.importId());
        assertThatThrownBy(() -> imports.applyBank(other, source.id(), apply)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> imports.applyBank(owner, target.id(), apply)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(imports.applyBank(owner, source.id(), apply).imported()).isEqualTo(2);
        assertThatThrownBy(() -> imports.applyBank(owner, source.id(), apply)).isInstanceOf(ResourceNotFoundException.class);
        var originals = banks.items(owner, source.id(), "", "", 0, 20).getContent();
        var ids = originals.stream().map(QuestionBanks.Item::id).toList();
        assertThatThrownBy(() -> banks.bulkCopy(owner, source.id(), new QuestionBanks.BulkCopy(target.id(), List.of(ids.getFirst(), UUID.randomUUID()))))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(banks.items(owner, target.id(), "", "", 0, 20).getContent()).isEmpty();
        assertThat(banks.bulkCopy(owner, source.id(), new QuestionBanks.BulkCopy(target.id(), ids)).copied()).isEqualTo(2);
        assertThat(banks.items(owner, target.id(), "", "", 0, 20).getContent())
                .extracting(QuestionBanks.Item::id).doesNotContainAnyElementsOf(ids);
    }

    @Test
    void keepsModerationAndNotificationsPrivateAndReturnsExplicitNoProvider() throws Exception {
        UUID teacher = account("Teacher", UserRole.TEACHER);
        UUID student = account("Student", UserRole.STUDENT);
        UUID admin = account("Admin", UserRole.SUPER_ADMIN);
        String teacherToken = "Bearer " + jwt.issue(teacher, UserRole.TEACHER);
        String studentToken = "Bearer " + jwt.issue(student, UserRole.STUDENT);
        String adminToken = "Bearer " + jwt.issue(admin, UserRole.SUPER_ADMIN);
        mvc.perform(get("/api/v1/admin/overview").header("Authorization", studentToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/overview").header("Authorization", adminToken)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/quizzes").header("Authorization", adminToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/users").header("Authorization", adminToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].email").doesNotExist());
        mvc.perform(get("/api/v1/ai/capabilities").header("Authorization", teacherToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.configured").value(false));
        mvc.perform(post("/api/v1/ai/jobs").header("Authorization", teacherToken).contentType("application/json")
                .content("{\"topic\":\"Algebra\",\"count\":1,\"language\":\"EN\",\"difficulty\":\"EASY\",\"types\":[\"NUMERIC\"]}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));
        mvc.perform(post("/api/v1/ai/advice/analytics?async=true").header("Authorization", teacherToken).contentType("application/json")
                .content("{\"quizId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));
        notifications.add(teacher, Notifications.Type.QUIZ_MODERATION_NOTICE, null, "fixture");
        notifications.add(teacher, Notifications.Type.QUIZ_MODERATION_NOTICE, null, "fixture");
        var id = notifications.list(teacher, 0, 20).page().getContent().getFirst().id();
        mvc.perform(patch("/api/v1/notifications/" + id + "/read").header("Authorization", studentToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/notifications/read-all").header("Authorization", teacherToken)).andExpect(status().isOk());
        assertThat(notifications.list(teacher, 0, 20).unread()).isZero();
    }

    @Test
    void deterministicProviderRunsTheJobLifecycleWithoutExternalCalls() throws Exception {
        UUID owner = account("Teacher", UserRole.TEACHER);
        UUID outsider = account("Teacher", UserRole.TEACHER);
        var choice = new TypedQuestion(TypedQuestion.Type.SHORT_ANSWER, "Sample prompt", 1, null, null,
                null, List.of("fixture"), false, null, null, null, null, null, null, null);
        var provider = new QuizAiProvider() {
            @Override public boolean configured() { return true; }
            @Override public boolean supportsAdvice() { return true; }
            @Override public List<TypedQuestion> suggest(AiAuthoring.Request input, String text) { return List.of(choice); }
            @Override public String adviseInBackground(AiAdvice.Context context) { return "Try another example with the class."; }
        };
        var submitted = new ArrayList<Runnable>();
        var ai = new AiAuthoring(jdbc, provider, json, transactions, submitted::add);
        var request = new AiAuthoring.Request("Fixture", 1, "EN", QuizPolicy.Difficulty.EASY,
                List.of(TypedQuestion.Type.SHORT_ANSWER), null);
        var pending = ai.generate(owner, request, null);
        assertThat(pending.status()).isEqualTo(AiAuthoring.Status.PENDING);
        jdbc.sql("update ai_jobs set created_at = now() - interval '2 minutes' where id = :id").param("id", pending.id()).update();
        ai.recover();
        assertThatThrownBy(() -> ai.generate(owner, request, null)).isInstanceOf(ConflictException.class);
        submitted.removeFirst().run();
        var job = ai.job(owner, pending.id());
        assertThat(job.status()).isEqualTo(AiAuthoring.Status.SUCCEEDED);
        assertThat(job.suggestions()).extracting(TypedQuestion::text).containsExactly("Sample prompt");
        assertThatThrownBy(() -> ai.job(outsider, job.id())).isInstanceOf(ResourceNotFoundException.class);
        var invalid = ai.generate(owner, new AiAuthoring.Request("Fixture", 2, "EN", QuizPolicy.Difficulty.EASY,
                List.of(TypedQuestion.Type.SHORT_ANSWER), null), null);
        submitted.removeFirst().run();
        assertThat(ai.job(owner, invalid.id()).errorCode()).isEqualTo("AI_INVALID_OUTPUT");

        var cancelled = ai.generate(owner, request, null);
        assertThat(ai.cancel(owner, cancelled.id()).status()).isEqualTo(AiAuthoring.Status.CANCELLED);
        submitted.removeFirst().run();
        assertThat(ai.job(owner, cancelled.id()).suggestions()).isEmpty();

        var saturated = new AiAuthoring(jdbc, provider, json, transactions, task -> { throw new RejectedExecutionException(); });
        assertThat(saturated.generate(owner, request, null).errorCode()).isEqualTo("AI_QUEUE_FULL");

        var advice = ai.advise(owner, new AiAdvice.Grading(5, "Private fixture excerpt"));
        assertThat(advice.status()).isEqualTo(AiAuthoring.Status.PENDING);
        submitted.removeFirst().run();
        assertThat(ai.adviceJob(owner, advice.id()).advice()).isEqualTo("Try another example with the class.");
        assertThatThrownBy(() -> ai.adviceJob(outsider, advice.id())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> ai.job(owner, advice.id())).isInstanceOf(ResourceNotFoundException.class);
        jdbc.sql("update ai_jobs set created_at = now() - interval '2 hours' where id = :id").param("id", advice.id()).update();
        ai.recover();
        assertThatThrownBy(() -> ai.adviceJob(owner, advice.id())).isInstanceOf(ResourceNotFoundException.class);
        var report = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(report)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
            zip.write("""
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p>
                    <w:r><w:t>Safe fixture text</w:t></w:r></w:p></w:body></w:document>
                    """.getBytes(StandardCharsets.UTF_8));
        }
        assertThat(AiDocumentText.read(new MockMultipartFile("file", "fixture.docx", null, report.toByteArray())))
                .isEqualTo("Safe fixture text");
    }

    private static MockMultipartFile csv(String text) {
        return new MockMultipartFile("file", "questions.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8));
    }

    private UUID account(String name, UserRole role) {
        UUID id = auth.register(new RegisterRequestDto(name, UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
        if (role != UserRole.TEACHER) {
            jdbc.sql("update users set role = cast(:role as user_role) where id = :id").param("id", id).param("role", role.name()).update();
        }
        if (role == UserRole.STUDENT) {
            learners.create(id);
        }
        return id;
    }
}
