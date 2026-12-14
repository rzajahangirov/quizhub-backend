CREATE TABLE student_profiles (
    user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE RESTRICT,
    alias varchar(30) NOT NULL CHECK (char_length(btrim(alias)) BETWEEN 2 AND 30),
    leaderboard_opt_in boolean NOT NULL DEFAULT false,
    daily_goal_type varchar(10) NOT NULL DEFAULT 'QUIZZES',
    daily_goal_value integer NOT NULL DEFAULT 1,
    CHECK ((daily_goal_type = 'QUIZZES' AND daily_goal_value BETWEEN 1 AND 20)
        OR (daily_goal_type = 'QUESTIONS' AND daily_goal_value BETWEEN 5 AND 100))
);
CREATE UNIQUE INDEX uq_student_profiles_alias ON student_profiles (lower(alias));

ALTER TABLE quizzes ADD COLUMN public_hidden boolean NOT NULL DEFAULT false;
ALTER TABLE quiz_versions ADD COLUMN product_settings jsonb;
ALTER TABLE quiz_versions ADD COLUMN access_password_hash varchar(255);
CREATE INDEX idx_quiz_versions_public_catalog ON quiz_versions (published_at DESC, id)
    WHERE status = 'PUBLISHED' AND product_settings ->> 'visibility' = 'PUBLIC';

ALTER TABLE attempts ADD COLUMN student_id uuid REFERENCES users (id) ON DELETE RESTRICT;
ALTER TABLE attempts ADD COLUMN play_mode varchar(10) NOT NULL DEFAULT 'ASSESSMENT'
    CHECK (play_mode IN ('ASSESSMENT', 'PRACTICE'));
ALTER TABLE attempts ADD COLUMN rank_eligible boolean NOT NULL DEFAULT false;
CREATE INDEX idx_attempts_learner_history ON attempts (student_id, started_at DESC, id) WHERE student_id IS NOT NULL;

CREATE TABLE quiz_bookmarks (
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (student_id, quiz_id)
);
CREATE INDEX idx_quiz_bookmarks_quiz ON quiz_bookmarks (quiz_id);

CREATE TABLE quiz_ratings (
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    rating smallint NOT NULL CHECK (rating BETWEEN 1 AND 5),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (student_id, quiz_id)
);
CREATE INDEX idx_quiz_ratings_quiz ON quiz_ratings (quiz_id);
