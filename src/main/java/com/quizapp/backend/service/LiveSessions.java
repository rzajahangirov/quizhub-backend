package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.security.OpaqueTokens;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.security.SecureRandom;
import java.util.stream.IntStream;

@Service
@Transactional(noRollbackFor = ConflictException.class)
@RequiredArgsConstructor
public class LiveSessions {
    private static final String SESSION_SQL = "select l.*, v.title from live_sessions l join quiz_versions v on v.id = l.quiz_version_id";
    private final JdbcClient jdbc;
    private final QuizViews quizzes;
    private final LearnerRepository learners;
    private final ObjectMapper json;
    private final OpaqueTokens tokens;
    private final Clock clock;
    private final Notifications notifications;
    private final Classrooms classrooms;
    private final SecureRandom random = new SecureRandom();

    public enum State { LOBBY, QUESTION_OPEN, QUESTION_CLOSED, ROUND_REVEALED, FINISHED, CANCELLED }
    public enum Action { START, CLOSE, REVEAL, NEXT, FINISH, CANCEL }
    public record Create(@NotNull UUID quizVersionId, @Min(5) @Max(120) Integer roundTimeSec,
                         @Min(1) @Max(100) Integer maxParticipants, Boolean reviewEnabled) {}
    public record Join(@NotBlank @Size(min = 2, max = 100) String displayName) {}
    public record Command(@NotNull @Min(0) Long sequence) {}
    public record Invite(@NotNull UUID classroomId) {}
    public record Invited(int invited) {}
    public record Preview(String title, State state) {}
    public record Joined(UUID sessionId, UUID participantId, String participantToken) {}
    public record Person(UUID id, String displayName) {}
    public record Standing(String displayName, long points, long correct) {}
    public record Snapshot(UUID id, String pin, String title, State state, long sequence, Instant serverTime, Instant deadline,
                           UUID roundId, AttemptDtos.Question question, long participantCount, Boolean answered, Long answerCount,
                           List<Person> roster, List<Standing> podium, boolean lastRound, List<UUID> correctOptionIds,
                           Boolean ownCorrect, Long ownPoints) {}
    private record Session(UUID id, String pin, UUID owner, UUID version, String title, State state, long sequence, int round,
                           int seconds, int limit, boolean review, Instant updated) {}
    private record Round(UUID id, UUID questionId, Instant deadline) {}

    @Transactional(readOnly = true)
    public PaginationPayload<Snapshot> list(UUID host, int page, int size) {
        long total = jdbc.sql("select count(*) from live_sessions where owner_id = :host").param("host", host).query(Long.class).single();
        var rows = jdbc.sql(SESSION_SQL + " where l.owner_id = :host order by l.created_at desc, l.id limit :size offset :offset")
                .param("host", host).param("size", size).param("offset", (long) page * size).query(this::session).list();
        return CatalogReader.pagination(rows.stream().map(session -> new Snapshot(session.id(), session.pin(), session.title(),
                session.state(), session.sequence(), clock.instant(), null, null, null, 0, null, null,
                null, null, false, null, null, null)).toList(), page, size, total);
    }

    public Snapshot create(UUID host, Create input) {
        boolean owned = jdbc.sql("""
                select exists(select from quiz_versions v join quizzes q on q.id = v.quiz_id
                where v.id = :version and q.owner_id = :host and v.status in ('PUBLISHED','SUPERSEDED')
                and (v.product_settings->>'poolSize') is null)
                """).param("version", input.quizVersionId()).param("host", host).query(Boolean.class).single();
        if (!owned) {
            throw missing();
        }
        var questions = quizzes.questions(input.quizVersionId());
        if (questions.isEmpty() || questions.stream().anyMatch(q -> q.typed() != null
                && (q.typed().type() == TypedQuestion.Type.ESSAY || q.typed().type() == TypedQuestion.Type.MATCHING))) {
            throw new BusinessRuleException("Live quizzes require auto-graded non-matching questions");
        }
        UUID id = UUID.randomUUID();
        OffsetDateTime now = now();
        for (int i = 0; i < 8; i++) {
            String pin = Integer.toString(1_000_000 + random.nextInt(9_000_000));
            int inserted = jdbc.sql("""
                    insert into live_sessions (id, pin, owner_id, quiz_version_id, round_time_sec, max_participants,
                        review_enabled, created_at, updated_at)
                    values (:id, :pin, :owner, :version, :time, :limit, :review, :now, :now) on conflict (pin) do nothing
                    """).param("id", id).param("pin", pin).param("owner", host).param("version", input.quizVersionId())
                    .param("time", input.roundTimeSec() == null ? 30 : input.roundTimeSec())
                    .param("limit", input.maxParticipants() == null ? 100 : input.maxParticipants())
                    .param("review", Boolean.TRUE.equals(input.reviewEnabled())).param("now", now).update();
            if (inserted != 0) {
                return host(host, id);
            }
        }
        throw new ConflictException("Could not allocate a live PIN");
    }

    public Preview preview(String pin) {
        Session session = settle(byPin(pin));
        if (terminal(session.state())) {
            throw missing();
        }
        return new Preview(session.title(), session.state());
    }

    public Joined join(String pin, Join input, UUID student) {
        var session = settle(byPin(pin));
        require(session, State.LOBBY);
        String displayName = student == null ? input.displayName().strip() : learners.profile(student, false).alias();
        if (displayName.length() < 2) {
            throw new BusinessRuleException("Participant name is required");
        }
        if (student != null && jdbc.sql("""
                select exists(select from live_participants where session_id = :session and student_id = :student)
                """).param("session", session.id()).param("student", student).query(Boolean.class).single()) {
            throw new ConflictException("This student already has a live participant credential");
        }
        if (count(session.id()) >= session.limit()) {
            throw new ConflictException("The live lobby is full");
        }
        UUID id = UUID.randomUUID();
        String token = tokens.generate();
        jdbc.sql("""
                insert into live_participants (id, session_id, display_name, token_hash, student_id, joined_at)
                values (:id, :session, :name, :hash, :student, :now)
                """).param("id", id).param("session", session.id()).param("name", displayName).param("hash", tokens.hash(token))
                .param("student", student, java.sql.Types.OTHER).param("now", now()).update();
        bump(session, State.LOBBY, 0);
        return new Joined(session.id(), id, token);
    }

    public Snapshot host(UUID host, UUID id) {
        return snapshot(settle(hostSession(host, id)), true, null);
    }

    public Snapshot participant(UUID id, String token, boolean result) {
        UUID participant = identity(id, token);
        var session = settle(load(id));
        if (result && session.state() != State.FINISHED) {
            throw new ConflictException("The live session has no official result");
        }
        return snapshot(session, false, participant);
    }

    public Invited invite(UUID host, UUID id, Invite input) {
        var session = settle(hostSession(host, id));
        if (session.state() != State.LOBBY) throw new ConflictException("Live invitations require an open lobby");
        Classrooms.requireActive(classrooms.owned(host, input.classroomId(), true));
        return new Invited(notifications.inviteLive(id, input.classroomId()));
    }

    public MediaAssets.Content media(UUID id, String token, UUID asset) {
        identity(id, token);
        var session = settle(load(id));
        if (session.state() != State.QUESTION_OPEN) throw missing();
        return jdbc.sql("""
                select m.content_type, m.content from questions q join media_assets m on m.id = q.media_id
                where q.quiz_version_id = :version and q.id = :question and m.id = :asset
                """).param("version", session.version()).param("question", round(session).questionId()).param("asset", asset)
                .query((rs, index) -> new MediaAssets.Content(rs.getString(1), rs.getBytes(2))).optional().orElseThrow(LiveSessions::missing);
    }

    public Snapshot command(UUID host, UUID id, Action action, UUID roundId, long sequence) {
        var session = settle(hostSession(host, id));
        if (session.sequence() != sequence) {
            throw new ConflictException("The live sequence has changed");
        }
        switch (action) {
            case START -> {
                require(session, State.LOBBY);
                if (count(id) == 0) {
                    throw new ConflictException("At least one participant is required");
                }
                open(session);
            }
            case CLOSE -> {
                require(session, State.QUESTION_OPEN);
                requireRound(session, roundId);
                bump(session, State.QUESTION_CLOSED, session.round());
            }
            case REVEAL -> {
                require(session, State.QUESTION_CLOSED);
                requireRound(session, roundId);
                bump(session, State.ROUND_REVEALED, session.round());
            }
            case NEXT -> {
                require(session, State.ROUND_REVEALED);
                open(session);
            }
            case FINISH -> {
                require(session, State.ROUND_REVEALED);
                if (session.round() < quizzes.questions(session.version()).size()) {
                    throw new ConflictException("The last round must be revealed before finishing");
                }
                bump(session, State.FINISHED, session.round());
            }
            case CANCEL -> {
                if (terminal(session.state())) {
                    throw new ConflictException("The live session is closed");
                }
                bump(session, State.CANCELLED, session.round());
            }
        }
        return snapshot(load(id), true, null);
    }

    public void remove(UUID host, UUID id, UUID participant) {
        var session = settle(hostSession(host, id));
        require(session, State.LOBBY);
        int deleted = jdbc.sql("delete from live_participants where session_id = :id and id = :participant")
                .param("id", id).param("participant", participant).update();
        if (deleted == 0) {
            throw new ResourceNotFoundException("Live participant not found");
        }
        bump(session, State.LOBBY, 0);
    }

    public void answer(UUID id, UUID roundId, String token, TypedQuestion.Answer input) {
        UUID participant = identity(id, token);
        var session = settle(load(id));
        var round = requireRound(session, roundId);
        var content = content(session, round);
        var typed = content.typed();
        var clean = typed == null ? legacyAnswer(content, input) : TypedScoring.validateAnswer(typed, content.answerScope(), input);
        var prior = jdbc.sql("select answer from live_answers where round_id = :round and participant_id = :participant")
                .param("round", roundId).param("participant", participant)
                .query((rs, row) -> json.readValue(rs.getString("answer"), TypedQuestion.Answer.class)).optional();
        if (prior.isPresent()) {
            if (!same(prior.get(), clean)) {
                throw new ConflictException("The accepted answer cannot be changed");
            }
            return;
        }
        require(session, State.QUESTION_OPEN);
        var now = now();
        if (!now.toInstant().isBefore(round.deadline())) {
            bump(session, State.QUESTION_CLOSED, session.round());
            throw new ConflictException("The round deadline has passed");
        }
        boolean correct = typed == null ? content.options().stream().anyMatch(option -> option.correct() && option.id().equals(clean.optionId()))
                : TypedScoring.correct(typed, content.answerScope(), clean);
        int points = correct ? typed == null ? 1 : typed.points() : 0;
        jdbc.sql("""
                insert into live_answers (session_id, round_id, participant_id, answer, points, correct, accepted_at)
                values (:session, :round, :participant, cast(:answer as jsonb), :points, :correct, :time)
                """).param("session", id).param("round", roundId).param("participant", participant)
                .param("answer", json.writeValueAsString(clean)).param("points", points).param("correct", correct)
                .param("time", now).update();
        bump(session, session.state(), session.round());
    }

    private Snapshot snapshot(Session session, boolean host, UUID participant) {
        boolean show = session.state() == State.ROUND_REVEALED || session.state() == State.FINISHED;
        var round = session.round() == 0 ? null : round(session);
        List<QuizDtos.QuestionView> all = round == null ? List.of() : quizzes.questions(session.version());
        var current = round == null ? null : all.get(session.round() - 1);
        var roster = host ? jdbc.sql("select id, display_name from live_participants where session_id = :id order by joined_at, id")
                .param("id", session.id()).query((rs, i) -> new Person(rs.getObject(1, UUID.class), rs.getString(2))).list() : null;
        Long answered = round == null ? null : jdbc.sql("select count(*) from live_answers where round_id = :round")
                .param("round", round.id()).query(Long.class).single();
        var own = participant == null || round == null ? null : jdbc.sql("""
                select coalesce(sum(points),0) points, count(*) filter(where round_id = :round) answered,
                    bool_or(correct) filter(where round_id = :round) correct
                from live_answers where session_id = :id and participant_id = :participant
                """).param("id", session.id()).param("round", round.id()).param("participant", participant)
                .query((rs, row) -> new Own(rs.getLong("points"), rs.getLong("answered") > 0, rs.getObject("correct", Boolean.class))).single();
        var podium = show ? jdbc.sql("""
                select p.display_name, coalesce(sum(a.points),0) points, count(*) filter(where a.correct) correct
                from live_participants p left join live_answers a on a.session_id = p.session_id and a.participant_id = p.id
                where p.session_id = :id group by p.id order by points desc, correct desc, p.joined_at asc, p.id asc limit 10
                """).param("id", session.id()).query((rs, row) -> new Standing(rs.getString(1), rs.getLong(2), rs.getLong(3))).list() : null;
        return new Snapshot(session.id(), session.pin(), session.title(), session.state(), session.sequence(), clock.instant(),
                session.state() == State.QUESTION_OPEN ? round.deadline() : null, round == null ? null : round.id(),
                current == null || terminal(session.state()) ? null : playerQuestion(current), count(session.id()),
                own == null ? null : own.answered(), host ? answered : null, roster, podium,
                current != null && session.round() == all.size(), show && session.review() ? correctOptions(current) : null,
                show && session.review() && own != null ? own.correct() : null, show && own != null ? own.points() : null);
    }

    private record Own(long points, boolean answered, Boolean correct) {}

    private static AttemptDtos.Question playerQuestion(QuizDtos.QuestionView q) {
        var typed = q.typed();
        var options = typed == null ? q.options().stream().map(o -> new AttemptDtos.Choice(o.id(), o.text())).toList()
                : typed.options() == null ? List.<AttemptDtos.Choice>of() : typedOptions(q);
        return new AttemptDtos.Question(q.id(), q.text(), q.position(), options, null, typed == null ? null : typed.type(),
                typed == null ? 1 : typed.points(), typed == null ? null : typed.unit(), null, false, null, null, typed == null ? null : typed.mediaId(), null);
    }

    private static List<AttemptDtos.Choice> typedOptions(QuizDtos.QuestionView content) {
        var q = content.typed();
        var ids = TypedScoring.optionIds(q, content.answerScope());
        return IntStream.range(0, ids.size()).mapToObj(i -> new AttemptDtos.Choice(ids.get(i), q.options().get(i).text())).toList();
    }

    private static List<UUID> correctOptions(QuizDtos.QuestionView content) {
        if (content.typed() == null) {
            return content.options().stream().filter(QuizDtos.OptionView::correct).map(QuizDtos.OptionView::id).toList();
        }
        return content.typed().options() == null ? null : TypedScoring.correctIds(content.typed(), content.answerScope());
    }

    private static TypedQuestion.Answer legacyAnswer(QuizDtos.QuestionView q, TypedQuestion.Answer input) {
        if (input.optionId() == null || input.type() != null && input.type() != TypedQuestion.Type.SINGLE_CHOICE
                || input.optionIds() != null || input.text() != null || input.value() != null || input.pairs() != null
                || q.options().stream().noneMatch(option -> option.id().equals(input.optionId()))) {
            throw new BusinessRuleException("Option does not belong to the live question");
        }
        return new TypedQuestion.Answer(TypedQuestion.Type.SINGLE_CHOICE, input.optionId(), null, null, null, null);
    }

    private static boolean same(TypedQuestion.Answer prior, TypedQuestion.Answer incoming) {
        return prior.type() == TypedQuestion.Type.NUMERIC && incoming.type() == prior.type()
                ? prior.value().compareTo(incoming.value()) == 0 : prior.equals(incoming);
    }

    private QuizDtos.QuestionView content(Session session, Round round) {
        return quizzes.questions(session.version()).stream().filter(q -> q.id().equals(round.questionId())).findFirst().orElseThrow(LiveSessions::missing);
    }

    private void open(Session session) {
        var all = quizzes.questions(session.version());
        if (session.round() >= all.size()) {
            throw new ConflictException("There is no next round");
        }
        OffsetDateTime now = now();
        jdbc.sql("""
                insert into live_rounds (id, session_id, question_id, round_number, opened_at, deadline)
                values (:id, :session, :question, :number, :now, :deadline)
                """).param("id", UUID.randomUUID()).param("session", session.id()).param("question", all.get(session.round()).id())
                .param("number", session.round() + 1).param("now", now).param("deadline", now.plusSeconds(session.seconds())).update();
        bump(session, State.QUESTION_OPEN, session.round() + 1);
    }

    private Round requireRound(Session session, UUID id) {
        if (session.round() == 0) {
            throw new ConflictException("No live round has opened");
        }
        Round round = round(session);
        if (!round.id().equals(id)) {
            throw new ConflictException("The live round has changed");
        }
        return round;
    }

    private Round round(Session session) {
        return jdbc.sql("select id, question_id, deadline from live_rounds where session_id = :id and round_number = :number")
                .param("id", session.id()).param("number", session.round()).query((rs, i) ->
                        new Round(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), instant(rs, "deadline"))).single();
    }

    private Session settle(Session session) {
        Instant now = clock.instant();
        if (!terminal(session.state()) && !now.isBefore(session.updated().plusSeconds(7200))) {
            bump(session, State.CANCELLED, session.round());
        } else if (session.state() == State.QUESTION_OPEN && !now.isBefore(round(session).deadline())) {
            bump(session, State.QUESTION_CLOSED, session.round());
        } else {
            return session;
        }
        return load(session.id());
    }

    private void bump(Session s, State state, int round) {
        jdbc.sql("update live_sessions set state = :state, round_index = :round, sequence = sequence + 1, updated_at = :now where id = :id")
                .param("id", s.id()).param("state", state.name()).param("round", round).param("now", now()).update();
    }

    private long count(UUID id) {
        return jdbc.sql("select count(*) from live_participants where session_id = :id").param("id", id).query(Long.class).single();
    }

    private UUID identity(UUID id, String token) {
        if (!tokens.hasValidFormat(token)) {
            throw new InvalidCredentialsException("Live participant credential required");
        }
        return jdbc.sql("""
                select p.id from live_participants p where p.session_id = :id and p.token_hash = :hash
                and (p.student_id is null or exists (select from users u where u.id = p.student_id and not u.suspended))
                """)
                .param("id", id).param("hash", tokens.hash(token)).query(UUID.class).optional()
                .orElseThrow(() -> new InvalidCredentialsException("Invalid live participant credential"));
    }

    private Session hostSession(UUID host, UUID id) {
        return jdbc.sql(SESSION_SQL + " where l.id = :id and l.owner_id = :owner for update of l")
                .param("id", id).param("owner", host).query(this::session).optional().orElseThrow(LiveSessions::missing);
    }

    private Session byPin(String pin) {
        return jdbc.sql(SESSION_SQL + " where l.pin = :pin for update of l")
                .param("pin", pin).query(this::session).optional().orElseThrow(LiveSessions::missing);
    }

    private Session load(UUID id) {
        return jdbc.sql(SESSION_SQL + " where l.id = :id for update of l")
                .param("id", id).query(this::session).optional().orElseThrow(LiveSessions::missing);
    }

    private Session session(ResultSet rs, int row) throws SQLException {
        return new Session(rs.getObject("id", UUID.class), rs.getString("pin"), rs.getObject("owner_id", UUID.class),
                rs.getObject("quiz_version_id", UUID.class), rs.getString("title"), State.valueOf(rs.getString("state")),
                rs.getLong("sequence"), rs.getInt("round_index"), rs.getInt("round_time_sec"), rs.getInt("max_participants"),
                rs.getBoolean("review_enabled"), instant(rs, "updated_at"));
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String key) throws SQLException {
        return rs.getObject(key, OffsetDateTime.class).toInstant();
    }

    private static boolean terminal(State state) {
        return state == State.CANCELLED || state == State.FINISHED;
    }

    private static void require(Session session, State expected) {
        if (session.state() != expected) {
            throw new ConflictException("The live session is in a different state");
        }
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Live session or eligible quiz version not found");
    }
}
