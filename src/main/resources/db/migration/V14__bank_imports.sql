ALTER TABLE question_imports ADD COLUMN bank_id uuid REFERENCES question_banks (id) ON DELETE CASCADE;
ALTER TABLE question_imports ALTER COLUMN quiz_id DROP NOT NULL;
ALTER TABLE question_imports ADD CONSTRAINT ck_question_import_target
    CHECK (num_nonnulls(quiz_id, bank_id) = 1);
