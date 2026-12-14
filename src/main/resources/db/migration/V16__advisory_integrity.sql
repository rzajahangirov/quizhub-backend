ALTER TABLE attempt_answers ADD COLUMN first_answered_at timestamptz;
ALTER TABLE attempt_events DROP CONSTRAINT attempt_events_event_type_check;
ALTER TABLE attempt_events ADD CONSTRAINT attempt_events_event_type_check
    CHECK (event_type IN ('VISIBILITY_HIDDEN', 'FULLSCREEN_EXIT', 'RECONNECT', 'DUPLICATE_CONNECTION', 'UNUSUAL_ANSWER_TIMING'));

CREATE TABLE attempt_presence (
    attempt_id uuid NOT NULL REFERENCES attempts (id) ON DELETE CASCADE,
    connection_id uuid NOT NULL,
    last_seen timestamptz NOT NULL,
    PRIMARY KEY (attempt_id, connection_id)
);
CREATE INDEX idx_attempt_presence_last_seen ON attempt_presence (last_seen);
