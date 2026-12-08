package com.quizapp.backend.service;

import com.quizapp.backend.dtos.analytics.AnalyticsDtos;

import java.util.List;
import java.util.UUID;

public interface AnalyticsService {
    AnalyticsDtos.Results results(UUID teacher, UUID quiz, UUID version, int page, int size, String sort);
    AnalyticsDtos.Stats stats(UUID teacher, UUID quiz, UUID version);
    String csv(UUID teacher, UUID quiz, UUID version);
    List<AnalyticsDtos.LeaderboardEntry> leaderboard(String code);
}
