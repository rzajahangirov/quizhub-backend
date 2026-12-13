package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuizReportData;
import com.quizapp.backend.service.QuizReportFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/quizzes/{id}")
@RequiredArgsConstructor
public class QuizReportController {
    private final QuizReportData data;
    private final QuizReportFiles files;

    @GetMapping("/insights")
    public ResponseDto<QuizReportData.Summary> insights(Principal teacher, @PathVariable UUID id, @ModelAttribute QuizReportData.Filter filter) {
        return ApiResponse.success(data.summary(UUID.fromString(teacher.getName()), id, filter));
    }

    @GetMapping("/option-distribution")
    public ResponseDto<java.util.List<QuizReportData.OptionDistribution>> options(Principal teacher, @PathVariable UUID id,
            @ModelAttribute QuizReportData.Filter filter) {
        return ApiResponse.success(data.optionDistribution(UUID.fromString(teacher.getName()), id, filter));
    }

    @GetMapping("/results.xlsx")
    public ResponseEntity<byte[]> xlsx(Principal teacher, @PathVariable UUID id, @ModelAttribute QuizReportData.Filter filter) throws IOException {
        return attachment(id, "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                files.spreadsheet(UUID.fromString(teacher.getName()), id, filter));
    }

    @GetMapping("/results.pdf")
    public ResponseEntity<byte[]> pdf(Principal teacher, @PathVariable UUID id, @ModelAttribute QuizReportData.Filter filter) throws IOException {
        return attachment(id, "pdf", "application/pdf", files.pdf(UUID.fromString(teacher.getName()), id, filter));
    }

    private static ResponseEntity<byte[]> attachment(UUID id, String extension, String type, byte[] content) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=quiz-" + id + "-results." + extension).body(content);
    }
}
