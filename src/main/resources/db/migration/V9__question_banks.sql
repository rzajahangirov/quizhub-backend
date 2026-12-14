CREATE TABLE question_banks (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    name varchar(100) NOT NULL,
    description varchar(1000) NOT NULL DEFAULT '',
    revision integer NOT NULL DEFAULT 0 CHECK (revision >= 0),
    archived boolean NOT NULL DEFAULT false
);
CREATE INDEX idx_question_banks_owner ON question_banks (owner_id, lower(name), id);

CREATE TABLE bank_questions (
    id uuid PRIMARY KEY,
    bank_id uuid NOT NULL REFERENCES question_banks (id) ON DELETE RESTRICT,
    revision integer NOT NULL DEFAULT 0 CHECK (revision >= 0),
    question jsonb NOT NULL
);
CREATE INDEX idx_bank_questions_bank ON bank_questions (bank_id, id);
