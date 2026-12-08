package com.quizapp.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScoreRulesTest {
    @Test
    void computesSeventyPercentForSevenCorrectOfTen() {
        var score = ScoreRules.calculate(7, 10, 0);
        assertThat(score.correct()).isEqualTo(7);
        assertThat(score.incorrect()).isEqualTo(3);
        assertThat(score.percent()).isEqualByComparingTo("70.00");
    }

    @Test
    void identifiesUnansweredSeparatelyFromIncorrect() {
        var score = ScoreRules.calculate(7, 10, 2);
        assertThat(score.incorrect()).isEqualTo(1);
        assertThat(score.unanswered()).isEqualTo(2);
    }

    @Test
    void roundsFractionsToTwoDecimalPlaces() {
        assertThat(ScoreRules.percent(2, 3)).isEqualByComparingTo("66.67");
    }

    @Test
    void returnsZeroForCompletelyUnansweredAttempt() {
        assertThat(ScoreRules.calculate(0, 4, 4).percent()).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsInconsistentSnapshotCounts() {
        assertThatThrownBy(() -> ScoreRules.calculate(3, 4, 2)).isInstanceOf(IllegalArgumentException.class);
    }
}
