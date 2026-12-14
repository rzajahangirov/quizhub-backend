ALTER TABLE questions ADD COLUMN product_question jsonb;
ALTER TABLE questions ADD COLUMN answer_scope uuid;
ALTER TABLE questions ADD CONSTRAINT ck_questions_answer_scope CHECK ((product_question IS NULL) = (answer_scope IS NULL));

ALTER TABLE attempt_answers ADD COLUMN typed_question boolean NOT NULL DEFAULT false;
ALTER TABLE attempt_answers ADD COLUMN product_answer jsonb;
ALTER TABLE attempt_answers ADD COLUMN flagged boolean NOT NULL DEFAULT false;
ALTER TABLE attempt_answers ADD COLUMN earned_points numeric(10,2) CHECK (earned_points >= 0);
ALTER TABLE attempt_answers ADD COLUMN grade_revision integer NOT NULL DEFAULT 0 CHECK (grade_revision >= 0);
ALTER TABLE attempt_answers ADD COLUMN grade_feedback text;
ALTER TABLE attempt_answers DROP CONSTRAINT attempt_answers_option_order_check;
ALTER TABLE attempt_answers ADD CONSTRAINT attempt_answers_typed_order_check CHECK (
    CASE WHEN jsonb_typeof(option_order) <> 'array' THEN false
        WHEN typed_question THEN jsonb_array_length(option_order) BETWEEN 0 AND 8 AND option_id IS NULL
        ELSE jsonb_array_length(option_order) = 4 AND product_answer IS NULL
    END
);

ALTER TABLE attempts ADD COLUMN earned_points numeric(10,2) CHECK (earned_points >= 0);
ALTER TABLE attempts ADD COLUMN max_points integer CHECK (max_points BETWEEN 1 AND 10000);
ALTER TABLE attempts ADD COLUMN grading_status varchar(10) CHECK (grading_status IN ('PENDING','FINALIZED'));

CREATE TABLE manual_grade_history (
    id uuid PRIMARY KEY,
    attempt_answer_id uuid NOT NULL REFERENCES attempt_answers (id) ON DELETE RESTRICT,
    grader_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    old_points numeric(10,2),
    new_points numeric(10,2) NOT NULL CHECK (new_points >= 0),
    feedback text,
    reason text,
    revision integer NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (attempt_answer_id, revision)
);

CREATE TABLE attempt_events (
    id uuid PRIMARY KEY,
    attempt_id uuid NOT NULL REFERENCES attempts (id) ON DELETE CASCADE,
    event_type varchar(30) NOT NULL CHECK (event_type IN ('VISIBILITY_HIDDEN', 'FULLSCREEN_EXIT', 'RECONNECT')),
    occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_attempt_events_time ON attempt_events (attempt_id, occurred_at);
