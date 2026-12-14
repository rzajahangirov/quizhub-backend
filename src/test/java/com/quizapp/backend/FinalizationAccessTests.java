package com.quizapp.backend;

import com.jayway.jsonpath.JsonPath;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.UserRole;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.security.RateLimits;
import com.quizapp.backend.security.RefreshCookies;
import com.quizapp.backend.service.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Finalization coverage for account suspension (V2-027), advisory AI (V2-026), WebP and live media (V2-023),
 * live invitations (V2-025) and option distribution (V2-021) against PostgreSQL with no external AI provider.
 */
@SpringBootTest(properties = "AI_PROVIDER=")
@AutoConfigureMockMvc
class FinalizationAccessTests extends PostgresTestSupport {
    private static final String PASSWORD = "Strong-fixture-password";
    private static final String ORIGIN = "http://localhost:5173";
    // 1x1 lossless (VP8L) and lossy (VP8) WebP images.
    private static final String LOSSLESS_WEBP = "UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==";
    private static final String LOSSY_WEBP = "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA";
    private static final List<QuizDtos.OptionInput> OPTIONS = List.of(new QuizDtos.OptionInput("A", true),
            new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false));

    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired MediaAssets media;
    @Autowired LiveSessions live;
    @Autowired Classrooms rooms;
    @Autowired Notifications notifications;
    @Autowired QuizReportData reports;
    @Autowired RateLimits limits;
    @Autowired LearnerRepository learners;
    @Autowired JdbcClient jdbc;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;

    // V2-027: suspension revokes refresh families, invalidates issued JWTs through the auth version, blocks
    // login and account-linked attempt capabilities, keeps admins out of scope, and restore needs a new login.
    @Test
    void suspensionBlocksTokensRefreshLoginAndCapabilitiesUntilExplicitRestore() throws Exception {
        UUID admin = account("Admin", UserRole.SUPER_ADMIN);
        UUID otherAdmin = account("Admin", UserRole.SUPER_ADMIN);
        String adminToken = "Bearer " + jwt.issue(admin, UserRole.SUPER_ADMIN);
        String ip = "198.51.100." + ThreadLocalRandom.current().nextInt(1, 250);
        String email = UUID.randomUUID() + "@example.test";
        UUID teacher = auth.register(new RegisterRequestDto("Suspended teacher", email, PASSWORD)).id();
        var session = mvc.perform(login(email, ip)).andExpect(status().isOk()).andReturn().getResponse();
        String original = "Bearer " + JsonPath.read(session.getContentAsString(), "$.data.accessToken");
        Cookie refresh = session.getCookie(RefreshCookies.NAME);
        assertThat(refresh).isNotNull();
        mvc.perform(get("/api/v1/quizzes").header(HttpHeaders.AUTHORIZATION, original)).andExpect(status().isOk());
        mvc.perform(accountStatus(teacher, "SUSPENDED", "Self escalation").header(HttpHeaders.AUTHORIZATION, original))
                .andExpect(status().isForbidden());

        UUID learner = account("Learner", UserRole.STUDENT);
        var started = play.startStudent(publish(teacher, null).code(), learner, null);
        String capability = "Bearer " + started.attemptToken();
        mvc.perform(get("/api/v1/attempts/" + started.attemptId()).header(HttpHeaders.AUTHORIZATION, capability))
                .andExpect(status().isOk());

        mvc.perform(accountStatus(otherAdmin, "SUSPENDED", "Admins are outside account moderation").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mvc.perform(accountStatus(teacher, "SUSPENDED", " ").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isBadRequest());
        mvc.perform(accountStatus(teacher, "SUSPENDED", "Synthetic suspension").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        mvc.perform(accountStatus(learner, "SUSPENDED", "Synthetic suspension").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/quizzes").header(HttpHeaders.AUTHORIZATION, original)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(refresh).header(HttpHeaders.ORIGIN, ORIGIN))
                .andExpect(status().isUnauthorized());
        mvc.perform(login(email, ip)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/attempts/" + started.attemptId()).header(HttpHeaders.AUTHORIZATION, capability))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from refresh_tokens where user_id = :id and revoked_at is null")
                .param("id", teacher).query(Long.class).single()).isZero();

        mvc.perform(accountStatus(teacher, "ACTIVE", "Synthetic restoration").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        mvc.perform(accountStatus(teacher, "ACTIVE", "Repeated restoration").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/quizzes").header(HttpHeaders.AUTHORIZATION, original)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(refresh).header(HttpHeaders.ORIGIN, ORIGIN))
                .andExpect(status().isUnauthorized());
        var restored = mvc.perform(login(email, ip)).andExpect(status().isOk()).andReturn().getResponse();
        String renewed = "Bearer " + JsonPath.read(restored.getContentAsString(), "$.data.accessToken");
        mvc.perform(get("/api/v1/quizzes").header(HttpHeaders.AUTHORIZATION, renewed)).andExpect(status().isOk());

        var history = jdbc.sql("select suspended, reason, admin_id from account_moderation where user_id = :id order by created_at, suspended desc")
                .param("id", teacher).query((rs, row) -> List.of(rs.getBoolean(1), rs.getString(2), rs.getObject(3, UUID.class))).list();
        assertThat(history).containsExactly(List.of(true, "Synthetic suspension", admin), List.of(false, "Synthetic restoration", admin));
        assertThat(jdbc.sql("select auth_version from users where id = :id").param("id", teacher).query(Long.class).single()).isEqualTo(2);
    }

    // V2-026: without a provider every advice route answers 503; with a deterministic provider the analytics
    // context is aggregate-only, essay advice needs an explicit privacy-checked teacher excerpt, and no grade changes.
    @Test
    void aiAdviceIsOwnedAdvisoryPrivacyCheckedAndHonestWithoutProvider() throws Exception {
        UUID owner = account("Teacher", UserRole.TEACHER);
        UUID outsider = account("Teacher", UserRole.TEACHER);
        String ownerToken = "Bearer " + jwt.issue(owner, UserRole.TEACHER);
        var essay = new TypedQuestion(TypedQuestion.Type.ESSAY, "Compare the two methods", 5, null, null,
                null, null, null, null, null, null, null, "Clear comparison", null, null);
        var quiz = publish(owner, essay);
        var started = play.start(quiz.code(), "Essay writer");
        UUID essayQuestion = started.questions().stream().filter(q -> q.type() == TypedQuestion.Type.ESSAY).findFirst().orElseThrow().id();
        attempts.save(started.attemptId(), started.attemptId(), essayQuestion,
                new TypedQuestion.Answer(TypedQuestion.Type.ESSAY, null, null, "Raw learner essay that stays in the database", null, null));
        attempts.submit(started.attemptId(), started.attemptId());
        UUID answer = jdbc.sql("select id from attempt_answers where attempt_id = :id and question_id = :q")
                .param("id", started.attemptId()).param("q", essayQuestion).query(UUID.class).single();

        mvc.perform(get("/api/v1/ai/capabilities").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.configured").value(false));
        mvc.perform(post("/api/v1/ai/advice/analytics").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quizId\":\"" + quiz.quizId() + "\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));
        mvc.perform(post("/api/v1/ai/advice/grading").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answerId\":\"" + answer + "\",\"excerpt\":\"A short excerpt\",\"privacyConfirmed\":true}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));

        var seen = new ArrayList<AiAdvice.Context>();
        var advice = new AiAdvice(provider(seen, "  Revisit the comparison criteria with the class.  "), reports, jdbc, limits);
        var analytics = advice.analytics(owner, new AiAdvice.AnalyticsRequest(quiz.quizId(), null));
        assertThat(analytics.advice()).isEqualTo("Revisit the comparison criteria with the class.");
        var summary = reports.summary(owner, quiz.quizId(), new QuizReportData.Filter(null, null, null, null, null, null));
        assertThat(seen).singleElement().isEqualTo(new AiAdvice.Analytics(summary.completed(), summary.averagePercent(),
                summary.medianPercent(), summary.passes(), summary.passEligible(), summary.correct(), summary.partial(),
                summary.blank(), summary.presented()));
        assertThatThrownBy(() -> advice.analytics(outsider, new AiAdvice.AnalyticsRequest(quiz.quizId(), null)))
                .isInstanceOf(ResourceNotFoundException.class);

        for (var unsafe : List.of(new AiAdvice.GradingRequest(answer, "A short excerpt", false),
                new AiAdvice.GradingRequest(answer, "Contact learner@example.test for context", true),
                new AiAdvice.GradingRequest(answer, "See https://example.test/profile", true))) {
            assertThatThrownBy(() -> advice.grading(owner, unsafe)).isInstanceOf(BusinessRuleException.class);
        }
        var excerpt = new AiAdvice.GradingRequest(answer, "The argument compares two methods but skips the trade-offs.", true);
        assertThatThrownBy(() -> advice.grading(outsider, excerpt)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(advice.grading(owner, excerpt).advice()).isEqualTo("Revisit the comparison criteria with the class.");
        assertThat(seen.getLast()).isEqualTo(new AiAdvice.Grading(5, "The argument compares two methods but skips the trade-offs."));
        assertThat(seen.toString()).doesNotContain("Raw learner essay", "Essay writer", started.attemptId().toString());
        assertThat(jdbc.sql("""
                select a.grading_status from attempts a join attempt_answers x on x.attempt_id = a.id
                where x.id = :id and x.earned_points is null
                """).param("id", answer).query(String.class).single()).isEqualTo("PENDING");

        assertThatThrownBy(() -> new AiAdvice(provider(seen, " "), reports, jdbc, limits)
                .analytics(owner, new AiAdvice.AnalyticsRequest(quiz.quizId(), null))).isInstanceOf(AiAdvice.ProviderFailure.class);
        assertThatThrownBy(() -> new AiAdvice(provider(seen, null), reports, jdbc, limits)
                .analytics(owner, new AiAdvice.AnalyticsRequest(quiz.quizId(), null))).isInstanceOf(AiAdvice.ProviderFailure.class);
    }

    // V2-023: lossless and lossy WebP decode to stored PNG; corrupt or non-raster files are rejected as input errors.
    @Test
    void webpUploadsAreDecodedValidatedAndServedAsPng() throws Exception {
        UUID owner = account("Teacher", UserRole.TEACHER);
        String ownerToken = "Bearer " + jwt.issue(owner, UserRole.TEACHER);
        for (String fixture : List.of(LOSSLESS_WEBP, LOSSY_WEBP)) {
            var uploaded = media.upload(owner, file("pixel.webp", "image/webp", Base64.getDecoder().decode(fixture)));
            assertThat(uploaded.contentType()).isEqualTo("image/png");
            var body = mvc.perform(get("/api/v1/media/" + uploaded.id()).header(HttpHeaders.AUTHORIZATION, ownerToken))
                    .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                    .andReturn().getResponse().getContentAsByteArray();
            var image = ImageIO.read(new ByteArrayInputStream(body));
            assertThat(image.getWidth()).isEqualTo(1);
            assertThat(image.getHeight()).isEqualTo(1);
        }
        byte[] valid = Base64.getDecoder().decode(LOSSY_WEBP);
        byte[] truncated = java.util.Arrays.copyOf(valid, valid.length - 8);
        byte[] scrambled = valid.clone();
        for (int i = 20; i < scrambled.length; i++) {
            scrambled[i] = (byte) 0xFF;
        }
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>".getBytes(StandardCharsets.UTF_8);
        for (byte[] invalid : List.of(truncated, scrambled, svg)) {
            assertThatThrownBy(() -> media.upload(owner, file("bad.webp", "image/webp", invalid))).isInstanceOf(BusinessRuleException.class);
        }
    }

    // V2-021: counts come from finalized attempts and the questions they were actually shown; multi-select
    // answers count each chosen option, blanks are separate, and in-progress attempts are excluded.
    @Test
    void optionDistributionCountsSelectionsOverFinalizedPresentedQuestions() {
        UUID owner = account("Teacher", UserRole.TEACHER);
        var multiple = new TypedQuestion(TypedQuestion.Type.MULTIPLE_CHOICE, "Pick primes", 1, null, null,
                List.of(new QuizDtos.OptionInput("Two", true), new QuizDtos.OptionInput("Three", true),
                        new QuizDtos.OptionInput("Four", false)), null, null, null, null, null, null, null, null, null);
        var quiz = publish(owner, multiple);
        answer(quiz.code(), "A", List.of("Two", "Three"), true);
        answer(quiz.code(), "B", List.of("Two"), true);
        answer(quiz.code(), null, null, true);
        answer(quiz.code(), "C", List.of("Four"), false);

        var rows = reports.optionDistribution(owner, quiz.quizId(),
                new QuizReportData.Filter(quiz.versionId(), QuizPolicy.Mode.ASSESSMENT, null, null, null, null));
        assertThat(rows).hasSize(2);
        var legacy = rows.getFirst();
        assertThat(legacy.presented()).isEqualTo(3);
        assertThat(legacy.blank()).isEqualTo(1);
        assertThat(legacy.options()).extracting(QuizReportData.OptionCount::text).containsExactly("A", "B", "C", "D");
        assertThat(legacy.options()).extracting(QuizReportData.OptionCount::selected).containsExactly(1L, 1L, 0L, 0L);
        var typed = rows.getLast();
        assertThat(typed.presented()).isEqualTo(3);
        assertThat(typed.blank()).isEqualTo(1);
        assertThat(typed.options()).extracting(QuizReportData.OptionCount::text).containsExactly("Two", "Three", "Four");
        assertThat(typed.options()).extracting(QuizReportData.OptionCount::selected).containsExactly(2L, 1L, 0L);
    }

    // V2-025 and V2-023: one invitation per active, unsuspended member of the host's own classroom while the
    // lobby is open; round media is served only to this session's participants while that round is open.
    @Test
    void liveInvitationsReachActiveMembersOnceAndRoundMediaFollowsTheOpenRound() throws Exception {
        UUID host = account("Host", UserRole.TEACHER);
        UUID stranger = account("Stranger", UserRole.TEACHER);
        var picture = media.upload(host, file("round.png", "image/png", png(3)));
        var unrelated = media.upload(host, file("other.png", "image/png", png(4)));
        var illustrated = new TypedQuestion(TypedQuestion.Type.SINGLE_CHOICE, "What is shown?", 1, null, null,
                OPTIONS, null, null, null, null, null, null, null, null, picture.id());
        var quiz = publish(host, illustrated);
        var session = live.create(host, new LiveSessions.Create(quiz.versionId(), 60, 10, true));
        var elsewhere = live.create(host, new LiveSessions.Create(quiz.versionId(), 60, 10, true));

        var room = rooms.create(host, new Classrooms.Input("Live room", null, Classrooms.Join.APPROVAL));
        var foreign = rooms.create(stranger, new Classrooms.Input("Foreign room", null, Classrooms.Join.APPROVAL));
        UUID first = member(host, room, true);
        UUID second = member(host, room, true);
        UUID pending = member(host, room, false);
        UUID suspended = member(host, room, true);
        jdbc.sql("update users set suspended = true where id = :id").param("id", suspended).update();
        var invite = new LiveSessions.Invite(room.id());
        assertThat(live.invite(host, session.id(), invite).invited()).isEqualTo(2);
        assertThat(live.invite(host, session.id(), invite).invited()).isZero();
        assertThatThrownBy(() -> live.invite(stranger, session.id(), invite)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> live.invite(host, session.id(), new LiveSessions.Invite(foreign.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        for (UUID invited : List.of(first, second)) {
            assertThat(inbox(invited)).singleElement().satisfies(entry -> {
                assertThat(entry.resourceId()).isEqualTo(session.id());
                assertThat(entry.joinCode()).isEqualTo(session.pin());
            });
        }
        assertThat(inbox(pending)).isEmpty();
        assertThat(inbox(suspended)).isEmpty();

        var player = live.join(session.pin(), new LiveSessions.Join("Player"), null);
        var outsider = live.join(elsewhere.pin(), new LiveSessions.Join("Outsider"), null);
        assertThatThrownBy(() -> live.media(session.id(), player.participantToken(), picture.id()))
                .isInstanceOf(ResourceNotFoundException.class);
        // Round one shows the classic question: the picture of a later round is not served early.
        var opening = live.command(host, session.id(), LiveSessions.Action.START, null, live.host(host, session.id()).sequence());
        assertThat(live.participant(session.id(), player.participantToken(), false).question().mediaId()).isNull();
        assertThatThrownBy(() -> live.media(session.id(), player.participantToken(), picture.id()))
                .isInstanceOf(ResourceNotFoundException.class);
        var closedOpening = live.command(host, session.id(), LiveSessions.Action.CLOSE, opening.roundId(), opening.sequence());
        var revealed = live.command(host, session.id(), LiveSessions.Action.REVEAL, opening.roundId(), closedOpening.sequence());
        var round = live.command(host, session.id(), LiveSessions.Action.NEXT, null, revealed.sequence());
        var visible = live.participant(session.id(), player.participantToken(), false);
        assertThat(visible.question().mediaId()).isEqualTo(picture.id());
        assertThat(visible.correctOptionIds()).isNull();
        assertThat(live.media(session.id(), player.participantToken(), picture.id()).type()).isEqualTo("image/png");
        assertThatThrownBy(() -> live.media(session.id(), player.participantToken(), unrelated.id()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> live.media(session.id(), outsider.participantToken(), picture.id()))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> live.invite(host, session.id(), invite)).isInstanceOf(ConflictException.class);
        assertThat(inbox(first)).singleElement().satisfies(entry -> assertThat(entry.joinCode()).isNull());

        live.command(host, session.id(), LiveSessions.Action.CLOSE, round.roundId(), round.sequence());
        assertThatThrownBy(() -> live.media(session.id(), player.participantToken(), picture.id()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void answer(String code, String legacy, List<String> typed, boolean submit) {
        var started = play.start(code, "Distribution");
        for (var question : started.questions()) {
            if (question.type() == null && legacy != null) {
                attempts.save(started.attemptId(), started.attemptId(), question.id(), choice(question, legacy));
            } else if (question.type() == TypedQuestion.Type.MULTIPLE_CHOICE && typed != null) {
                var ids = typed.stream().map(text -> choice(question, text)).toList();
                attempts.save(started.attemptId(), started.attemptId(), question.id(),
                        new TypedQuestion.Answer(TypedQuestion.Type.MULTIPLE_CHOICE, null, ids, null, null, null));
            }
        }
        if (submit) {
            attempts.submit(started.attemptId(), started.attemptId());
        }
    }

    private static UUID choice(com.quizapp.backend.dtos.attempt.AttemptDtos.Question question, String text) {
        return question.options().stream().filter(option -> option.text().equals(text)).findFirst().orElseThrow().id();
    }

    private List<Notifications.Entry> inbox(UUID user) {
        return notifications.list(user, 0, 20).page().getContent().stream()
                .filter(entry -> entry.type() == Notifications.Type.LIVE_INVITE).toList();
    }

    private UUID member(UUID owner, Classrooms.Room room, boolean approve) {
        UUID student = account("Member", UserRole.STUDENT);
        rooms.join(student, new Classrooms.Invitation(room.inviteCode()));
        if (approve) {
            rooms.membership(owner, room.id(), student, new Classrooms.Membership(Classrooms.MemberStatus.ACTIVE));
        }
        return student;
    }

    private static QuizPolicy.Visibility unlisted() {
        return QuizPolicy.Visibility.UNLISTED;
    }

    private record Published(UUID quizId, UUID versionId, String code) {}

    /** Publishes an unlisted quiz with one classic four-option question and, optionally, one typed question. */
    private Published publish(UUID owner, TypedQuestion extra) {
        var quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Finalization " + UUID.randomUUID(), null, "Finalization"));
        var settings = new QuizDtos.PatchDraft();
        settings.setRevision(0);
        settings.setVisibility(unlisted());
        int revision = quizzes.patch(owner, quiz.id(), settings).revision();
        revision = questions.create(owner, quiz.id(), new QuizDtos.QuestionInput("Classic", null, OPTIONS, revision)).revision();
        if (extra != null) {
            revision = questions.create(owner, quiz.id(), QuizDtos.QuestionInput.from(extra, revision)).revision();
        }
        var published = versions.publish(owner, quiz.id(), revision);
        return new Published(quiz.id(), published.versionId(), published.code());
    }

    private static QuizAiProvider provider(List<AiAdvice.Context> seen, String reply) {
        return new QuizAiProvider() {
            @Override public boolean configured() { return true; }
            @Override public List<TypedQuestion> suggest(AiAuthoring.Request request, String sourceText) { return List.of(); }
            @Override public boolean supportsAdvice() { return true; }
            @Override public String advise(AiAdvice.Context context) {
                seen.add(context);
                return reply;
            }
        };
    }

    private MockHttpServletRequestBuilder login(String email, String ip) {
        return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                });
    }

    private static MockHttpServletRequestBuilder accountStatus(UUID account, String status, String reason) {
        return patch("/api/v1/admin/users/" + account + "/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\",\"reason\":\"" + reason + "\"}");
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) {
        return new MockMultipartFile("file", name, type, bytes);
    }

    private static byte[] png(int size) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }

    private UUID account(String name, UserRole role) {
        UUID id = auth.register(new RegisterRequestDto(name, UUID.randomUUID() + "@example.test", PASSWORD)).id();
        if (role != UserRole.TEACHER) {
            jdbc.sql("update users set role = cast(:role as user_role) where id = :id").param("id", id).param("role", role.name()).update();
        }
        if (role == UserRole.STUDENT) {
            learners.create(id);
        }
        return id;
    }
}
