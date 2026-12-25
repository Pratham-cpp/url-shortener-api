CREATE TABLE refresh_tokens (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id),
    family_id  UUID        NOT NULL,          -- one login; every renewal stays in the same family
    token_hash CHAR(64)    NOT NULL UNIQUE,   -- SHA-256, so a leaked table contains no usable tokens
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ                    -- set when exchanged or revoked; each token works once
);
CREATE INDEX refresh_tokens_family_id_idx ON refresh_tokens (family_id);
CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);
