package com.quizapp.backend.service;

import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.security.OpaqueTokens;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MediaAssets {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000;
    private final JdbcClient jdbc;
    private final OpaqueTokens tokens;

    public record Uploaded(UUID id, String contentType) {}
    public record Content(String type, byte[] bytes) {}

    @Transactional
    public Uploaded upload(UUID owner, MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid();
        }
        var image = image(file);
        UUID id = jdbc.sql("insert into media_assets (owner_id, content_type, content) values (:owner,:type,:content) returning id")
                .param("owner", owner).param("type", image.type()).param("content", image.bytes()).query(UUID.class).single();
        return new Uploaded(id, image.type());
    }

    public void requireOwner(UUID owner, UUID media) {
        if (media != null) {
            jdbc.sql("select id from media_assets where id = :id and owner_id = :owner for key share")
                    .param("id", media).param("owner", owner).query(UUID.class).optional().orElseThrow(MediaAssets::missing);
        }
    }

    @Transactional(readOnly = true)
    public Content get(UUID owner, String capability, UUID id) {
        String hash = tokens.hasValidFormat(capability) ? tokens.hash(capability) : "";
        return jdbc.sql("""
                select m.content_type, m.content from media_assets m where m.id = :id and (m.owner_id = :owner or exists (
                    select from attempt_answers x join attempts a on a.id = x.attempt_id join questions q on q.id = x.question_id
                    where q.media_id = m.id and (a.access_token_hash = :hash and a.access_expires_at > now() or a.student_id = :owner)
                    and (a.student_id is null or exists(select from users u where u.id = a.student_id and not u.suspended))
                ))
                """).param("id", id).param("owner", owner, java.sql.Types.OTHER).param("hash", hash)
                .query((rs, i) -> new Content(rs.getString(1), rs.getBytes(2))).optional().orElseThrow(MediaAssets::missing);
    }

    @Transactional
    public void delete(UUID owner, UUID id) {
        jdbc.sql("select id from media_assets where id = :id and owner_id = :owner for update").param("id", id).param("owner", owner)
                .query(UUID.class).optional().orElseThrow(MediaAssets::missing);
        boolean used = jdbc.sql("""
                select exists(select from questions where media_id = :id) or exists(select from bank_questions where media_id = :id)
                """).param("id", id).query(Boolean.class).single();
        if (used) {
            throw new ConflictException("Media is referenced by existing content");
        }
        jdbc.sql("delete from media_assets where id = :id").param("id", id).update();
    }

    private static Content image(MultipartFile file) {
        try (var stream = file.getInputStream();
             var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(stream.readNBytes(MAX_BYTES + 1)))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalid();
            }
            var reader = readers.next();
            try {
                String type = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!type.equals("png") && !type.equals("jpeg") && !type.equals("webp")) {
                    throw invalid();
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 6000 || height > 6000 || (long) width * height > MAX_PIXELS) {
                    throw invalid();
                }
                var output = new ByteArrayOutputStream();
                String storedType = type.equals("webp") ? "png" : type;
                if (!ImageIO.write(reader.read(0), storedType, output) || output.size() > MAX_BYTES) {
                    throw invalid();
                }
                return new Content("image/" + storedType, output.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalid();
        }
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Media asset not found");
    }

    private static BusinessRuleException invalid() {
        return new BusinessRuleException("Upload a valid PNG, JPEG or WebP image up to 5 MB and 12 megapixels");
    }
}
