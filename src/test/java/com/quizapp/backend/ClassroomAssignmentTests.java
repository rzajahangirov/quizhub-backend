package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ClassroomAssignmentTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired LearnerRepository learners;
    @Autowired Classrooms rooms;
    @Autowired ClassAssignments assignments;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired AttemptService attempts;
    @Autowired JdbcClient jdbc;
    @Autowired LearnerService learning;
    @Autowired QuizReportFiles files;

    @Test
    void assignmentSnapshotsRecipientsAndLocksConcurrentAdmission() throws Exception {
        var teacher = account(false);
        var outsider = account(true);
        var student = account(true);
        var room = rooms.create(teacher, new Classrooms.Input("Science", null, Classrooms.Join.APPROVAL));
        var rotated = rooms.rotate(teacher, room.id());
        assertThatThrownBy(() -> rooms.join(student, new Classrooms.Invitation(room.inviteCode())))
                .isInstanceOf(ResourceNotFoundException.class);
        var invite = new Classrooms.Invitation(rotated.inviteCode());
        assertThat(rooms.join(student, invite).membership()).isEqualTo(Classrooms.MemberStatus.PENDING);
        assertThat(rooms.join(student, invite).inviteCode()).isNull();
        rooms.membership(teacher, room.id(), student, new Classrooms.Membership(Classrooms.MemberStatus.ACTIVE));
        var quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Class quiz", null, "Science"));
        var q = questions.create(teacher, quiz.id(), new QuizDtos.QuestionInput("Question", null,
                List.of(new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                        new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false)), 0));
        var published = versions.publish(teacher, quiz.id(), q.revision());
        var draft = assignments.create(teacher, room.id(), new ClassAssignments.Input("Worksheet", null,
                published.versionId(), null, null, null, 1, ClassAssignments.Policy.BEST));
        var assignment = assignments.state(teacher, draft.id(), ClassAssignments.Status.PUBLISHED);
        rooms.join(outsider, invite);
        rooms.membership(teacher, room.id(), outsider, new Classrooms.Membership(Classrooms.MemberStatus.ACTIVE));
        assertThatThrownBy(() -> assignments.get(outsider, false, assignment.id())).isInstanceOf(ResourceNotFoundException.class);

        ClassAssignments.Started started;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var go = new CountDownLatch(1);
            java.util.concurrent.Callable<ClassAssignments.Started> start = () -> {
                go.await();
                try {
                    return assignments.start(student, assignment.id());
                } catch (ConflictException expected) {
                    return null;
                }
            };
            var a = pool.submit(start);
            var b = pool.submit(start);
            go.countDown();
            var results = java.util.Arrays.asList(a.get(), b.get());
            assertThat(results).filteredOn(java.util.Objects::nonNull).hasSize(1);
            started = results.stream().filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        }
        var question = started.questions().getFirst();
        attempts.save(started.attemptId(), started.attemptId(), question.id(), question.options().getFirst().id());
        attempts.submit(started.attemptId(), started.attemptId());
        var grade = assignments.grade(student, assignment.id());
        assertThat(grade.state()).isEqualTo(ClassAssignments.GradeState.FINAL);
        assertThat(grade.percent()).isEqualByComparingTo("100");
        assertThat(assignments.gradebook(teacher, room.id(), 0, 20).students().getContent()).hasSize(2);
        assertThat(assignments.csv(teacher, room.id())).contains("Worksheet", "FINAL");
        var details = assignments.gradeDetails(teacher, true, assignment.id(), student);
        assertThat(details.grade()).isEqualTo(grade);
        assertThat(details.submissions()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(started.attemptId());
            assertThat(item.selected()).isTrue();
        });
        assertThat(assignments.gradeDetails(student, false, assignment.id(), student)).isEqualTo(details);
        assertThatThrownBy(() -> assignments.gradeDetails(outsider, false, assignment.id(), outsider))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(learning.history(student, null, null, room.id(), assignment.id(), 0, 20).getContent()).hasSize(1);
        assertThat(learning.history(outsider, null, null, room.id(), assignment.id(), 0, 20).getContent()).isEmpty();
        assertThat(learning.historyFilters(student).assignments()).singleElement()
                .extracting(com.quizapp.backend.dtos.product.LearnerDtos.HistoryAssignment::id).isEqualTo(assignment.id());
        assertThat(learning.historyFilters(outsider).assignments()).isEmpty();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(files.gradebookSpreadsheet(teacher, room.id())));
             var pdf = org.apache.pdfbox.Loader.loadPDF(files.gradebookPdf(teacher, room.id()))) {
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(3).getNumericCellValue()).isEqualTo(100.0);
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf)).contains("FINAL: 1", "100.00%");
        }
        assertThatThrownBy(() -> files.gradebookSpreadsheet(outsider, room.id())).isInstanceOf(ResourceNotFoundException.class);
        rooms.leave(student, room.id());
        assertThat(assignments.grade(student, assignment.id()).state()).isEqualTo(ClassAssignments.GradeState.FINAL);
        assertThatThrownBy(() -> assignments.start(student, assignment.id())).isInstanceOf(ResourceNotFoundException.class);
    }

    private UUID account(boolean student) {
        UUID id = auth.register(new RegisterRequestDto("User", UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
        if (student) {
            jdbc.sql("update users set role = 'STUDENT' where id = :id").param("id", id).update();
            learners.create(id);
        }
        return id;
    }
}
