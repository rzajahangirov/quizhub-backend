package com.quizapp.backend.controller;

import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teacher")
@RequiredArgsConstructor
public class TeacherTaxonomyController {
    private final JdbcClient jdbc;

    public record Input(@NotBlank @Size(max = 100) String name) {}

    @GetMapping("/{kind:categories|tags}")
    public ResponseDto<List<String>> list(Principal owner, @PathVariable String kind) {
        return ApiResponse.success(jdbc.sql("""
                select name from teacher_taxonomy where owner_id = :owner and kind = :kind order by normalized limit 200
                """).param("owner", UUID.fromString(owner.getName())).param("kind", key(kind)).query(String.class).list());
    }

    @PostMapping("/{kind:categories|tags}")
    public ResponseDto<String> add(Principal owner, @PathVariable String kind, @Valid @RequestBody Input input) {
        String label = input.name().strip();
        if (kind.equals("tags") && (label.length() < 2 || label.length() > 30)) {
            throw new BusinessRuleException("Tags must have between 2 and 30 characters");
        }
        return ApiResponse.success(jdbc.sql("""
                insert into teacher_taxonomy (owner_id, kind, normalized, name) values (:owner, :kind, :normalized, :name)
                on conflict (owner_id, kind, normalized) do update set name = teacher_taxonomy.name returning name
                """).param("owner", UUID.fromString(owner.getName())).param("kind", key(kind))
                .param("normalized", label.toLowerCase(Locale.ROOT)).param("name", label).query(String.class).single());
    }

    private static String key(String input) {
        return input.equals("tags") ? "TAG" : "CATEGORY";
    }
}
