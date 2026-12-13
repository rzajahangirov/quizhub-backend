package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.ClassAssignments;
import com.quizapp.backend.service.Classrooms;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ClassroomController {
    private final Classrooms rooms;
    private final ClassAssignments assignments;
    private final com.quizapp.backend.service.QuizReportFiles reportFiles;

    @GetMapping("/classrooms")
    public ResponseDto<?> rooms(Authentication actor, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(rooms.list(id(actor), teacher(actor), page, size));
    }

    @PostMapping("/classrooms")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<?> create(Authentication actor, @Valid @RequestBody Classrooms.Input input) {
        return ApiResponse.success(rooms.create(id(actor), input));
    }

    @PostMapping("/classrooms/join")
    public ResponseDto<?> join(Authentication actor, @Valid @RequestBody Classrooms.Invitation input) {
        return ApiResponse.success(rooms.join(id(actor), input));
    }

    @GetMapping("/classrooms/{id}")
    public ResponseDto<?> room(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(rooms.get(id(actor), teacher(actor), id));
    }

    @PatchMapping("/classrooms/{id}")
    public ResponseDto<?> editRoom(Authentication actor, @PathVariable UUID id, @Valid @RequestBody Classrooms.Input input) {
        return ApiResponse.success(rooms.update(id(actor), id, input));
    }

    @PostMapping("/classrooms/{id}/invite-code/rotate")
    public ResponseDto<?> rotate(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(rooms.rotate(id(actor), id));
    }

    @PostMapping("/classrooms/{id}/archive")
    public ResponseDto<?> archiveRoom(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(rooms.archive(id(actor), id));
    }

    @PostMapping("/classrooms/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(Authentication actor, @PathVariable UUID id) {
        rooms.leave(id(actor), id);
    }

    @GetMapping("/classrooms/{id}/members")
    public ResponseDto<?> members(Authentication actor, @PathVariable UUID id, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(rooms.members(id(actor), id, page, size));
    }

    @PatchMapping("/classrooms/{id}/members/{memberId}")
    public ResponseDto<?> membership(Authentication actor, @PathVariable UUID id, @PathVariable UUID memberId,
            @Valid @RequestBody Classrooms.Membership input) {
        rooms.membership(id(actor), id, memberId, input);
        return ApiResponse.success(null);
    }

    @GetMapping("/classrooms/{id}/assignments")
    public ResponseDto<?> assignments(Authentication actor, @PathVariable UUID id, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(assignments.list(id(actor), teacher(actor), id, page, size));
    }

    @PostMapping("/classrooms/{id}/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<?> createAssignment(Authentication actor, @PathVariable UUID id, @Valid @RequestBody ClassAssignments.Input input) {
        return ApiResponse.success(assignments.create(id(actor), id, input));
    }

    @GetMapping("/assignments/{id}")
    public ResponseDto<?> assignment(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(assignments.get(id(actor), teacher(actor), id));
    }

    @PatchMapping("/assignments/{id}")
    public ResponseDto<?> editAssignment(Authentication actor, @PathVariable UUID id, @Valid @RequestBody ClassAssignments.Input input) {
        return ApiResponse.success(assignments.update(id(actor), id, input));
    }

    @PostMapping("/assignments/{id}/publish")
    public ResponseDto<?> publish(Authentication actor, @PathVariable UUID id) {
        return state(actor, id, ClassAssignments.Status.PUBLISHED);
    }

    @PostMapping("/assignments/{id}/close")
    public ResponseDto<?> close(Authentication actor, @PathVariable UUID id) {
        return state(actor, id, ClassAssignments.Status.CLOSED);
    }

    @PostMapping("/assignments/{id}/archive")
    public ResponseDto<?> archiveAssignment(Authentication actor, @PathVariable UUID id) {
        return state(actor, id, ClassAssignments.Status.ARCHIVED);
    }

    @PostMapping("/assignments/{id}/start")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<?> start(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(assignments.start(id(actor), id));
    }

    @GetMapping("/assignments/{id}/my-result")
    public ResponseDto<?> grade(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(assignments.grade(id(actor), id));
    }

    @GetMapping("/assignments/{id}/my-result/details")
    public ResponseDto<ClassAssignments.GradeDetail> myGradeDetails(Authentication actor, @PathVariable UUID id) {
        return ApiResponse.success(assignments.gradeDetails(id(actor), false, id, id(actor)));
    }

    @GetMapping("/assignments/{id}/grades/{studentId}")
    public ResponseDto<ClassAssignments.GradeDetail> gradeDetails(Authentication actor, @PathVariable UUID id,
            @PathVariable UUID studentId) {
        return ApiResponse.success(assignments.gradeDetails(id(actor), true, id, studentId));
    }

    @GetMapping({"/assignments/{id}/results", "/assignments/{id}/recipients"})
    public ResponseDto<?> results(Authentication actor, @PathVariable UUID id, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(assignments.results(id(actor), id, page, size));
    }

    @PostMapping("/assignments/{id}/recipients")
    public ResponseDto<?> addRecipient(Authentication actor, @PathVariable UUID id, @Valid @RequestBody ClassAssignments.Recipient input) {
        assignments.recipient(id(actor), id, input, true);
        return ApiResponse.success(null);
    }

    @PatchMapping("/assignments/{id}/recipients")
    public ResponseDto<?> excuse(Authentication actor, @PathVariable UUID id, @Valid @RequestBody ClassAssignments.Recipient input) {
        assignments.recipient(id(actor), id, input, false);
        return ApiResponse.success(null);
    }

    @GetMapping("/classrooms/{id}/gradebook")
    public ResponseDto<?> gradebook(Authentication actor, @PathVariable UUID id, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(assignments.gradebook(id(actor), id, page, size));
    }

    @GetMapping("/classrooms/{id}/gradebook.csv")
    public ResponseEntity<String> csv(Authentication actor, @PathVariable UUID id) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=quizhub-gradebook.csv")
                .body(assignments.csv(id(actor), id));
    }

    @GetMapping("/classrooms/{id}/gradebook.xlsx")
    public ResponseEntity<byte[]> xlsx(Authentication actor, @PathVariable UUID id) throws java.io.IOException {
        return download("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                reportFiles.gradebookSpreadsheet(id(actor), id));
    }

    @GetMapping("/classrooms/{id}/gradebook.pdf")
    public ResponseEntity<byte[]> pdf(Authentication actor, @PathVariable UUID id) throws java.io.IOException {
        return download("pdf", "application/pdf", reportFiles.gradebookPdf(id(actor), id));
    }

    private static ResponseEntity<byte[]> download(String format, String mediaType, byte[] data) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .contentType(MediaType.parseMediaType(mediaType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=quizhub-gradebook." + format)
                .body(data);
    }

    private ResponseDto<?> state(Authentication actor, UUID id, ClassAssignments.Status status) {
        return ApiResponse.success(assignments.state(id(actor), id, status));
    }

    private static UUID id(Authentication actor) {
        return UUID.fromString(actor.getName());
    }

    private static boolean teacher(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_TEACHER"));
    }
}
