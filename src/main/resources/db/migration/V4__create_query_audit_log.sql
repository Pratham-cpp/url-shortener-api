-- Every question asked through text to SQL, with what the model wrote and what became of it.
CREATE TABLE query_audit_log (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT      NOT NULL REFERENCES users (id),
    question      TEXT        NOT NULL,
    generated_sql TEXT,                    -- null if the model produced none
    outcome       VARCHAR(50) NOT NULL,    -- 'answered', or the error code returned to the user
    detail        TEXT,
    duration_ms   BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX query_audit_log_created_at_idx ON query_audit_log (created_at);
