CREATE TYPE quiz_status AS ENUM ('DRAFT', 'PUBLISHED', 'ARCHIVED');
CREATE TYPE version_status AS ENUM ('DRAFT', 'PUBLISHED', 'SUPERSEDED');

CREATE TABLE quizzes (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    code varchar(8) UNIQUE,
    status quiz_status NOT NULL DEFAULT 'DRAFT',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    archived_at timestamptz
);

CREATE TABLE quiz_versions (
    id uuid PRIMARY KEY,
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    version_number integer NOT NULL,
    status version_status NOT NULL DEFAULT 'DRAFT',
    title varchar(100) NOT NULL,
    description text,
    category varchar(100) NOT NULL,
    time_limit_sec integer,
    shuffle_questions boolean NOT NULL DEFAULT false,
    shuffle_options boolean NOT NULL DEFAULT false,
    show_leaderboard boolean NOT NULL DEFAULT false,
    show_answer_review boolean NOT NULL DEFAULT true,
    revision integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    CONSTRAINT uq_quiz_versions_number UNIQUE (quiz_id, version_number)
);

CREATE TABLE questions (
    id uuid PRIMARY KEY,
    quiz_version_id uuid NOT NULL REFERENCES quiz_versions (id) ON DELETE RESTRICT,
    text text NOT NULL,
    explanation text,
    position integer NOT NULL,
    CONSTRAINT uq_questions_version_position UNIQUE (quiz_version_id, position) DEFERRABLE INITIALLY IMMEDIATE,
    CONSTRAINT uq_questions_version_id UNIQUE (quiz_version_id, id)
);

CREATE TABLE options (
    id uuid PRIMARY KEY,
    question_id uuid NOT NULL REFERENCES questions (id) ON DELETE RESTRICT,
    text text NOT NULL,
    position integer NOT NULL,
    is_correct boolean NOT NULL DEFAULT false,
    CONSTRAINT uq_options_question_position UNIQUE (question_id, position),
    CONSTRAINT uq_options_question_id UNIQUE (question_id, id)
);

CREATE INDEX idx_quizzes_owner_status ON quizzes (owner_id, status);
CREATE INDEX idx_quiz_versions_status ON quiz_versions (quiz_id, status);
