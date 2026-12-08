package com.quizapp.backend.service;

import com.quizapp.backend.dtos.analytics.AnalyticsDtos;

import java.util.List;

public final class CsvResults {
    private CsvResults() {
    }

    public static String render(List<AnalyticsDtos.ResultRow> rows) {
        var csv = new StringBuilder("attemptId,playerName,status,score,totalQuestions,percent,durationSec,startedAt,finishedAt\r\n");
        for (var row : rows) {
            csv.append(row.attemptId()).append(',').append(cell(row.playerName())).append(',')
                    .append(row.status()).append(',').append(row.score()).append(',')
                    .append(row.totalQuestions()).append(',').append(ScoreRules.percent(row.score(), row.totalQuestions()))
                    .append(',').append(row.durationSec()).append(',').append(row.startedAt()).append(',')
                    .append(row.finishedAt()).append("\r\n");
        }
        return csv.toString();
    }

    static String cell(String value) {
        String leading = value.stripLeading();
        if (!value.isEmpty() && ("\t\r\n".indexOf(value.charAt(0)) >= 0
                || (!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0))) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
