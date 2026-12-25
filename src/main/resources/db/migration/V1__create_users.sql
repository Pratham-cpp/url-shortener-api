CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         VARCHAR(254) NOT NULL UNIQUE,   -- always stored lower case
    password_hash VARCHAR(100) NOT NULL,          -- BCrypt, never the password itself
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
