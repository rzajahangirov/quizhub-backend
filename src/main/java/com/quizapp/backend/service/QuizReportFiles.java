package com.quizapp.backend.service;

import com.quizapp.backend.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QuizReportFiles {
    private final QuizReportData data;

    public byte[] spreadsheet(UUID owner, UUID quiz, QuizReportData.Filter filter) throws IOException {
        var rows = data.rows(owner, quiz, filter);
        if (rows.size() > 5000) {
            throw new BusinessRuleException("Spreadsheet export is limited to 5,000 results; narrow the date range");
        }
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Results");
            var header = sheet.createRow(0);
            List<String> labels = List.of("Attempt ID", "Participant", "Status", "Mode", "Earned points", "Max points",
                    "Percent", "Duration seconds", "Started UTC", "Finished UTC");
            for (int col = 0; col < labels.size(); col++) {
                header.createCell(col, CellType.STRING).setCellValue(labels.get(col));
                sheet.setColumnWidth(col, col == 0 ? 10_000 : col >= 8 ? 8000 : 4500);
            }
            sheet.createFreezePane(0, 1);
            int index = 1;
            for (var result : rows) {
                var row = sheet.createRow(index++);
                row.createCell(0, CellType.STRING).setCellValue(result.id().toString());
                row.createCell(1, CellType.STRING).setCellValue(result.alias());
                row.createCell(2, CellType.STRING).setCellValue(result.status());
                row.createCell(3, CellType.STRING).setCellValue(result.mode());
                row.createCell(4).setCellValue(result.points().doubleValue());
                row.createCell(5).setCellValue(result.maxPoints());
                row.createCell(6).setCellValue(result.percent().doubleValue());
                if (result.duration() != null) {
                    row.createCell(7).setCellValue(result.duration());
                }
                row.createCell(8, CellType.STRING).setCellValue(result.started().toString());
                row.createCell(9, CellType.STRING).setCellValue(result.completed().toString());
            }
            book.write(bytes);
            return bytes.toByteArray();
        }
    }

    public byte[] pdf(UUID owner, UUID quiz, QuizReportData.Filter filter) throws IOException {
        var summary = data.summary(owner, quiz, filter);
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            var page = new PDPage();
            document.addPage(page);
            try (var text = new PDPageContentStream(document, page)) {
                text.beginText();
                text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 18);
                text.setLeading(23);
                text.newLineAtOffset(50, 725);
                text.showText("QuizHub Results Summary");
                text.newLine();
                text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                for (String line : List.of("Quiz: " + quiz, "Version: " + summary.versionId(),
                        "Started: " + summary.started(), "Finalized: " + summary.completed(), "Pending: " + summary.pending(),
                        "Student accounts: " + summary.learners(), "Guest attempts: " + summary.guests(),
                        "Average score: " + percent(summary.averagePercent()), "Best score: " + percent(summary.bestPercent()),
                        "Median score: " + percent(summary.medianPercent()), "Passed / eligible: " + summary.passes() + " / " + summary.passEligible(),
                        "Correct / partial / blank: " + summary.correct() + " / " + summary.partial() + " / " + summary.blank())) {
                    text.showText(line);
                    text.newLine();
                }
                text.endText();
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static String percent(BigDecimal value) {
        return value == null ? "Unavailable" : value.toPlainString() + "%";
    }
}
