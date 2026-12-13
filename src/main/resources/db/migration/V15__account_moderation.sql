ALTER TABLE users ADD COLUMN suspended boolean NOT NULL DEFAULT false;
ALTER TABLE users ADD COLUMN auth_version bigint NOT NULL DEFAULT 0;

CREATE TABLE account_moderation (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    admin_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    suspended boolean NOT NULL,
    reason varchar(500) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_account_moderation_user ON account_moderation (user_id, created_at DESC);
