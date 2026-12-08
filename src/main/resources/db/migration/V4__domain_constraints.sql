CREATE UNIQUE INDEX uq_quiz_versions_one_draft ON quiz_versions (quiz_id) WHERE status = 'DRAFT';
CREATE UNIQUE INDEX uq_quiz_versions_one_published ON quiz_versions (quiz_id) WHERE status = 'PUBLISHED';
CREATE UNIQUE INDEX uq_options_one_correct ON options (question_id) WHERE is_correct;

ALTER TABLE users
    ADD CHECK (btrim(name) <> '' AND btrim(email) <> '' AND email = lower(btrim(email))),
    ADD CHECK (btrim(password_hash) <> '' AND updated_at >= created_at);

ALTER TABLE refresh_tokens
    ADD CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    ADD CHECK (expires_at > created_at AND (revoked_at IS NULL OR revoked_at >= created_at));

ALTER TABLE quizzes
    ADD CHECK (code IS NULL OR code ~ '^[A-Z0-9]{8}$'),
    ADD CHECK (updated_at >= created_at AND (archived_at IS NULL OR archived_at >= created_at));

ALTER TABLE quiz_versions
    ADD CHECK (version_number >= 1 AND revision >= 0),
    ADD CHECK (time_limit_sec IS NULL OR time_limit_sec BETWEEN 30 AND 7200),
    ADD CHECK (btrim(title) <> '' AND btrim(category) <> '' AND char_length(description) <= 2000),
    ADD CHECK (updated_at >= created_at AND (published_at IS NULL OR published_at >= created_at));

ALTER TABLE questions
    ADD CHECK (position >= 1 AND btrim(text) <> '' AND char_length(text) <= 2000 AND char_length(explanation) <= 2000);

ALTER TABLE options
    ADD CHECK (position BETWEEN 1 AND 4 AND btrim(text) <> '' AND char_length(text) <= 500);

ALTER TABLE attempts
    ADD CHECK (total_questions BETWEEN 1 AND 100 AND score BETWEEN 0 AND total_questions AND duration_sec >= 0),
    ADD CHECK (btrim(player_name) <> '' AND access_token_hash ~ '^[0-9a-f]{64}$'),
    ADD CHECK (access_expires_at > started_at AND (expires_at IS NULL OR expires_at > started_at)
               AND (finished_at IS NULL OR finished_at >= started_at)),
    ADD CHECK (
        (status = 'IN_PROGRESS' AND score IS NULL AND duration_sec IS NULL AND finished_at IS NULL)
        OR (status IN ('SUBMITTED', 'TIMED_OUT') AND score IS NOT NULL
            AND duration_sec IS NOT NULL AND finished_at IS NOT NULL)
        OR (status = 'ABANDONED' AND score IS NULL AND duration_sec IS NULL AND finished_at IS NOT NULL)
    );

ALTER TABLE attempt_answers
    ADD CHECK (question_position >= 1),
    ADD CHECK (CASE WHEN jsonb_typeof(option_order) = 'array' THEN jsonb_array_length(option_order) = 4 ELSE false END);
