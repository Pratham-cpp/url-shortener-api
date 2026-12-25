-- Short codes are this sequence written in base62. Starting at 62^4 makes every code
-- at least 5 characters long.
CREATE SEQUENCE short_code_seq START WITH 14776336;

CREATE TABLE links (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      BIGINT        NOT NULL REFERENCES users (id),
    short_code   VARCHAR(32)   NOT NULL UNIQUE,   -- generated code or custom alias, case sensitive
    original_url VARCHAR(2048) NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ,                     -- null means it never expires
    is_active    BOOLEAN       NOT NULL DEFAULT TRUE
);

-- Serves "my links, newest first" without a sort step.
CREATE INDEX links_user_id_id_idx ON links (user_id, id DESC);
