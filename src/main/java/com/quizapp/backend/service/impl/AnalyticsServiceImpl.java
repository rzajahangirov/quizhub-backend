package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.analytics.AnalyticsDtos;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.AnalyticsRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import com.quizapp.backend.service.AnalyticsService;
import com.quizapp.backend.service.CsvResults;
import com.quizapp.backend.service.QuizCodes;
import com.quizapp.backend.service.QuizDraftAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AnalyticsServiceImpl implements AnalyticsService {
    private static final List<AttemptStatus> COMPLETED = List.of(AttemptStatus.SUBMITTED, AttemptStatus.TIMED_OUT);
    private static final Sort SCORE_ORDER = Sort.by(Sort.Order.desc("score"), Sort.Order.asc("finishedAt"), Sort.Order.asc("id"));

    private final QuizDraftAccess access;
    private final QuizVersionRepository versions;
    private final AttemptRepository attempts;
    private final AnalyticsRepository analytics;

    @Override
    public AnalyticsDtos.Results results(UUID teacher, UUID quiz, UUID version, int page, int size, String sort) {
        UUID selected = selectVersion(teacher, quiz, version);
        var pageable = PageRequest.of(page, size, order(sort));
        Page<AnalyticsDtos.ResultRow> result = selected == null ? Page.empty(pageable)
                : attempts.findByQuizVersionIdAndStatusIn(selected, COMPLETED, pageable).map(AnalyticsServiceImpl::row);
        var payload = PaginationPayload.<AnalyticsDtos.ResultRow>builder().content(result.getContent())
                .pageNumber(result.getNumber()).pageSize(result.getSize()).totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages()).last(result.isLast()).build();
        return new AnalyticsDtos.Results(selected, payload, summary(totals(selected)));
    }

    @Override
    public AnalyticsDtos.Stats stats(UUID teacher, UUID quiz, UUID version) {
        UUID selected = selectVersion(teacher, quiz, version);
        var totals = totals(selected);
        var buckets = new AnalyticsDtos.Distribution(totals.below50(), totals.middle(), totals.atLeast80());
        return new AnalyticsDtos.Stats(selected, summary(totals), buckets,
                selected == null ? List.of() : analytics.hardest(selected));
    }

    @Override
    public String csv(UUID teacher, UUID quiz, UUID version) {
        UUID selected = selectVersion(teacher, quiz, version);
        var rows = selected == null ? List.<AnalyticsDtos.ResultRow>of()
                : attempts.findByQuizVersionIdAndStatusIn(selected, COMPLETED, SCORE_ORDER)
                    .stream().map(AnalyticsServiceImpl::row).toList();
        return CsvResults.render(rows);
    }

    @Override
    public List<AnalyticsDtos.LeaderboardEntry> leaderboard(String code) {
        var version = versions.findByQuizCodeAndQuizStatusAndStatus(
                        QuizCodes.normalize(code), QuizStatus.PUBLISHED, VersionStatus.PUBLISHED)
                .filter(item -> item.isShowLeaderboard())
                .orElseThrow(() -> new ResourceNotFoundException("Leaderboard not found"));
        var top = attempts.findByQuizVersionIdAndStatusIn(version.getId(), COMPLETED,
                PageRequest.of(0, 10, SCORE_ORDER)).getContent();
        var entries = new ArrayList<AnalyticsDtos.LeaderboardEntry>(top.size());
        for (Attempt row : top) {
            entries.add(new AnalyticsDtos.LeaderboardEntry(entries.size() + 1, row.getPlayerName(),
                    row.getScore(), row.getTotalQuestions(), row.getFinishedAt()));
        }
        return entries;
    }

    private UUID selectVersion(UUID teacher, UUID quiz, UUID requested) {
        access.owned(teacher, quiz);
        if (requested == null) {
            return versions.findByQuizIdAndStatus(quiz, VersionStatus.PUBLISHED).map(v -> v.getId()).orElse(null);
        }
        return versions.findByIdAndQuizId(requested, quiz).map(v -> v.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Quiz version not found"));
    }

    private AnalyticsRepository.Totals totals(UUID version) {
        return version == null ? new AnalyticsRepository.Totals(0, null, null, 0, 0, 0)
                : analytics.totals(version);
    }

    private static AnalyticsDtos.Summary summary(AnalyticsRepository.Totals totals) {
        var average = totals.average() == null ? null : totals.average().setScale(1, RoundingMode.HALF_UP);
        return new AnalyticsDtos.Summary(totals.count(), totals.best(), average);
    }

    private static AnalyticsDtos.ResultRow row(Attempt attempt) {
        return new AnalyticsDtos.ResultRow(attempt.getId(), attempt.getPlayerName(), attempt.getStatus(),
                attempt.getScore(), attempt.getTotalQuestions(), attempt.getDurationSec(),
                attempt.getStartedAt(), attempt.getFinishedAt());
    }

    private static Sort order(String sort) {
        return switch (sort) {
            case "score" -> SCORE_ORDER;
            case "finishedAt" -> Sort.by(Sort.Order.desc("finishedAt"), Sort.Order.asc("id"));
            case "durationSec" -> Sort.by(Sort.Order.asc("durationSec"), Sort.Order.asc("finishedAt"), Sort.Order.asc("id"));
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported result sort");
        };
    }
}
