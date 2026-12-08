package com.quizapp.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CsvResultsTest {
    @Test
    void neutralizesSpreadsheetFormulasIncludingLeadingWhitespace() {
        for (String value : new String[]{"=1+1", "+cmd", "-2", "@SUM(1)", "  =2", "\ttext"}) {
            assertThat(CsvResults.cell(value)).startsWith("\"'");
        }
    }

    @Test
    void escapesQuotesAndKeepsCommasWithinOneField() {
        assertThat(CsvResults.cell("A, \"B\"")).isEqualTo("\"A, \"\"B\"\"\"");
    }
}
