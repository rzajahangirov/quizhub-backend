CREATE TABLE notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    type varchar(35) NOT NULL,
    resource_id uuid,
    dedupe_key varchar(150) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz,
    UNIQUE (recipient_id, dedupe_key)
);
CREATE INDEX idx_notifications_recipient ON notifications (recipient_id, created_at DESC, id);
CREATE INDEX idx_notifications_unread ON notifications (recipient_id) WHERE read_at IS NULL;

CREATE TABLE quiz_reports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    reporter_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    reason varchar(500) NOT NULL,
    status varchar(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','DISMISSED')),
    resolved_by uuid REFERENCES users (id) ON DELETE RESTRICT,
    resolution varchar(500),
    resolved_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_quiz_reports_open ON quiz_reports (quiz_id, reporter_id) WHERE status = 'OPEN';

CREATE TABLE quiz_moderation (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    admin_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    hidden boolean NOT NULL,
    reason varchar(500) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE teacher_taxonomy (
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    kind varchar(8) NOT NULL CHECK (kind IN ('CATEGORY','TAG')),
    normalized varchar(100) NOT NULL,
    name varchar(100) NOT NULL,
    PRIMARY KEY (owner_id, kind, normalized)
);

CREATE TABLE media_assets (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    content_type varchar(20) NOT NULL CHECK (content_type IN ('image/png','image/jpeg','image/webp')),
    content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 5242880),
    created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE questions ADD COLUMN media_id uuid REFERENCES media_assets (id) ON DELETE RESTRICT;
ALTER TABLE bank_questions ADD COLUMN media_id uuid GENERATED ALWAYS AS ((question->>'mediaId')::uuid) STORED
    REFERENCES media_assets (id) ON DELETE RESTRICT;
CREATE INDEX idx_questions_media ON questions (media_id) WHERE media_id IS NOT NULL;
CREATE INDEX idx_bank_questions_media ON bank_questions (media_id) WHERE media_id IS NOT NULL;

CREATE TABLE question_imports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE CASCADE,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    questions jsonb NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX idx_question_imports_expiry ON question_imports (expires_at);
CREATE INDEX idx_attempt_events_retention ON attempt_events (occurred_at);

CREATE TABLE ai_jobs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    status varchar(10) NOT NULL CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED','CANCELLED')),
    purpose varchar(24) NOT NULL,
    suggestions jsonb NOT NULL DEFAULT '[]'::jsonb,
    error_code varchar(50),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_ai_jobs_owner ON ai_jobs (owner_id, created_at DESC, id);
