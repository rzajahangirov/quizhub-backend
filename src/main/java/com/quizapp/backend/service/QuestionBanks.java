package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
@RequiredArgsConstructor
public class QuestionBanks {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final MediaAssets media;

    public record Bank(UUID id, String name, String description, int revision, boolean archived) {}
    public record Item(UUID id, int revision, TypedQuestion question) {}
    public record Input(@NotBlank @Size(max = 100) String name, @Size(max = 1000) String description, @Min(0) Integer revision) {}
    public record BulkCopy(@NotNull UUID targetBankId, @NotNull @Size(min = 1, max = 100) List<@NotNull UUID> questionIds) {}
    public record Copied(int copied) {}
    public record Edit(@NotNull @Min(0) Integer revision, @NotNull @Valid TypedQuestion question) {}

    @Transactional(readOnly = true)
    public PaginationPayload<Bank> list(UUID owner, String q, int page, int size) {
        String scope = " from question_banks where owner_id = :owner and strpos(lower(name), lower(:q)) > 0";
        Map<String, Object> params = Map.of("owner", owner, "q", q.strip());
        long total = jdbc.sql("select count(*)" + scope).params(params).query(Long.class).single();
        var items = jdbc.sql("select *" + scope + " order by archived, lower(name), id limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query(this::bank).list();
        return CatalogReader.pagination(items, page, size, total);
    }

    public Bank create(UUID owner, Input input) {
        UUID id = UUID.randomUUID();
        return jdbc.sql("""
                insert into question_banks (id, owner_id, name, description) values (:id, :owner, :name, :description)
                returning *
                """).param("id", id).param("owner", owner).param("name", input.name().strip())
                .param("description", description(input)).query(this::bank).single();
    }

    @Transactional(readOnly = true)
    public Bank get(UUID owner, UUID id) {
        return read(owner, id, false);
    }

    public Bank update(UUID owner, UUID id, Input input) {
        var before = read(owner, id, true);
        if (before.archived() || input.revision() != null && before.revision() != input.revision()) {
            throw conflict();
        }
        return jdbc.sql("""
                update question_banks set name = :name, description = :description, revision = revision + 1 where id = :id returning *
                """).param("id", id).param("name", input.name().strip()).param("description", description(input))
                .query(this::bank).single();
    }

    public void archive(UUID owner, UUID id) {
        if (!read(owner, id, true).archived()) {
            jdbc.sql("update question_banks set archived = true, revision = revision + 1 where id = :id").param("id", id).update();
        }
    }

    @Transactional(readOnly = true)
    public PaginationPayload<Item> items(UUID owner, UUID id, String q, String type, int page, int size) {
        read(owner, id, false);
        String scope = """
                 from bank_questions where bank_id = :id and strpos(lower(question->>'text'), lower(:q)) > 0
                 and (:type = '' or question->>'type' = :type)
                """;
        Map<String, Object> params = Map.of("id", id, "q", q.strip(), "type", type);
        long total = jdbc.sql("select count(*)" + scope).params(params).query(Long.class).single();
        var rows = jdbc.sql("select *" + scope + " order by lower(question->>'text'), id limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query(this::item).list();
        return CatalogReader.pagination(rows, page, size, total);
    }

    public Item add(UUID owner, UUID id, TypedQuestion question) {
        mutable(owner, id);
        var clean = TypedScoring.validate(question);
        media.requireOwner(owner, clean.mediaId());
        return insert(id, clean);
    }

    public Item edit(UUID owner, UUID id, UUID qid, Edit input) {
        mutable(owner, id);
        var current = item(id, qid);
        if (current.revision() != input.revision()) {
            throw conflict();
        }
        var clean = TypedScoring.validate(input.question());
        media.requireOwner(owner, clean.mediaId());
        return jdbc.sql("""
                update bank_questions set question = cast(:question as jsonb), revision = revision + 1 where id = :qid returning *
                """).param("qid", qid).param("question", json.writeValueAsString(clean))
                .query(this::item).single();
    }

    public void delete(UUID owner, UUID id, UUID qid, int revision) {
        mutable(owner, id);
        if (item(id, qid).revision() != revision) {
            throw conflict();
        }
        jdbc.sql("delete from bank_questions where id = :id").param("id", qid).update();
    }

    public Item copy(UUID owner, UUID id, UUID qid) {
        mutable(owner, id);
        return insert(id, item(id, qid).question());
    }

    public Copied bulkCopy(UUID owner, UUID source, BulkCopy input) {
        var target = input.targetBankId();
        if (source.compareTo(target) <= 0) {
            mutable(owner, source);
            if (!source.equals(target)) mutable(owner, target);
        } else {
            mutable(owner, target);
            mutable(owner, source);
        }
        var selected = jdbc.sql("select * from bank_questions where bank_id = :bank and id in (:ids)")
                .param("bank", source).param("ids", input.questionIds()).query(this::item).list();
        if (selected.size() != input.questionIds().size()) {
            throw new ResourceNotFoundException("Bank selection must contain distinct questions from the source bank");
        }
        for (var item : selected) {
            insert(target, item.question());
        }
        return new Copied(selected.size());
    }

    public int importQuestions(UUID owner, UUID bank, List<TypedQuestion> questions) {
        mutable(owner, bank);
        for (var question : questions) {
            insert(bank, question);
        }
        return questions.size();
    }

    @Transactional(readOnly = true)
    public List<TypedQuestion> select(UUID owner, List<UUID> ids) {
        var rows = jdbc.sql("""
                select q.* from bank_questions q join question_banks b on b.id = q.bank_id
                where b.owner_id = :owner and not b.archived and q.id in (:ids)
                """).param("owner", owner).param("ids", ids).query(this::item).list().stream()
                .collect(Collectors.toMap(Item::id, Function.identity()));
        if (rows.size() != ids.size()) {
            throw new ResourceNotFoundException("Bank selection must contain distinct owned questions");
        }
        return ids.stream().map(id -> rows.get(id).question()).toList();
    }

    private Item insert(UUID bank, TypedQuestion question) {
        return jdbc.sql("insert into bank_questions (id, bank_id, question) values (:id, :bank, cast(:question as jsonb)) returning *")
                .param("id", UUID.randomUUID()).param("bank", bank).param("question", json.writeValueAsString(question))
                .query(this::item).single();
    }

    private Item item(UUID bank, UUID id) {
        return jdbc.sql("select * from bank_questions where bank_id = :bank and id = :id")
                .param("bank", bank).param("id", id).query(this::item).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Bank question not found"));
    }

    private void mutable(UUID owner, UUID id) {
        if (read(owner, id, true).archived()) {
            throw conflict();
        }
    }

    private Bank read(UUID owner, UUID id, boolean lock) {
        return jdbc.sql("select * from question_banks where id = :id and owner_id = :owner" + (lock ? " for update" : ""))
                .param("id", id).param("owner", owner).query(this::bank).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question bank not found"));
    }

    private Bank bank(ResultSet rs, int row) throws SQLException {
        return new Bank(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"),
                rs.getInt("revision"), rs.getBoolean("archived"));
    }

    private Item item(ResultSet rs, int row) throws SQLException {
        return new Item(rs.getObject("id", UUID.class), rs.getInt("revision"),
                json.readValue(rs.getString("question"), TypedQuestion.class));
    }

    private static String description(Input input) {
        return input.description() == null ? "" : input.description().strip();
    }

    private static ConflictException conflict() {
        return new ConflictException("The resource is archived or its revision has changed");
    }
}
