CREATE TABLE live_sessions (
    id uuid PRIMARY KEY,
    pin varchar(8) NOT NULL UNIQUE,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    quiz_version_id uuid NOT NULL REFERENCES quiz_versions (id) ON DELETE RESTRICT,
    state varchar(16) NOT NULL DEFAULT 'LOBBY'
        CHECK (state IN ('LOBBY','QUESTION_OPEN','QUESTION_CLOSED','ROUND_REVEALED','FINISHED','CANCELLED')),
    sequence bigint NOT NULL DEFAULT 0 CHECK (sequence >= 0),
    round_index integer NOT NULL DEFAULT 0 CHECK (round_index >= 0),
    round_time_sec integer NOT NULL CHECK (round_time_sec BETWEEN 5 AND 120),
    max_participants integer NOT NULL CHECK (max_participants BETWEEN 1 AND 100),
    review_enabled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
CREATE INDEX idx_live_sessions_owner ON live_sessions (owner_id, created_at DESC, id);

CREATE TABLE live_rounds (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES live_sessions (id) ON DELETE RESTRICT,
    question_id uuid NOT NULL REFERENCES questions (id) ON DELETE RESTRICT,
    round_number integer NOT NULL CHECK (round_number > 0),
    opened_at timestamptz NOT NULL,
    deadline timestamptz NOT NULL,
    UNIQUE (session_id, round_number),
    UNIQUE (session_id, id)
);

CREATE TABLE live_participants (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES live_sessions (id) ON DELETE RESTRICT,
    display_name varchar(100) NOT NULL,
    token_hash varchar(64) NOT NULL UNIQUE,
    student_id uuid REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    joined_at timestamptz NOT NULL,
    UNIQUE (session_id, id)
);
CREATE UNIQUE INDEX uq_live_participant_student ON live_participants (session_id, student_id) WHERE student_id IS NOT NULL;

CREATE TABLE live_answers (
    session_id uuid NOT NULL,
    round_id uuid NOT NULL,
    participant_id uuid NOT NULL,
    answer jsonb NOT NULL,
    points integer NOT NULL CHECK (points >= 0),
    correct boolean NOT NULL,
    accepted_at timestamptz NOT NULL,
    PRIMARY KEY (round_id, participant_id),
    FOREIGN KEY (session_id, round_id) REFERENCES live_rounds (session_id, id) ON DELETE RESTRICT,
    FOREIGN KEY (session_id, participant_id) REFERENCES live_participants (session_id, id) ON DELETE RESTRICT
);
