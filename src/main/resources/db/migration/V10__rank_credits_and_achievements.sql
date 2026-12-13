CREATE TABLE ranked_credits (
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    quiz_id uuid NOT NULL REFERENCES quizzes (id) ON DELETE RESTRICT,
    attempt_id uuid NOT NULL UNIQUE REFERENCES attempts (id) ON DELETE RESTRICT,
    earned_points numeric(10,2) NOT NULL CHECK (earned_points >= 0),
    max_points integer NOT NULL CHECK (max_points > 0 AND max_points >= earned_points),
    answered integer NOT NULL CHECK (answered >= 0),
    correct integer NOT NULL CHECK (correct BETWEEN 0 AND answered),
    finished_at timestamptz NOT NULL,
    PRIMARY KEY (student_id, quiz_id)
);
CREATE INDEX idx_ranked_credits_period ON ranked_credits (finished_at, student_id);
CREATE INDEX idx_ranked_credits_quiz ON ranked_credits (quiz_id);

CREATE TABLE student_achievements (
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    code varchar(32) NOT NULL,
    earned_at timestamptz NOT NULL,
    PRIMARY KEY (student_id, code)
);
