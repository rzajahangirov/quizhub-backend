CREATE TYPE attempt_status AS ENUM ('IN_PROGRESS', 'SUBMITTED', 'TIMED_OUT', 'ABANDONED');

CREATE TABLE attempts (
    id uuid PRIMARY KEY,
    quiz_version_id uuid NOT NULL REFERENCES quiz_versions (id) ON DELETE RESTRICT,
    player_name varchar(100) NOT NULL,
    access_token_hash varchar(64) NOT NULL UNIQUE,
    access_expires_at timestamptz NOT NULL,
    status attempt_status NOT NULL DEFAULT 'IN_PROGRESS',
    score integer,
    total_questions integer NOT NULL,
    duration_sec integer,
    started_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz,
    finished_at timestamptz,
    CONSTRAINT uq_attempts_version_id UNIQUE (quiz_version_id, id)
);

CREATE TABLE attempt_answers (
    id uuid PRIMARY KEY,
    attempt_id uuid NOT NULL,
    quiz_version_id uuid NOT NULL,
    question_id uuid NOT NULL,
    option_id uuid,
    question_position integer NOT NULL,
    option_order jsonb NOT NULL,
    is_correct boolean,
    answered_at timestamptz,
    CONSTRAINT uq_attempt_answers_question UNIQUE (attempt_id, question_id),
    CONSTRAINT uq_attempt_answers_position UNIQUE (attempt_id, question_position),
    CONSTRAINT fk_attempt_answers_attempt FOREIGN KEY (quiz_version_id, attempt_id)
        REFERENCES attempts (quiz_version_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_attempt_answers_question FOREIGN KEY (quiz_version_id, question_id)
        REFERENCES questions (quiz_version_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_attempt_answers_option FOREIGN KEY (question_id, option_id)
        REFERENCES options (question_id, id) ON DELETE RESTRICT
);

CREATE INDEX idx_attempts_leaderboard ON attempts (quiz_version_id, status, score, finished_at);
CREATE INDEX idx_attempts_status_expires ON attempts (status, expires_at);
CREATE INDEX idx_attempts_status_started ON attempts (status, started_at);
CREATE INDEX idx_attempt_answers_version_question ON attempt_answers (quiz_version_id, question_id);
